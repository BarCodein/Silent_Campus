package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.domain.Task.Status.*;
import static org.quietcampus.storage.TaskFixture.*;

class StorageConcurrencyTest {
    @TempDir Path dir;

    private Path file() {
        return dir.resolve("竞争与恢复.db");
    }

    static <T> List<T> race(Callable<T> first, Callable<T> second) throws Exception {
        var gate = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var left = executor.submit(() -> {
                gate.await(10, TimeUnit.SECONDS);
                return first.call();
            });
            var right = executor.submit(() -> {
                gate.await(10, TimeUnit.SECONDS);
                return second.call();
            });
            return List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS));
        }
    }

    private static boolean commit(Runnable write) {
        try {
            write.run();
            return true;
        } catch (ConcurrentModificationException expected) {
            return false;
        }
    }

    @Test
    void concurrentCreationAndIdenticalDeliveryReturnTheSameVersion() throws Exception {
        var task = task(1, TIME, OPEN);
        var results = race(() -> new SqliteTaskStore(file()).save(task, 0),
                () -> new SqliteTaskStore(file()).save(task, 0));
        assertEquals(results.getFirst(), results.getLast());
        assertEquals(1, results.getFirst().version());
        var entries = new SqliteTaskStore(file()).page(TaskQuery.all(), Optional.empty(), 10).entries();
        assertEquals(List.of(results.getFirst()), entries);
    }

    @Test
    void simultaneousFirstOpenAcrossEightSourcesKeepsAllCheckpointsAndEvidence() throws Exception {
        int clients = 8;
        var gate = new CyclicBarrier(clients);
        var writes = new ArrayList<Future<Task>>();
        try (var executor = Executors.newFixedThreadPool(clients)) {
            for (int index = 0; index < clients; index++) {
                var key = new ItemKey(new SourceKey("demo", "a" + index, "same"), "same");
                var task = task(index, TIME, OPEN, key);
                writes.add(executor.submit(() -> {
                    gate.await(10, TimeUnit.SECONDS);
                    addItem(file(), key, 1);
                    return new SqliteTaskStore(file()).save(task, 0).task();
                }));
            }
            var expected = new ArrayList<Task>();
            for (var write : writes) {
                expected.add(write.get(20, TimeUnit.SECONDS));
            }
            var page = new SqliteTaskStore(file()).page(TaskQuery.all(), Optional.empty(), clients);
            assertEquals(expected, page.entries().stream().map(SqliteTaskStore.Snapshot::task).toList());
            assertTrue(page.next().isEmpty());
            var inbox = new SqliteInboxStore(file());
            for (var task : expected) {
                var key = task.evidence().getFirst();
                assertEquals(key, inbox.items(key.source()).getFirst().key());
                assertEquals(1, inbox.state(key.source()).generation());
            }
        }
    }

    @Test
    void competingEditsHaveOneWinnerAndTheLoserCanReloadAndSave() throws Exception {
        addItem(file(), FIRST, 1);
        addItem(file(), SECOND, 1);
        var left = new SqliteTaskStore(file());
        var right = new SqliteTaskStore(file());
        left.save(task(1, TIME, OPEN), 0);
        var a = task(1, null, COMPLETED, FIRST, SECOND);
        var b = task(1, TIME, CANCELLED, SECOND);
        var outcomes = race(() -> commit(() -> left.save(a, 1)), () -> commit(() -> right.save(b, 1)));
        assertNotEquals(outcomes.getFirst(), outcomes.getLast());
        var reopened = new SqliteTaskStore(file());
        var saved = reopened.find(a.id()).orElseThrow();
        assertEquals(2, saved.version());
        assertEquals(outcomes.getFirst() ? a : b, saved.task());
        var next = task(1, TIME, NEEDS_CONFIRMATION, SECOND, FIRST);
        var merged = reopened.save(next, saved.version());
        assertEquals(3, merged.version());
        assertEquals(merged, right.find(a.id()).orElseThrow());
    }

    @Test
    void concurrentPagesCannotMixACursorWithTheLosingRevision() throws Exception {
        addItem(file(), FIRST, 1);
        var left = new SqliteInboxStore(file());
        var right = new SqliteInboxStore(file());
        var a = item(FIRST, 2);
        var b = item(FIRST, 3);
        var outcomes = race(() -> commit(() -> left.commit(FIRST.source(), state(2, "a"), List.of(a))),
                () -> commit(() -> right.commit(FIRST.source(), state(2, "b"), List.of(b))));
        assertNotEquals(outcomes.getFirst(), outcomes.getLast());
        var reopened = new SqliteInboxStore(file());
        assertEquals(state(2, outcomes.getFirst() ? "a" : "b"), reopened.state(FIRST.source()));
        assertEquals(List.of(outcomes.getFirst() ? a : b), reopened.items(FIRST.source()));
        reopened.commit(FIRST.source(), state(3, "resumed"), List.of(a, b));
        assertEquals(state(3, "resumed"), right.state(FIRST.source()));
        assertEquals(List.of(b), left.items(FIRST.source()));
    }

    @Test
    void readDuringInterruptedWriteSeesPreviousCommitAndRollbackReleasesLock() throws Exception {
        var store = new SqliteTaskStore(file());
        var original = store.save(task(1, TIME, OPEN), 0);
        var database = new SqliteDatabase(file());
        try (var worker = Executors.newSingleThreadExecutor()) {
            var result = worker.submit(() -> {
                assertThrows(CancellationException.class, () -> database.write(connection -> {
                    try (var update = connection.createStatement()) {
                        assertEquals(1, update.executeUpdate("UPDATE tasks SET status='COMPLETED', version=2"));
                    }
                    assertEquals(original, store.find(original.task().id()).orElseThrow());
                    Thread.currentThread().interrupt();
                    return null;
                }));
                return Thread.currentThread().isInterrupted();
            });
            assertTrue(result.get(15, TimeUnit.SECONDS));
        }
        var reopened = new SqliteTaskStore(file());
        assertEquals(original, reopened.find(original.task().id()).orElseThrow());
        assertEquals(2, reopened.save(task(1, TIME, COMPLETED), 1).version());
    }

    @Test
    void busyCommitRollsBackUnpublishedChangesAndCanBeRetriedAfterReaderCloses() throws SQLException {
        var store = new SqliteTaskStore(file());
        var original = store.save(task(1, TIME, OPEN), 0);
        var database = new SqliteDatabase(file());
        try (var reader = DriverManager.getConnection("jdbc:sqlite:" + file());
             var sql = reader.createStatement()) {
            // 回滚日志模式下读事务保持共享锁。写入可执行，到 COMMIT 申请独占锁时才失败。
            sql.execute("PRAGMA journal_mode=DELETE");
            sql.execute("BEGIN");
            try (var row = sql.executeQuery("SELECT version FROM tasks")) {
                assertTrue(row.next());
                assertEquals(1, row.getInt(1));
            }
            var failure = assertThrows(IllegalStateException.class, () -> database.write(connection -> {
                try (var update = connection.createStatement()) {
                    update.execute("PRAGMA busy_timeout=0");
                    assertEquals(1, update.executeUpdate("UPDATE tasks SET status='CANCELLED', version=2"));
                }
                return null;
            }));
            assertEquals(5, assertInstanceOf(SQLException.class, failure.getCause()).getErrorCode(), "SQLITE_BUSY");
            sql.execute("COMMIT");
        }
        var reopened = new SqliteTaskStore(file());
        assertEquals(original, reopened.find(original.task().id()).orElseThrow());
        var result = reopened.save(task(1, TIME, CANCELLED), original.version());
        assertEquals(result, store.find(original.task().id()).orElseThrow());
    }

    @Test
    void ignoredNewOrEditedItemMustNotAdvanceTheCursor() throws SQLException {
        addItem(file(), FIRST, 1);
        var inbox = new SqliteInboxStore(file());
        var previous = inbox.state(FIRST.source());
        var items = inbox.items(FIRST.source());
        var next = state(2, "next");
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file());
             var sql = connection.createStatement()) {
            sql.execute("CREATE TRIGGER skip_item BEFORE INSERT ON items BEGIN SELECT RAISE(IGNORE); END");
            var fresh = item(new ItemKey(FIRST.source(), "fresh"), 1);
            assertThrows(IllegalStateException.class, () -> inbox.commit(FIRST.source(), next, List.of(fresh)));
            assertThrows(IllegalStateException.class,
                    () -> inbox.commit(FIRST.source(), next, List.of(item(FIRST, 2))));
            assertEquals(previous, inbox.state(FIRST.source()));
            assertEquals(items, inbox.items(FIRST.source()));
        }
    }

    @Test
    void sqlFailurePartwayThroughPageRollsBackEditsAndCanResumeFromPreviousCursor() throws SQLException {
        addItem(file(), FIRST, 1);
        var reader = new SqliteInboxStore(file());
        var before = reader.state(FIRST.source());
        var items = reader.items(FIRST.source());
        var page = List.of(item(FIRST, 9), item(new ItemKey(FIRST.source(), "blocked"), 1));
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file());
             var sql = connection.createStatement()) {
            sql.execute("""
                    CREATE TRIGGER fail_second BEFORE INSERT ON items WHEN NEW.local_id='blocked'
                    BEGIN SELECT RAISE(ABORT, 'synthetic failure'); END""");
            var error = assertThrows(IllegalStateException.class,
                    () -> reader.commit(FIRST.source(), state(2, "next"), page));
            assertInstanceOf(SQLException.class, error.getCause());
            var reopened = new SqliteInboxStore(file());
            assertEquals(before, reopened.state(FIRST.source()));
            assertEquals(items, reopened.items(FIRST.source()));
            sql.execute("DROP TRIGGER fail_second");
        }
        new SqliteInboxStore(file()).commit(FIRST.source(), state(2, "next"), page);
        assertEquals(state(2, "next"), reader.state(FIRST.source()));
        assertEquals(2, reader.items(FIRST.source()).size());
        assertTrue(reader.items(FIRST.source()).containsAll(page));
    }

    private static SourceState state(long generation, String cursor) {
        return new SourceState(generation, Optional.of(cursor), SourceState.Status.MORE, Optional.of(TIME));
    }

    private static RawItem item(ItemKey key, long revision) {
        return new RawItem(key, revision, RawItem.Kind.ASSIGNMENT, "练习", "", TIME,
                Optional.of(TIME), RawItem.Progress.OPEN);
    }
}
