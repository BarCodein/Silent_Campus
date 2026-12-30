package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.quietcampus.core.TaskStore.Snapshot;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.domain.Task.Status.*;

class LocalTaskActionsTest {
    private static final UUID ID = new UUID(0, 17);
    private static final ItemKey A = new ItemKey(new SourceKey("fixture", "one", "group"), "item");
    private static final ItemKey B = new ItemKey(new SourceKey("fixture", "two", "group"), "item");
    private static final ItemKey C = new ItemKey(new SourceKey("fixture", "one", "other"), "item");
    private static final Optional<Instant> DUE = Optional.of(Instant.EPOCH.plusNanos(1));
    private static final Task ORIGINAL = new Task(ID, "合成任务", DUE, OPEN, Task.Urgency.URGENT,
            Task.Handler.AGENT_CANDIDATE, List.of(A, B));
    private static final Task FINISHED = withStatus(ORIGINAL, COMPLETED);

    private static Task withStatus(Task task, Task.Status status) {
        return new Task(task.id(), task.title(), task.dueAt(), status,
                task.urgency(), task.handler(), task.evidence());
    }

    /** 只支持已有任务，故意不接受隐式创建或遍历整个任务库。 */
    private static class Memory implements TaskStore {
        final AtomicReference<Snapshot> current = new AtomicReference<>(new Snapshot(ORIGINAL, 7));
        final AtomicInteger saves = new AtomicInteger();
        final AtomicInteger reads = new AtomicInteger();

        @Override
        public Optional<Snapshot> find(UUID id) {
            reads.incrementAndGet();
            return Optional.ofNullable(current.get()).filter(snapshot -> snapshot.task().id().equals(id));
        }

        @Override
        public Snapshot save(Task task, long expectedVersion) {
            saves.incrementAndGet();
            assertEquals(ID, task.id());
            assertTrue(expectedVersion > 0);
            var before = current.get();
            if (before == null || before.version() != expectedVersion) {
                throw new ConcurrentModificationException();
            }
            var saved = new Snapshot(task, expectedVersion + 1);
            if (!current.compareAndSet(before, saved)) {
                throw new ConcurrentModificationException();
            }
            return saved;
        }

        @Override
        public Page page(Query query, Optional<Cursor> after, int limit) {
            throw new AssertionError("Status changes must use the task ID");
        }
    }

    private final Memory store = new Memory();
    private final LocalTaskActions actions = new LocalTaskActions(store);

    @Test
    void explicitCompletionAndReopenPreserveEvidenceOrderAndAllMetadataAcrossRetries() {
        assertEquals(FINISHED, actions.setStatus(ORIGINAL, COMPLETED));
        assertEquals(new Snapshot(FINISHED, 8), store.current.get());
        assertEquals(FINISHED, new LocalTaskActions(store).setStatus(ORIGINAL, COMPLETED));
        assertEquals(FINISHED, actions.setStatus(FINISHED, COMPLETED));
        assertEquals(1, store.saves.get());
        assertEquals(ORIGINAL, actions.setStatus(FINISHED, OPEN));
        assertEquals(ORIGINAL, actions.setStatus(FINISHED, OPEN));
        assertEquals(new Snapshot(ORIGINAL, 9), store.current.get());
        assertEquals(2, store.saves.get());
    }

    @Test
    void manualTaskCanToggleWithoutInventingEvidenceOrDeadline() {
        var manual = new Task(ID, "手工任务", Optional.empty(), OPEN, Task.Urgency.UNASSESSED,
                Task.Handler.HUMAN, List.of());
        store.current.set(new Snapshot(manual, 1));
        var done = actions.setStatus(manual, COMPLETED);
        assertEquals(withStatus(manual, COMPLETED), done);
        assertEquals(manual, actions.setStatus(done, OPEN));
    }

    @Test
    void localCompletionDoesNotInterpretOrWriteBackUnknownSourceProgress() {
        var item = new RawItem(A, 2, RawItem.Kind.QUIZ, "模拟测验", "样本正文",
                Instant.EPOCH, DUE, RawItem.Progress.UNKNOWN);
        var inbox = new SyncFixture.Memory();
        var state = new SourceState(1, Optional.of("next"), SourceState.Status.MORE, Optional.of(Instant.EPOCH));
        inbox.commit(A.source(), state, List.of(item));
        var task = new Task(ID, item.title(), item.dueAt(), OPEN, Task.Urgency.BRIEFING,
                Task.Handler.HUMAN, List.of(item.key()));
        store.current.set(new Snapshot(task, 3));
        assertEquals(task, actions.setStatus(task, OPEN));
        assertEquals(0, store.saves.get());
        assertEquals(withStatus(task, COMPLETED), actions.setStatus(task, COMPLETED));
        assertEquals(List.of(item), inbox.items(A.source()));
        assertEquals(RawItem.Progress.UNKNOWN, inbox.items(A.source()).getFirst().progress());
        assertEquals(state, inbox.state(A.source()));
    }

    @ParameterizedTest
    @EnumSource(value = Task.Status.class, names = {"NEEDS_CONFIRMATION", "CANCELLED"})
    void unsupportedStatusesCannotBypassReviewOrReopenCancelledTasks(Task.Status blocked) {
        var unsupported = withStatus(ORIGINAL, blocked);
        store.current.set(new Snapshot(unsupported, 8));
        assertThrows(IllegalArgumentException.class, () -> actions.setStatus(unsupported, COMPLETED));
        assertThrows(IllegalArgumentException.class, () -> actions.setStatus(unsupported, OPEN));
        assertThrows(IllegalArgumentException.class, () -> actions.setStatus(unsupported, blocked));
        assertThrows(IllegalArgumentException.class, () -> actions.setStatus(ORIGINAL, blocked));
        assertEquals(0, store.reads.get());
        assertThrows(ConcurrentModificationException.class, () -> actions.setStatus(ORIGINAL, COMPLETED));
        assertEquals(0, store.saves.get());
        assertEquals(unsupported, store.current.get().task());
    }

    static Stream<Task> edits() {
        return Stream.of(
                new Task(ID, "已修改", DUE, OPEN, ORIGINAL.urgency(), ORIGINAL.handler(), List.of(A, B)),
                new Task(ID, ORIGINAL.title(), Optional.of(Instant.EPOCH), OPEN,
                        ORIGINAL.urgency(), ORIGINAL.handler(), List.of(A, B)),
                new Task(ID, ORIGINAL.title(), Optional.empty(), OPEN,
                        ORIGINAL.urgency(), ORIGINAL.handler(), List.of(A, B)),
                new Task(ID, ORIGINAL.title(), DUE, OPEN, Task.Urgency.BRIEFING, ORIGINAL.handler(), List.of(A, B)),
                new Task(ID, ORIGINAL.title(), DUE, OPEN, ORIGINAL.urgency(), Task.Handler.HUMAN, List.of(A, B)),
                new Task(ID, ORIGINAL.title(), DUE, OPEN, ORIGINAL.urgency(), ORIGINAL.handler(), List.of(B, A)),
                new Task(ID, ORIGINAL.title(), DUE, OPEN, ORIGINAL.urgency(), ORIGINAL.handler(), List.of(A, C)),
                new Task(ID, ORIGINAL.title(), DUE, OPEN, ORIGINAL.urgency(), ORIGINAL.handler(), List.of(A)));
    }

    @ParameterizedTest
    @MethodSource("edits")
    void staleNonStatusFieldsConflictEvenIfTargetAlreadyReached(Task edited) {
        for (var status : List.of(OPEN, COMPLETED)) {
            var other = new Snapshot(withStatus(edited, status), 10);
            store.current.set(other);
            assertThrows(ConcurrentModificationException.class, () -> actions.setStatus(ORIGINAL, COMPLETED));
            assertThrows(ConcurrentModificationException.class, () -> actions.setStatus(FINISHED, OPEN));
            assertSame(other, store.current.get());
        }
        assertEquals(0, store.saves.get());
    }

    @Test
    void missingTaskDoesNotRecreateOrChangeAnotherTask() {
        var other = new Task(new UUID(0, 19), ORIGINAL.title(), DUE, OPEN, ORIGINAL.urgency(),
                ORIGINAL.handler(), ORIGINAL.evidence());
        store.current.set(new Snapshot(other, 7));
        assertThrows(ConcurrentModificationException.class, () -> actions.setStatus(ORIGINAL, COMPLETED));
        assertEquals(other, store.current.get().task());
        assertEquals(0, store.saves.get());
    }

    @Test
    void simultaneousCompletionConvergesAfterOneVersionConflict() throws Exception {
        var ready = new CountDownLatch(2);
        var racing = new Memory() {
            @Override
            public Snapshot save(Task task, long expectedVersion) {
                ready.countDown();
                try {
                    assertTrue(ready.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException error) {
                    throw new AssertionError(error);
                }
                return super.save(task, expectedVersion);
            }
        };
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var left = workers.submit(() -> new LocalTaskActions(racing).setStatus(ORIGINAL, COMPLETED));
            var right = workers.submit(() -> new LocalTaskActions(racing).setStatus(ORIGINAL, COMPLETED));
            assertEquals(FINISHED, left.get(5, TimeUnit.SECONDS));
            assertEquals(FINISHED, right.get(5, TimeUnit.SECONDS));
        }
        assertEquals(new Snapshot(FINISHED, 8), racing.current.get());
        assertEquals(2, racing.saves.get());
        assertEquals(3, racing.reads.get());
    }

    @Test
    void competingEditOrDeletionAfterReadNeverCausesBlindRetry() {
        for (var winner : List.of(Optional.of(withStatus(edits().findFirst().orElseThrow(), COMPLETED)),
                Optional.of(ORIGINAL), Optional.<Task>empty())) {
            var competing = new Memory() {
                @Override
                public Snapshot save(Task task, long expectedVersion) {
                    current.set(winner.map(other -> new Snapshot(other, 9)).orElse(null));
                    return super.save(task, expectedVersion);
                }
            };
            var service = new LocalTaskActions(competing);
            assertThrows(ConcurrentModificationException.class, () -> service.setStatus(ORIGINAL, COMPLETED));
            assertEquals(1, competing.saves.get());
            assertEquals(2, competing.reads.get());
            assertEquals(winner, Optional.ofNullable(competing.current.get()).map(Snapshot::task));
        }
    }

    @Test
    void readFailureAtEitherLookupPropagatesWithoutRetryingAWrite() {
        for (int failAt : List.of(1, 2)) {
            var failure = new IllegalStateException("Read failed");
            var broken = new Memory() {
                @Override
                public Optional<Snapshot> find(UUID id) {
                    if (reads.get() + 1 == failAt) {
                        throw failure;
                    }
                    return super.find(id);
                }

                @Override
                public Snapshot save(Task task, long expectedVersion) {
                    saves.incrementAndGet();
                    throw new ConcurrentModificationException();
                }
            };
            assertSame(failure, assertThrows(IllegalStateException.class,
                    () -> new LocalTaskActions(broken).setStatus(ORIGINAL, COMPLETED)));
            assertEquals(failAt - 1, broken.saves.get());
            assertEquals(new Snapshot(ORIGINAL, 7), broken.current.get());
        }
    }

    @Test
    void unexpectedAcknowledgementWithSameStatusIsNotASuccessfulWrite() {
        var changed = withStatus(edits().findFirst().orElseThrow(), COMPLETED);
        var broken = new Memory() {
            @Override
            public Snapshot save(Task task, long expectedVersion) {
                return super.save(changed, expectedVersion);
            }
        };
        assertThrows(ConcurrentModificationException.class,
                () -> new LocalTaskActions(broken).setStatus(ORIGINAL, COMPLETED));
        assertEquals(new Snapshot(changed, 8), broken.current.get());
        assertEquals(1, broken.saves.get());
    }

    @Test
    void invalidArgumentsDoNotReachStorage() {
        assertThrows(NullPointerException.class, () -> new LocalTaskActions(null));
        assertThrows(NullPointerException.class, () -> actions.setStatus(null, COMPLETED));
        assertThrows(NullPointerException.class, () -> actions.setStatus(ORIGINAL, null));
        assertEquals(0, store.reads.get());
        assertEquals(0, store.saves.get());
    }

    @Test
    void writeFailureAndCancellationPropagateWithoutFabricatingSuccess() {
        for (var failure : List.of(new IllegalStateException("storage"), new CancellationException())) {
            var broken = new Memory() {
                @Override
                public Snapshot save(Task task, long expectedVersion) {
                    throw failure;
                }
            };
            assertSame(failure, assertThrows(RuntimeException.class,
                    () -> new LocalTaskActions(broken).setStatus(ORIGINAL, COMPLETED)));
            assertEquals(new Snapshot(ORIGINAL, 7), broken.current.get());
            assertEquals(1, broken.reads.get());
        }
    }

    @Test
    void lostAcknowledgementIsNotSilencedAndExplicitRetryDoesNotWriteAgain() {
        var uncertain = new Memory() {
            @Override
            public Snapshot save(Task task, long expectedVersion) {
                super.save(task, expectedVersion);
                throw new IllegalStateException("Acknowledgement lost");
            }
        };
        assertThrows(IllegalStateException.class,
                () -> new LocalTaskActions(uncertain).setStatus(ORIGINAL, COMPLETED));
        assertEquals(FINISHED, new LocalTaskActions(uncertain).setStatus(ORIGINAL, COMPLETED));
        assertEquals(1, uncertain.saves.get());
        assertEquals(new Snapshot(FINISHED, 8), uncertain.current.get());
    }
}
