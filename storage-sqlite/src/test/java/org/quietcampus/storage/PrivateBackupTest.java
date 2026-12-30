package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.domain.Task;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.storage.TaskFixture.*;

class PrivateBackupTest {
    @TempDir Path dir;

    @Test
    void verifiesWithoutCreatingFilesAndRestoresPointInTimeCopy() throws Exception {
        var key = PrivateMetadataTest.key();
        var main = dir.resolve("workspace.qc");
        var copy = dir.resolve("副本.qc");
        var task = task(1, TIME, Task.Status.OPEN);
        try (var source = new PrivateWorkspace(main, key)) {
            source.tasks().save(task, 0);
            source.putMetadata("decision", "before");
            source.exportBackup(copy);
            assertFalse(Files.isSameFile(copy, main));
            assertArrayEquals(Files.readAllBytes(main), Files.readAllBytes(copy));
            source.putMetadata("decision", "later");
            assertThrows(IllegalStateException.class, () -> source.exportBackup(copy));
            assertThrows(IllegalStateException.class, () -> source.exportBackup(main));
        }
        var data = Files.readAllBytes(copy);
        PrivateWorkspace.verifyBackup(copy, key);
        assertArrayEquals(data, Files.readAllBytes(copy));
        assertFalse(Files.exists(dir.resolve("副本.qc.lock")));
        try (var restored = new PrivateWorkspace(copy, key)) {
            assertEquals(Optional.of("before"), restored.metadata("decision"));
            assertEquals(task, restored.tasks().find(task.id()).orElseThrow().task());
            assertEquals(2, restored.updateMetadata(1, Map.of(), Set.of("decision")));
        }
        try (var source = new PrivateWorkspace(main, key)) {
            assertEquals(Optional.of("later"), source.metadata("decision"));
        }
    }

    @Test
    void missingWrongKeyAndDamagedBackupNeverChangeSourceOrDestination() throws Exception {
        var key = PrivateMetadataTest.key();
        var wrong = PrivateMetadataTest.key();
        var copy = dir.resolve("backup.qc");
        assertThrows(IllegalStateException.class, () -> PrivateWorkspace.verifyBackup(copy, key));
        assertFalse(Files.exists(copy));
        try (var workspace = new PrivateWorkspace(dir.resolve("main.qc"), key)) {
            workspace.exportBackup(copy);
            assertThrows(IllegalStateException.class, () -> PrivateWorkspace.verifyBackup(copy, wrong));
            var bytes = Files.readAllBytes(copy);
            bytes[bytes.length / 2] ^= 1;
            Files.write(copy, bytes);
            assertThrows(IllegalStateException.class, () -> PrivateWorkspace.verifyBackup(copy, key));
            assertThrows(IllegalStateException.class, () -> workspace.exportBackup(copy));
            assertArrayEquals(bytes, Files.readAllBytes(copy));
            workspace.putMetadata("available", "yes");
        }
    }

    @Test
    void interruptedOrCompetingExportCannotPublishPartialFiles() throws Exception {
        var key = PrivateMetadataTest.key();
        var copy = dir.resolve("backup.qc");
        try (var workspace = new PrivateWorkspace(dir.resolve("workspace.qc"), key);
             var worker = Executors.newSingleThreadExecutor()) {
            var interrupted = worker.submit(() -> {
                Thread.currentThread().interrupt();
                assertThrows(CancellationException.class, () -> workspace.exportBackup(copy));
                return Thread.currentThread().isInterrupted();
            });
            assertTrue(interrupted.get(10, TimeUnit.SECONDS));
            assertFalse(Files.exists(copy));
            try (var other = new PrivateWorkspace(dir.resolve("other.qc"), key)) {
                var results = StorageConcurrencyTest.race(() -> export(workspace, copy), () -> export(other, copy));
                assertNotEquals(results.getFirst(), results.getLast());
            }
            PrivateWorkspace.verifyBackup(copy, key);
        }
        try (var paths = Files.list(dir)) {
            assertTrue(paths.noneMatch(path -> path.getFileName().toString().endsWith(".pending")));
        }
    }

    private boolean export(PrivateWorkspace workspace, Path file) {
        try {
            workspace.exportBackup(file);
            return true;
        } catch (IllegalStateException occupied) {
            return false;
        }
    }
}
