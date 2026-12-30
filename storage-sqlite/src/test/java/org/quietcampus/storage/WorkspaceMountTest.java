package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.crypto.SecretKey;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceMountTest {
    @TempDir Path root;

    @Test
    void missingEmptyTruncatedWrongKeyAndNewBlankAreDistinct() throws Exception {
        Path file = root.resolve("工作 区.qc");
        var key = PrivateMetadataTest.key();
        assertThrows(IllegalStateException.class, () -> PrivateWorkspace.openExisting(file, key));
        assertFalse(Files.exists(file));
        try (var fresh = new PrivateWorkspace(file, key)) {
            assertEquals(0, fresh.health().items());
            assertEquals(0, fresh.health().tasks());
        }
        try (var blank = PrivateWorkspace.openExisting(file, key)) {
            assertTrue(blank.metadata("test").isEmpty());
            blank.putMetadata("test", "fixture");
        }
        var saved = Files.readAllBytes(file);
        var wrong = PrivateMetadataTest.key();
        assertThrows(IllegalStateException.class, () -> PrivateWorkspace.openExisting(file, wrong));
        assertArrayEquals(saved, Files.readAllBytes(file));
        for (int size : new int[]{0, 1, 36, 37, saved.length / 2, saved.length - 1}) {
            var incomplete = java.util.Arrays.copyOf(saved, size);
            Files.write(file, incomplete);
            assertThrows(IllegalStateException.class, () -> PrivateWorkspace.openExisting(file, key));
            assertThrows(IllegalStateException.class, () -> new PrivateWorkspace(file, key));
            assertArrayEquals(incomplete, Files.readAllBytes(file));
        }
        Files.write(file, saved);
        try (var recovered = PrivateWorkspace.openExisting(file, key)) {
            assertEquals(Optional.of("fixture"), recovered.metadata("test"));
        }
    }

    @Test
    void exactlyOneConcurrentOwnerThenReopenAfterRelease() throws Exception {
        Path file = root.resolve("shared.qc");
        var key = PrivateMetadataTest.key();
        for (boolean existing : new boolean[]{false, true}) {
            var attempted = new CountDownLatch(2);
            var results = StorageConcurrencyTest.race(
                    () -> mount(file, key, attempted, existing, "first"),
                    () -> mount(file, key, attempted, existing, "second"));
            assertNotEquals(results.getFirst(), results.getLast());
            try (var db = PrivateWorkspace.openExisting(file, key)) {
                assertEquals(Optional.of(results.getFirst() ? "first" : "second"), db.metadata("owner"));
            }
        }
    }

    private static boolean mount(Path file, SecretKey key, CountDownLatch gate, boolean existing, String owner)
            throws Exception {
        PrivateWorkspace acquired;
        try {
            acquired = existing ? PrivateWorkspace.openExisting(file, key) : new PrivateWorkspace(file, key);
        } catch (IllegalStateException failure) {
            if (!(failure.getCause() instanceof java.nio.channels.OverlappingFileLockException)) throw failure;
            return false;
        } finally {
            gate.countDown();
        }
        try (acquired) {
            assertTrue(gate.await(5, TimeUnit.SECONDS));
            acquired.putMetadata("owner", owner);
            return true;
        }
    }
}
