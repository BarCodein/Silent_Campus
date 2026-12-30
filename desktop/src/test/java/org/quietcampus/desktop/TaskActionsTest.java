package org.quietcampus.desktop;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.quietcampus.domain.Task;

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.domain.Task.Status.*;

class TaskActionsTest {
    private enum ReloadFailure { THROWN, EXCEPTIONAL, CANCELLED_STAGE, NULL_STAGE, NULL_LIST, NULL_TASK, DUPLICATE }

    private static final Agenda EMPTY = new Agenda(List.of(), List.of(), java.util.Map.of());
    private enum Failure {
        THROWN, EXCEPTIONAL, CANCELLED_STAGE, NULL_STAGE, NULL_RESULT, OTHER_ID, WRONG_STATUS,
        CHANGED_TITLE, CONFLICT, BUSY
    }

    private static Task sample(int number, Task.Status status) {
        return new Task(new UUID(0, number), "同名任务", Optional.empty(), status,
                Task.Urgency.UNASSESSED, Task.Handler.HUMAN, List.of());
    }

    private final LinkedBlockingQueue<Runnable> queue = new LinkedBlockingQueue<>();
    private final List<Optional<Task>> results = new ArrayList<>();
    private final Thread caller = Thread.currentThread();

    private TaskActions actions(BiFunction<Task, Task.Status, CompletionStage<Task>> callback) {
        return new TaskActions(callback, queue::add, (original, result) -> {
            assertSame(caller, Thread.currentThread());
            results.add(result);
        });
    }

    private void receive() throws InterruptedException {
        var delivery = queue.poll(5, TimeUnit.SECONDS);
        assertNotNull(delivery, "Missing task result");
        delivery.run();
    }

    private TaskCommands commands(Supplier<CompletionStage<List<Task>>> read) {
        return new TaskCommands() {
            @Override
            public CompletionStage<List<Task>> reload() {
                assertNotSame(caller, Thread.currentThread());
                return read.get();
            }

            @Override
            public CompletionStage<Task> apply(Task task, Task.Status status) {
                return CompletableFuture.failedStage(new ConcurrentModificationException());
            }
        };
    }

    @Test
    void reloadAndSavesExcludeEachOtherUntilTheUiConsumesTheReply() throws Exception {
        var calls = new AtomicInteger();
        var reads = new ArrayList<Optional<Agenda>>();
        var original = sample(1, OPEN);
        try (var actions = actions(commands(() -> {
            calls.incrementAndGet();
            return CompletableFuture.completedStage(List.of(sample(1, COMPLETED)));
        }))) {
            assertTrue(actions.submit(original));
            assertFalse(actions.reload(EMPTY, reads::add));
            receive();
            assertTrue(actions.error(original).orElseThrow().contains("F5"));
            assertTrue(actions.reload(EMPTY, reads::add));
            assertFalse(actions.reload(EMPTY, reads::add));
            assertFalse(actions.submit(sample(2, OPEN)));
            receive();
            assertEquals(1, calls.get());
            assertEquals(1, reads.getFirst().orElseThrow().taskCount());
            assertTrue(actions.error(original).isEmpty());
            assertTrue(actions.canReload());
        }
    }

    @ParameterizedTest
    @EnumSource(ReloadFailure.class)
    void malformedOrInterruptedReloadIsDifferentFromAnEmptySnapshot(ReloadFailure failure) throws Exception {
        var calls = new AtomicInteger();
        var reads = new ArrayList<Optional<Agenda>>();
        var item = sample(1, OPEN);
        try (var actions = actions(commands(() -> {
            if (calls.incrementAndGet() > 1) {
                return CompletableFuture.completedStage(List.of());
            }
            return switch (failure) {
                case THROWN -> throw new IllegalStateException();
                case EXCEPTIONAL -> CompletableFuture.failedStage(new IllegalArgumentException());
                case CANCELLED_STAGE -> {
                    var reply = new CompletableFuture<List<Task>>();
                    reply.cancel(false);
                    yield reply;
                }
                case NULL_STAGE -> null;
                case NULL_LIST -> CompletableFuture.completedStage(null);
                case NULL_TASK -> CompletableFuture.completedStage(java.util.Arrays.asList(item, null));
                case DUPLICATE -> CompletableFuture.completedStage(List.of(item, sample(1, COMPLETED)));
            };
        }))) {
            assertTrue(actions.submit(item));
            receive();
            assertTrue(actions.reload(EMPTY, reads::add));
            receive();
            assertEquals(List.of(Optional.empty()), reads);
            assertTrue(actions.error(item).isPresent());
            assertTrue(actions.reload(EMPTY, reads::add));
            receive();
            assertEquals(0, reads.getLast().orElseThrow().taskCount());
            assertTrue(actions.error(item).isEmpty());
        }
    }

    @Test
    void onlyTaskCommandsEnablesReloadAndClosingInvalidatesThePendingResult() throws Exception {
        try (var old = actions((task, target) -> CompletableFuture.completedStage(task));
             var readOnly = actions(null)) {
            assertFalse(old.reload(EMPTY, ignored -> fail()));
            assertFalse(readOnly.reload(EMPTY, ignored -> fail()));
        }
        var results = new ArrayList<Optional<Agenda>>();
        var delayed = new CompletableFuture<List<Task>>();
        var actions = actions(commands(() -> delayed));
        assertTrue(actions.reload(EMPTY, results::add));
        actions.close();
        delayed.complete(List.of(sample(1, OPEN)));
        receive();
        assertTrue(results.isEmpty());
        assertFalse(actions.canReload());
    }

    @Test
    void onlyOpenAndCompletedAllowChangesAndTheyRequireAnInjectedWriter() {
        try (var readOnly = actions(null);
             var editable = actions((task, target) -> fail("Invalid transition"))) {
            for (var status : Task.Status.values()) {
                var task = sample(1, status);
                assertFalse(readOnly.editable(task));
                assertFalse(readOnly.submit(task));
                if (status == NEEDS_CONFIRMATION || status == CANCELLED) {
                    assertFalse(editable.editable(task));
                    assertFalse(editable.submit(task));
                } else {
                    assertTrue(editable.editable(task));
                }
            }
        }
    }

    @Test
    void concurrentRepliesAreMatchedToIdsAndRapidClicksDoNotDuplicateWrites() throws Exception {
        var first = new CompletableFuture<Task>();
        var second = new CompletableFuture<Task>();
        var calls = new AtomicInteger();
        var open = sample(1, OPEN);
        var done = sample(2, COMPLETED);
        try (var actions = actions((task, target) -> {
            assertNotSame(caller, Thread.currentThread());
            calls.incrementAndGet();
            if (task.equals(open)) {
                assertEquals(COMPLETED, target);
                return first.minimalCompletionStage();
            }
            assertEquals(done, task);
            assertEquals(OPEN, target);
            return second;
        })) {
            assertTrue(actions.submit(open));
            assertFalse(actions.submit(open));
            assertFalse(actions.submit(sample(1, COMPLETED)));
            assertTrue(actions.submit(done));
            second.complete(sample(2, OPEN));
            receive();
            assertTrue(actions.pending(open));
            assertFalse(actions.pending(done));
            first.complete(sample(1, COMPLETED));
            assertFalse(actions.submit(open));
            receive();
            assertEquals(2, calls.get());
            assertEquals(List.of(Optional.of(sample(2, OPEN)), Optional.of(sample(1, COMPLETED))), results);
        }
    }

    @ParameterizedTest
    @EnumSource(Failure.class)
    void failuresAndMalformedReceiptsLeaveTheOriginalStateAndAllowRetry(Failure failure) throws Exception {
        var attempts = new AtomicInteger();
        try (var actions = actions((task, target) -> {
            if (attempts.incrementAndGet() > 1) {
                return CompletableFuture.completedStage(sample(1, target));
            }
            return switch (failure) {
                case THROWN -> throw new IllegalStateException();
                case EXCEPTIONAL -> CompletableFuture.failedStage(new IllegalStateException());
                case CANCELLED_STAGE -> {
                    var stage = new CompletableFuture<Task>();
                    stage.cancel(false);
                    yield stage;
                }
                case NULL_STAGE -> null;
                case NULL_RESULT -> CompletableFuture.completedStage(null);
                case OTHER_ID -> CompletableFuture.completedStage(sample(2, target));
                case WRONG_STATUS -> CompletableFuture.completedStage(task);
                case CHANGED_TITLE -> CompletableFuture.completedStage(new Task(task.id(), "另一标题", task.dueAt(),
                        target, task.urgency(), task.handler(), task.evidence()));
                case CONFLICT -> CompletableFuture.failedStage(new ConcurrentModificationException("test-only"));
                case BUSY -> CompletableFuture.failedStage(new RejectedExecutionException("test-only"));
            };
        })) {
            var task = sample(1, OPEN);
            assertTrue(actions.submit(task));
            receive();
            assertEquals(List.of(Optional.empty()), results);
            assertFalse(actions.pending(task));
            String feedback = actions.error(task).orElseThrow();
            assertFalse(feedback.contains("test-only"));
            assertEquals(failure == Failure.CONFLICT, feedback.contains("别处变动"));
            assertEquals(failure == Failure.BUSY, feedback.contains("繁忙"));
            assertTrue(actions.error(sample(2, OPEN)).isEmpty());
            assertTrue(actions.submit(task));
            assertTrue(actions.error(task).isEmpty());
            receive();
            assertEquals(Optional.of(sample(1, COMPLETED)), results.getLast());
        }
    }

    @Test
    void closeDoesNotDropAnAcceptedWriteOrSendItsLateResultToTheUi() throws Exception {
        var stage = new CompletableFuture<Task>();
        var calls = new AtomicInteger();
        var actions = actions((task, target) -> {
            calls.incrementAndGet();
            return stage;
        });
        assertTrue(actions.submit(sample(1, OPEN)));
        actions.close();
        assertFalse(actions.submit(sample(2, OPEN)));
        stage.complete(sample(1, COMPLETED));
        receive();
        assertEquals(1, calls.get());
        assertTrue(results.isEmpty());
    }
}
