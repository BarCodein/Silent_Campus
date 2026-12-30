package org.quietcampus.app;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Arrays;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** The demo plug-in never receives the key of a desktop workspace. */
final class PracticeKey {
    private PracticeKey() {}

    static SecretKey obtain(Path root, PersonalVault.Protection protection) throws IOException, InterruptedException {
        if (!root.isAbsolute() || !root.equals(root.normalize()) || root.getParent() == null
                || !root.getParent().toRealPath().equals(root.getParent())) {
            throw new IOException("Invalid demo location");
        }
        if (Files.notExists(root, NOFOLLOW_LINKS)) Files.createDirectory(root);
        if (!Files.isDirectory(root, NOFOLLOW_LINKS) || !root.toRealPath().equals(root)) {
            throw new IOException("Invalid demo directory");
        }
        var file = root.resolve("extension.dpapi");
        if (Files.notExists(file, NOFOLLOW_LINKS)) {
            // Losing a key must never reset the record of a previously confirmed command.
            try (var files = Files.list(root)) {
                if (files.findAny().isPresent()) throw new IOException("Missing demo key");
            }
            var plain = new byte[32];
            try {
                new SecureRandom().nextBytes(plain);
                var wrapped = protection.protect(plain);
                validateSize(wrapped);
                var temporary = Files.createTempFile(root, "setup-", ".tmp");
                try {
                    Files.write(temporary, wrapped);
                    Files.move(temporary, file);
                } finally {
                    Files.deleteIfExists(temporary);
                }
                return new SecretKeySpec(plain, "AES");
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
        }
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) throw new IOException("Invalid demo key");
        byte[] wrapped;
        try (var stream = Files.newInputStream(file, NOFOLLOW_LINKS)) {
            wrapped = stream.readNBytes(65537);
        }
        validateSize(wrapped);
        var plain = protection.unprotect(wrapped);
        try {
            if (plain.length != 32) throw new IOException("Unexpected demo key length");
            return new SecretKeySpec(plain, "AES");
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    private static void validateSize(byte[] data) throws IOException {
        if (data.length == 0 || data.length > 65536) throw new IOException("Unexpected key envelope");
    }
}
