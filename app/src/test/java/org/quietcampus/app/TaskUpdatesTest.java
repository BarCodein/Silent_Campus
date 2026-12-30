package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.TaskStore;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.SqliteInboxStore;
import org.quietcampus.storage.SqliteTaskRepository;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class TaskUpdatesTest {
    @TempDir Path directory;

    @Test
    void twoWindowsCanRepeatTheSameActionWithoutChangingTheSourceOrLosingEvidence() throws Exception {
        Path file = directory.resolve("demo.db");
        var first = DemoWorkspace.load(file);
        var sample = first.tasks().getFirst();
        var one = first.changes();
        var two = DemoWorkspace.load(file).changes();
        var done = one.apply(sample, Task.Status.COMPLETED).toCompletableFuture();
        var alsoDone = two.apply(sample, Task.Status.COMPLETED).toCompletableFuture();
        var saved = done.get(10, TimeUnit.SECONDS);
        assertEquals(saved, alsoDone.get(10, TimeUnit.SECONDS));
        assertEquals(Task.Status.COMPLETED, saved.status());
        assertEquals(sample.evidence(), saved.evidence());
        assertEquals(first.items(), new SqliteInboxStore(file).items(Main.DEMO));
        assertEquals(2, new SqliteTaskRepository(file).find(sample.id()).orElseThrow().version());
        assertTrue(DemoWorkspace.load(file).tasks().contains(saved));
        var reverted = two.apply(saved, Task.Status.OPEN).toCompletableFuture().get(10, TimeUnit.SECONDS);
        assertEquals(sample, reverted);
        assertEquals(first.tasks(), DemoWorkspace.load(file).tasks());
    }

    @Test
    void staleDisplayCannotOverwriteAChangedDeadlineAndAnErrorDoesNotBlockNextWrite() throws Exception {
        Path file = directory.resolve("update.db");
        var sample = DemoWorkspace.load(file).tasks().getFirst();
        var store = new SqliteTaskRepository(file);
        var updates = new TaskUpdates(store);
        var changed = new Task(sample.id(), sample.title(), Optional.empty(), sample.status(),
                sample.urgency(), sample.handler(), sample.evidence());
        store.save(changed, 1);
        var stale = updates.apply(sample, Task.Status.COMPLETED).toCompletableFuture();
        var error = assertThrows(ExecutionException.class, () -> stale.get(10, TimeUnit.SECONDS));
        assertInstanceOf(ConcurrentModificationException.class, error.getCause());
        assertEquals(changed, store.find(sample.id()).orElseThrow().task());
        var refreshed = updates.reload().toCompletableFuture().get(10, TimeUnit.SECONDS);
        assertTrue(refreshed.contains(changed));
        assertFalse(refreshed.contains(sample));
        var done = updates.apply(changed, Task.Status.COMPLETED).toCompletableFuture().get(10, TimeUnit.SECONDS);
        assertTrue(done.dueAt().isEmpty());
        assertTrue(DemoWorkspace.load(file).tasks().contains(done));
    }

    @Test
    void reloadFollowsQueuedWriteAndNeverChangesTheSourceCursor() throws Exception {
        Path path = directory.resolve("refresh.db");
        var workspace = DemoWorkspace.load(path);
        var actions = workspace.changes();
        var item = workspace.tasks().getFirst();
        var written = actions.apply(item, Task.Status.COMPLETED).toCompletableFuture();
        var refreshed = actions.reload().toCompletableFuture().get(10, TimeUnit.SECONDS);
        assertEquals(2, refreshed.size());
        assertTrue(refreshed.contains(written.get(10, TimeUnit.SECONDS)));
        assertFalse(refreshed.contains(item));
        assertThrows(UnsupportedOperationException.class, refreshed::clear);
        assertEquals(workspace.state(), new SqliteInboxStore(path).state(Main.DEMO));
    }

    @Test
    void mutationDuringPaginationRestartsOnceAndDiscardsPartialList() throws Exception {
        var file = directory.resolve("paging.db");
        var initial = DemoWorkspace.load(file);
        var last = initial.tasks().getLast();
        var store = new SqliteTaskRepository(file);
        var attempts = new AtomicInteger();
        var actions = new TaskUpdates(new TaskStore() {
            public Optional<Snapshot> find(UUID id) { throw new AssertionError(); }
            public Snapshot save(Task task, long version) { throw new AssertionError(); }

            public Page page(Query query, Optional<Cursor> after, int limit) {
                var page = store.page(query, after, 1);
                if (after.isEmpty() && attempts.incrementAndGet() == 1) {
                    var moved = new Task(last.id(), last.title(), Optional.of(Instant.EPOCH),
                            last.status(), last.urgency(), last.handler(), last.evidence());
                    store.save(moved, 1);
                }
                return page;
            }
        });
        var reloaded = actions.reload().toCompletableFuture().get(10, TimeUnit.SECONDS);
        assertEquals(2, attempts.get());
        assertEquals(2, reloaded.size());
        assertEquals(last.id(), reloaded.getFirst().id());
        assertEquals(initial.tasks().getFirst(), reloaded.getLast());
    }

    @Test
    void blockedStorageCannotPushWritesOntoTheCallingThreadOrGrowAnUnboundedQueue() throws Exception {
        var sample = new Task(UUID.randomUUID(), "离线样例", Optional.empty(), Task.Status.OPEN,
                Task.Urgency.BRIEFING, Task.Handler.HUMAN, List.of());
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var worker = new AtomicReference<Thread>();
        var updates = new TaskUpdates(new TaskStore() {
            public Optional<Snapshot> find(UUID id) {
                worker.set(Thread.currentThread());
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("write not released");
                } catch (InterruptedException ex) {
                    throw new AssertionError(ex);
                }
                return Optional.of(new Snapshot(sample, 1));
            }

            public Snapshot save(Task task, long version) { return new Snapshot(task, version + 1); }
            public Page page(Query query, Optional<Cursor> after, int limit) { throw new AssertionError(); }
        });
        var accepted = new ArrayList<CompletableFuture<Task>>();
        try {
            accepted.add(updates.apply(sample, Task.Status.COMPLETED).toCompletableFuture());
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertNotSame(Thread.currentThread(), worker.get());
            assertFalse(worker.get().isDaemon());
            assertFalse(accepted.getFirst().isDone());
            for (int i = 0; i < 16; i++) {
                accepted.add(updates.apply(sample, Task.Status.COMPLETED).toCompletableFuture());
            }
            var overflow = updates.apply(sample, Task.Status.COMPLETED).toCompletableFuture();
            var error = assertThrows(ExecutionException.class, () -> overflow.get(2, TimeUnit.SECONDS));
            assertInstanceOf(RejectedExecutionException.class, error.getCause());
        } finally {
            release.countDown();
        }
        for (var future : accepted) {
            assertEquals(Task.Status.COMPLETED, future.get(5, TimeUnit.SECONDS).status());
        }
        worker.get().join(5000);
        assertFalse(worker.get().isAlive());
    }
}
