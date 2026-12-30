package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.TaskStore;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.storage.TaskFixture.*;

class PrivateWorkspaceTest {
    private static final String MARK = "synthetic-private-329749275";
    private static final SourceState STATE = new SourceState(1, Optional.of(MARK), SourceState.Status.MORE,
            Optional.of(TIME));
    private static final RawItem ITEM = new RawItem(FIRST, 1, RawItem.Kind.MESSAGE, MARK, MARK, TIME,
            Optional.empty(), RawItem.Progress.UNKNOWN);

    @TempDir Path dir;

    private Path file() {
        return dir.resolve("workspace.qc");
    }

    private static SecretKey key(int bits) throws Exception {
        var generator = KeyGenerator.getInstance("AES");
        generator.init(bits);
        return generator.generateKey();
    }

    @Test
    void roundTripsAllStoresWithFreshNonceAndNoPlaintextInWorkspaceDirectory() throws Exception {
        var key = key(256);
        var task = task(1, TIME, Task.Status.OPEN, FIRST);
        TaskStore retained;
        try (var workspace = new PrivateWorkspace(file(), key)) {
            retained = workspace.tasks();
            workspace.inbox().commit(FIRST.source(), STATE, List.of(ITEM));
            retained.save(task, 0);
            workspace.putMetadata("decision.1", MARK);
            var before = Files.readAllBytes(file());
            workspace.putMetadata("decision.1", MARK);
            var after = Files.readAllBytes(file());
            assertFalse(Arrays.equals(before, 8, 20, after, 8, 20));
            checkFiles();
        }
        assertThrows(IllegalStateException.class, () -> retained.find(task.id()));
        try (var workspace = new PrivateWorkspace(file(), key)) {
            assertEquals(Optional.of(MARK), workspace.metadata("decision.1"));
            assertEquals(STATE, workspace.inbox().state(FIRST.source()));
            assertEquals(List.of(ITEM), workspace.inbox().items(FIRST.source()));
            assertEquals(task, workspace.tasks().find(task.id()).orElseThrow().task());
            assertThrows(ConcurrentModificationException.class,
                    () -> workspace.inbox().commit(FIRST.source(), STATE, List.of(ITEM)));
            assertThrows(IllegalStateException.class,
                    () -> workspace.tasks().save(task(1, TIME, Task.Status.OPEN, SECOND), 1));
            workspace.putMetadata("large", MARK.repeat(3000));
        }
        try (var workspace = new PrivateWorkspace(file(), key)) {
            assertEquals(MARK.repeat(3000), workspace.metadata("large").orElseThrow());
            assertEquals(List.of(new TaskStore.Snapshot(task, 1)),
                    workspace.tasks().page(TaskStore.Query.all(), Optional.empty(), 10).entries());
        }
        checkFiles();
    }

    private void checkFiles() throws Exception {
        try (var files = Files.list(dir)) {
            for (var path : files.toList()) {
                if (path.getFileName().toString().endsWith(".lock")) {
                    assertEquals(0L, Files.size(path));
                    continue;
                }
                assertEquals(file(), path);
                var text = new String(Files.readAllBytes(path), StandardCharsets.ISO_8859_1);
                assertFalse(text.contains(MARK));
                assertFalse(text.contains("SQLite format 3"));
            }
        }
    }

    @Test
    void failedSecondPageRollsBackWholeBatchAndAllowsRetry() throws Exception {
        var key = key(256);
        var page = new PrivateWorkspace.InboxPage(FIRST.source(), STATE, List.of(ITEM));
        var next = new SourceState(2, Optional.empty(), SourceState.Status.CURRENT, Optional.of(TIME));
        var replay = new PrivateWorkspace.InboxPage(FIRST.source(), next, List.of(ITEM));
        try (var workspace = new PrivateWorkspace(file(), key)) {
            var before = Files.readAllBytes(file());
            assertThrows(ConcurrentModificationException.class, () -> workspace.commitPages(List.of(page, page)));
            assertArrayEquals(before, Files.readAllBytes(file()));
            assertTrue(workspace.inbox().items(FIRST.source()).isEmpty());
            assertEquals(SourceState.initial(), workspace.inbox().state(FIRST.source()));
            workspace.commitPages(List.of(page, replay));
        }
        try (var workspace = new PrivateWorkspace(file(), key)) {
            assertEquals(next, workspace.inbox().state(FIRST.source()));
            assertEquals(List.of(ITEM), workspace.inbox().items(FIRST.source()));
        }
    }

    @Test
    void rejectsDamagedForeignOrWrongKeyFilesWithoutOverwriteAndReleasesLock() throws Exception {
        var key = key(256);
        var wrong = key(256);
        var shortKey = key(128);
        assertThrows(IllegalStateException.class, () -> new PrivateWorkspace(file(), shortKey));
        assertFalse(Files.exists(file()));
        try (var workspace = new PrivateWorkspace(file(), key)) {
            workspace.putMetadata("decision", MARK);
            assertThrows(IllegalStateException.class, () -> new PrivateWorkspace(file(), key));
        }
        var good = Files.readAllBytes(file());
        assertThrows(IllegalStateException.class, () -> new PrivateWorkspace(file(), wrong));
        assertArrayEquals(good, Files.readAllBytes(file()));
        for (int index : List.of(7, 9, 24, good.length - 1)) {
            var broken = good.clone();
            broken[index] ^= 1;
            Files.write(file(), broken);
            assertThrows(IllegalStateException.class, () -> new PrivateWorkspace(file(), key));
            assertArrayEquals(broken, Files.readAllBytes(file()));
        }
        Files.write(file(), new byte[0]);
        assertThrows(IllegalStateException.class, () -> new PrivateWorkspace(file(), key));
        assertEquals(0, Files.size(file()));
        Files.write(file(), good);
        try (var restored = new PrivateWorkspace(file(), key)) {
            assertEquals(Optional.of(MARK), restored.metadata("decision"));
        }
    }

    @Test
    void externalChangePreventsAcknowledgementAndPoisonsUnpublishedMemoryState() throws Exception {
        var key = key(256);
        byte[] prior;
        try (var workspace = new PrivateWorkspace(file(), key)) {
            workspace.putMetadata("decision", "before");
            prior = Files.readAllBytes(file());
            byte[] corrupt = prior.clone();
            corrupt[corrupt.length - 1] ^= 1;
            Files.write(file(), corrupt);
            assertThrows(IllegalStateException.class,
                    () -> workspace.inbox().commit(FIRST.source(), STATE, List.of(ITEM)));
            assertArrayEquals(corrupt, Files.readAllBytes(file()));
            assertThrows(IllegalStateException.class, () -> workspace.inbox().state(FIRST.source()));
            assertThrows(IllegalStateException.class, () -> workspace.putMetadata("decision", "after"));
            assertThrows(IllegalStateException.class, () -> workspace.tasks().find(task(1, null, Task.Status.OPEN).id()));
            checkFiles();
        }
        Files.write(file(), prior);
        try (var workspace = new PrivateWorkspace(file(), key)) {
            assertEquals(SourceState.initial(), workspace.inbox().state(FIRST.source()));
            assertEquals(Optional.of("before"), workspace.metadata("decision"));
        }
    }

    @Test
    void isolatedFromPlainMainDatabaseAndSerializesConcurrentWriters() throws Exception {
        var key = key(256);
        var main = dir.resolve("inbox.db");
        new SqliteInboxStore(main);
        byte[] before = Files.readAllBytes(main);
        assertThrows(IllegalStateException.class, () -> new PrivateWorkspace(main, key));
        assertArrayEquals(before, Files.readAllBytes(main));
        try (var workspace = new PrivateWorkspace(file(), key)) {
            var results = StorageConcurrencyTest.race(
                    () -> workspace.tasks().save(task(1, null, Task.Status.OPEN), 0),
                    () -> workspace.tasks().save(task(2, TIME, Task.Status.OPEN), 0));
            assertEquals(2, results.size());
        }
        var encrypted = Files.readAllBytes(file());
        assertThrows(IllegalStateException.class, () -> new SqliteInboxStore(file()));
        assertArrayEquals(encrypted, Files.readAllBytes(file()));
        try (var workspace = new PrivateWorkspace(file(), key)) {
            assertEquals(2, workspace.tasks().page(TaskStore.Query.all(), Optional.empty(), 10).entries().size());
        }
        assertTrue(new SqliteTaskRepository(main).page(TaskStore.Query.all(), Optional.empty(), 1).entries().isEmpty());
    }
}
