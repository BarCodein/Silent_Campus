package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.ActionJournal;
import org.quietcampus.domain.Task;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.storage.TaskFixture.*;

class PrivateRestoreTest {
    @TempDir Path dir;

    @Test
    void independentReadOnlyCountsAndRestoreToNewWorkspace() throws Exception {
        var file = dir.resolve("work");
        var copy = dir.resolve("backup");
        var restored = dir.resolve("restored");
        var key = PrivateMetadataTest.key();
        var pending = new ActionJournal.Entry(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                ActionJournal.Status.PENDING);
        var task = task(7, TIME, Task.Status.OPEN);
        try (var db = new PrivateWorkspace(file, key)) {
            db.tasks().save(task, 0);
            db.putMetadata("status", "fixture");
            assertTrue(new PrivateActionJournal(db).reserve(pending));
            db.exportBackup(copy);
            var before = Files.readAllBytes(copy);
            var health = db.health();
            assertEquals(1, health.tasks());
            assertEquals(1, health.metadata());
            assertEquals(1, health.actions());
            assertEquals(1, health.unresolvedActions());
            assertEquals(before.length, health.encryptedBytes());
            assertArrayEquals(before, Files.readAllBytes(file));
            assertEquals(health, PrivateWorkspace.inspect(copy, key));
            assertEquals(health, PrivateWorkspace.restoreBackup(copy, key, restored));
            assertFalse(Files.exists(dir.resolve("backup.lock")));
            assertFalse(Files.exists(dir.resolve("restored.lock")));
            assertArrayEquals(before, Files.readAllBytes(copy));
            assertArrayEquals(before, Files.readAllBytes(restored));
            assertFalse(Files.isSameFile(copy, restored));
            new PrivateActionJournal(db).transition(pending, ActionJournal.Status.CONFIRMED);
            assertEquals(0, db.health().unresolvedActions());
            try (var other = new PrivateWorkspace(restored, key)) {
                assertEquals(task, other.tasks().find(task.id()).orElseThrow().task());
                assertEquals(health, other.health());
                assertFalse(new PrivateActionJournal(other).reserve(pending));
            }
        }
    }

    @Test
    void rejectWrongKeyDamageOccupiedAndSameFile() throws Exception {
        var key = PrivateMetadataTest.key();
        var wrong = PrivateMetadataTest.key();
        var src = dir.resolve("work");
        var dst = dir.resolve("result");
        assertThrows(IllegalStateException.class, () -> PrivateWorkspace.inspect(src, key));
        assertFalse(Files.exists(src));
        try (var db = new PrivateWorkspace(src, key)) {
            var original = Files.readAllBytes(src);
            assertThrows(IllegalStateException.class, () -> PrivateWorkspace.restoreBackup(src, wrong, dst));
            assertThrows(IllegalStateException.class, () -> PrivateWorkspace.restoreBackup(src, key, src));
            assertArrayEquals(original, Files.readAllBytes(src));
            assertFalse(Files.exists(dst));
            Files.writeString(dst, "occupied");
            assertThrows(IllegalStateException.class, () -> PrivateWorkspace.restoreBackup(src, key, dst));
            assertEquals("occupied", Files.readString(dst));
            original[original.length - 1] ^= 1;
            Files.write(src, original);
            assertThrows(IllegalStateException.class, db::health);
            var empty = dir.resolve("empty");
            assertThrows(IllegalStateException.class, () -> PrivateWorkspace.restoreBackup(src, key, empty));
            assertFalse(Files.exists(empty));
            assertArrayEquals(original, Files.readAllBytes(src));
        }
    }

    @Test
    void cancelledOrRacingRestoreNeverOverwrites() throws Exception {
        var key = PrivateMetadataTest.key();
        var src = dir.resolve("work");
        var dst = dir.resolve("result");
        try (var db = new PrivateWorkspace(src, key)) {
            db.putMetadata("status", "fixture");
        }
        try {
            Thread.currentThread().interrupt();
            assertThrows(CancellationException.class, () -> PrivateWorkspace.restoreBackup(src, key, dst));
        } finally {
            Thread.interrupted();
        }
        assertFalse(Files.exists(dst));
        java.util.concurrent.Callable<Boolean> restore = () -> {
            try {
                PrivateWorkspace.restoreBackup(src, key, dst);
                return true;
            } catch (IllegalStateException occupied) {
                return false;
            }
        };
        var results = StorageConcurrencyTest.race(restore, restore);
        assertNotEquals(results.getFirst(), results.getLast());
        PrivateWorkspace.verifyBackup(dst, key);
    }
}
