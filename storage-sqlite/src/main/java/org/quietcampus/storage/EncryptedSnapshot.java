package org.quietcampus.storage;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.concurrent.CancellationException;

/** 格式为版本头、随机 nonce、AES-GCM 密文及标签。目录中只创建密文和空锁文件。 */
final class EncryptedSnapshot implements AutoCloseable {
    private static final byte[] HEADER = {'Q', 'C', 'P', 'R', 'I', 'V', 0, 1};
    private static final int NONCE_SIZE = 12;
    private static final int TAG_SIZE = 16;
    private static final int OVERHEAD = HEADER.length + NONCE_SIZE + TAG_SIZE;
    private static final int MAX = PrivateWorkspace.MAX_SNAPSHOT_BYTES;

    private final Path file;
    private final SecretKey key;
    private final SecureRandom random = new SecureRandom();
    private final FileChannel channel;
    private final FileLock lock;
    private byte[] fingerprint;

    EncryptedSnapshot(Path file, SecretKey key) throws IOException {
        validateKey(key);
        this.file = file;
        this.key = key;
        Path guard = file.resolveSibling(file.getFileName() + ".lock");
        channel = FileChannel.open(guard, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS);
        try {
            lock = channel.tryLock();
            if (lock == null) {
                throw new IllegalStateException("Workspace already open");
            }
        } catch (IOException | RuntimeException e) {
            channel.close();
            throw e;
        }
    }

    byte[] load() throws IOException, GeneralSecurityException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        byte[] data = readFile(file);
        fingerprint = digest(data);
        return decrypt(data, key);
    }

    private static void validateKey(SecretKey key) {
        byte[] encoded = key.getEncoded();
        try {
            if (!"AES".equalsIgnoreCase(key.getAlgorithm()) || encoded == null || encoded.length != 32) {
                throw new IllegalArgumentException("Expected AES-256 key");
            }
        } finally {
            if (encoded != null) {
                Arrays.fill(encoded, (byte) 0);
            }
        }
    }

    static byte[] decrypt(byte[] data, SecretKey key) throws IOException, GeneralSecurityException {
        validateKey(key);
        if (!Arrays.equals(HEADER, 0, HEADER.length, data, 0, HEADER.length)) {
            throw new IOException("Unknown workspace format");
        }
        var nonce = Arrays.copyOfRange(data, HEADER.length, HEADER.length + NONCE_SIZE);
        var cipher = cipher(Cipher.DECRYPT_MODE, nonce, key);
        return cipher.doFinal(data, HEADER.length + NONCE_SIZE, data.length - HEADER.length - NONCE_SIZE);
    }

    static byte[] readFile(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Expected regular workspace file");
        }
        try (var input = FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            int size = checkedSize(input);
            var data = ByteBuffer.allocate(size);
            while (data.hasRemaining()) {
                if (input.read(data) < 0) throw new IOException("Truncated workspace");
            }
            if (input.size() != size) throw new IOException("Workspace size changed");
            return data.array();
        }
    }

    private static int checkedSize(FileChannel input) throws IOException {
        long size = input.size();
        if (size <= OVERHEAD || size > MAX + OVERHEAD) throw new IOException("Invalid workspace size");
        return (int) size;
    }

    // 保存时已有完整内存库、序列化副本和待写密文，校验旧文件时不再整份分配。
    private byte[] diskFingerprint() throws IOException, GeneralSecurityException {
        var hash = MessageDigest.getInstance("SHA-256");
        try (var input = FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            int remaining = checkedSize(input);
            var block = ByteBuffer.allocate(Math.min(remaining, 64 * 1024));
            while (remaining > 0) {
                block.clear().limit(Math.min(remaining, block.capacity()));
                int read = input.read(block);
                if (read < 0) throw new IOException("Truncated workspace");
                remaining -= read;
                hash.update(block.flip());
            }
            if (input.position() != input.size()) throw new IOException("Workspace size changed");
            return hash.digest();
        }
    }

    private static Cipher cipher(int mode, byte[] nonce, SecretKey key) throws GeneralSecurityException {
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(TAG_SIZE * 8, nonce));
        cipher.updateAAD(HEADER);
        return cipher;
    }

    private static byte[] digest(byte[] bytes) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(bytes);
    }

    void save(byte[] snapshot) throws IOException, GeneralSecurityException {
        if (snapshot.length == 0 || snapshot.length > MAX) {
            throw new IOException("Invalid workspace snapshot size");
        }
        var nonce = new byte[NONCE_SIZE];
        random.nextBytes(nonce);
        var output = ByteBuffer.allocate(snapshot.length + OVERHEAD);
        output.put(HEADER).put(nonce);
        cipher(Cipher.ENCRYPT_MODE, nonce, key).doFinal(ByteBuffer.wrap(snapshot), output);
        var next = digest(output.array());
        Path temp = Files.createTempFile(file.getParent(), ".qc-", ".pending");
        try {
            try (var writer = FileChannel.open(temp, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                output.flip();
                while (output.hasRemaining()) {
                    writer.write(output);
                }
                writer.force(true);
            }
            // 即便不遵循锁协议的外部程序改写了目标，也不能悄悄覆盖异常文件。
            if (!lock.isValid() || (fingerprint == null
                    ? !Files.notExists(file, LinkOption.NOFOLLOW_LINKS)
                    : !MessageDigest.isEqual(fingerprint, diskFingerprint()))) {
                throw new IOException("Workspace changed on disk");
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            fingerprint = next;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    void exportBackup(Path destination) throws IOException, GeneralSecurityException {
        checkCancelled();
        publish(current(), destination);
    }

    PrivateWorkspace.Health health() throws IOException, GeneralSecurityException {
        return PrivateWorkspace.inspectSnapshot(current(), key);
    }

    private byte[] current() throws IOException, GeneralSecurityException {
        byte[] data = readFile(file);
        if (!lock.isValid() || !MessageDigest.isEqual(fingerprint, digest(data))) {
            throw new IOException("Workspace changed on disk");
        }
        return data;
    }

    static void publish(byte[] data, Path destination) throws IOException {
        checkCancelled();
        if (!Files.notExists(destination, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Backup destination occupied");
        }
        // 先完成密文副本，再原子创建新名字。ATOMIC_MOVE 对已存在的目标没有统一的拒绝覆盖保证。
        Path staging = Files.createTempFile(destination.getParent(), ".qc-backup-", ".pending");
        try {
            try (var writer = FileChannel.open(staging, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                var output = ByteBuffer.wrap(data);
                while (output.hasRemaining()) {
                    checkCancelled();
                    writer.write(output);
                }
                writer.force(true);
            }
            checkCancelled();
            if (destination.getFileSystem().getSeparator().equals("\\")) {
                // Windows 同目录普通移动不指定 REPLACE_EXISTING，支持禁止硬链接的受限目录。
                Files.move(staging, destination);
            } else {
                Files.createLink(destination, staging);
            }
        } finally {
            Files.deleteIfExists(staging);
        }
    }

    private static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException("Backup interrupted");
        }
    }

    @Override public void close() throws IOException {
        channel.close();
    }
}
