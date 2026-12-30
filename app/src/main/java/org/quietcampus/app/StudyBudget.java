package org.quietcampus.app;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.sun.nio.file.ExtendedOpenOption;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

/**
 * One request against the same integer ledger as Invoke-DevelopmentReview.ps1.
 * Hold the reservation across the send and usage check. Closing without confirmed usage
 * leaves the full charge and uncertain count in place, including after a process exit.
 */
final class StudyBudget implements AutoCloseable {
    static final long LIMIT = 10_000_000L;
    private static final int MAX_BYTES = 1024;

    static final class Exhausted extends IOException {
        private static final long serialVersionUID = 1L;
        private Exhausted() { super("Study budget exhausted"); }
    }

    static final class Busy extends IOException {
        private static final long serialVersionUID = 1L;
        private Busy() { super("Study budget busy"); }
    }

    private record Ledger(long count, long microYuan, long uncertain) {
        byte[] bytes() {
            return ("{\"version\":1,\"count\":" + count + ",\"microYuan\":" + microYuan
                    + ",\"uncertain\":" + uncertain + "}").getBytes(StandardCharsets.UTF_8);
        }
    }

    private final Guard guard;
    private final Ledger pending;
    private final int maxInput;
    private final int maxOutput;
    private boolean attempted;

    private StudyBudget(Guard guard, Ledger pending, int maxInput, int maxOutput) {
        this.guard = guard;
        this.pending = pending;
        this.maxInput = maxInput;
        this.maxOutput = maxOutput;
    }

    static long used(Path directory) throws IOException {
        try (var guard = Guard.acquire(directory)) {
            return guard.read().microYuan();
        }
    }

    static StudyBudget reserve(Path directory, int maxInputTokens, int maxOutputTokens) throws IOException {
        long price = cost(maxInputTokens, maxOutputTokens);
        Guard guard = Guard.acquire(directory);
        try {
            Ledger before = guard.read();
            if (price > LIMIT - before.microYuan()) throw new Exhausted();
            if (before.count() == Long.MAX_VALUE) throw invalid();
            Ledger pending = new Ledger(before.count() + 1, before.microYuan() + price, before.uncertain() + 1);
            guard.replace(before, pending);
            checkInterrupted();
            return new StudyBudget(guard, pending, maxInputTokens, maxOutputTokens);
        } catch (IOException | RuntimeException | Error failure) {
            try { guard.close(); } catch (IOException suppressed) { failure.addSuppressed(suppressed); }
            throw failure;
        }
    }

    /** Only this reservation can be settled. Failed confirmation cannot be retried with cheaper usage. */
    public synchronized long settle(int promptTokens, int completionTokens) throws IOException {
        if (attempted || !guard.lock().isValid()) throw new IOException("Reservation inactive");
        attempted = true;
        checkInterrupted();
        if (promptTokens > maxInput || completionTokens > maxOutput) throw invalid();
        long total = pending.microYuan() - cost(maxInput, maxOutput) + cost(promptTokens, completionTokens);
        guard.replace(pending, new Ledger(pending.count(), total, pending.uncertain() - 1));
        return total;
    }

    static long cost(int input, int output) throws IOException {
        if (input <= 0 || output < 0) throw invalid();
        return 2L * input + 8L * output;
    }

    @Override public synchronized void close() throws IOException { guard.close(); }

    private static void checkInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Budget operation interrupted");
    }

    private static IOException invalid() { return new IOException("Invalid study budget data"); }

    private record Guard(FileLock lock, Path ledger) implements AutoCloseable {
        static Guard acquire(Path directory) throws IOException {
            checkInterrupted();
            Path root = directory.toAbsolutePath().normalize();
            Path ledger = root.resolve("reviews-v1.json");
            Path marker = root.resolve("reviews.lock");
            if (!Files.isDirectory(root, NOFOLLOW_LINKS) || !Files.isRegularFile(ledger, NOFOLLOW_LINKS)
                    || !Files.notExists(marker, NOFOLLOW_LINKS) && !Files.isRegularFile(marker, NOFOLLOW_LINKS)) {
                throw invalid();
            }
            // Opening for read/write conflicts with PowerShell FileShare.None in both directions.
            // Deny rename or deletion of the open marker on Windows as well.
            var channel = openMarker(marker);
            boolean acquired = false;
            try {
                if (channel.size() != 0) throw invalid();
                var held = channel.tryLock();
                if (held == null) throw new Busy();
                var guard = new Guard(held, ledger);
                acquired = true;
                return guard;
            } catch (OverlappingFileLockException busy) {
                throw new Busy();
            } finally {
                if (!acquired) channel.close();
            }
        }

        private static FileChannel openMarker(Path marker) throws IOException {
            if (!marker.getFileSystem().getSeparator().equals("\\")) {
                return FileChannel.open(marker, CREATE, READ, WRITE, NOFOLLOW_LINKS);
            }
            try {
                return FileChannel.open(marker, CREATE, READ, WRITE, NOFOLLOW_LINKS, ExtendedOpenOption.NOSHARE_DELETE);
            } catch (FileSystemException conflict) {
                // Windows reports FileShare.None as a sharing violation at open, before tryLock.
                if (conflict.getClass() == FileSystemException.class && Files.isRegularFile(marker, NOFOLLOW_LINKS)) {
                    throw new Busy();
                }
                throw conflict;
            }
        }

        Ledger read() throws IOException {
            checkInterrupted();
            if (!lock.isValid() || !Files.isRegularFile(ledger, NOFOLLOW_LINKS)) throw invalid();
            byte[] bytes;
            try (var in = Files.newInputStream(ledger, READ, NOFOLLOW_LINKS)) {
                bytes = in.readNBytes(MAX_BYTES + 1);
            }
            if (bytes.length > MAX_BYTES) throw invalid();
            String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            try (var reader = new JsonReader(new StringReader(json))) {
                reader.setStrictness(Strictness.STRICT);
                reader.beginObject();
                var values = new HashMap<String, Long>();
                while (reader.hasNext()) {
                    String key = reader.nextName();
                    if (values.containsKey(key) || reader.peek() != JsonToken.NUMBER) throw invalid();
                    String digits = reader.nextString();
                    if (!digits.matches("0|[1-9][0-9]{0,18}")) throw invalid();
                    values.put(key, Long.parseLong(digits));
                }
                reader.endObject();
                if (reader.peek() != JsonToken.END_DOCUMENT || values.size() != 4
                        || values.getOrDefault("version", -1L) != 1) throw invalid();
                long count = values.getOrDefault("count", -1L);
                long used = values.getOrDefault("microYuan", -1L);
                long uncertain = values.getOrDefault("uncertain", -1L);
                if (used < 0 || used > LIMIT || uncertain < 0 || uncertain > count) throw invalid();
                return new Ledger(count, used, uncertain);
            } catch (IOException | IllegalArgumentException | IllegalStateException malformed) {
                // Gson's diagnostics can include the names of untrusted fields.
                throw invalid();
            }
        }

        void replace(Ledger expected, Ledger next) throws IOException {
            checkInterrupted();
            Path temp = Files.createTempFile(ledger.getParent(), "reviews-", ".pending");
            boolean moved = false;
            try {
                try (var out = FileChannel.open(temp, WRITE, NOFOLLOW_LINKS)) {
                    var bytes = ByteBuffer.wrap(next.bytes());
                    while (bytes.hasRemaining()) out.write(bytes);
                    out.force(true);
                }
                if (!expected.equals(read())) throw new IOException("Study budget changed");
                checkInterrupted();
                Files.move(temp, ledger, ATOMIC_MOVE, REPLACE_EXISTING);
                moved = true;
            } finally {
                if (!moved) Files.deleteIfExists(temp);
            }
        }

        @Override public void close() throws IOException { lock.channel().close(); }
    }
}
