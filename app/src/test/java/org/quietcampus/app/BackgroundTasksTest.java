package org.quietcampus.app;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.ActionOutput;
import org.quietcampus.core.ActionCommands;
import org.quietcampus.core.ActionJournal;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.TaskStore;
import org.quietcampus.core.material.html.HtmlMaterial;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.PrivateActionJournal;
import org.quietcampus.storage.PrivateWorkspace;
import org.quietcampus.storage.SqliteReminderStore;
import org.quietcampus.desktop.WorkspaceSnapshot;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.app.BackgroundTasks.Result.*;
import static org.quietcampus.app.PracticeCampus.SOURCE;

class BackgroundTasksTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-05-03T14:00:00Z"), ZoneOffset.UTC);
    private final PracticeCampus campus = new PracticeCampus(clock);
    private final PluginCatalog plugins = new PluginCatalog(List.of(campus));
    private final SecretKey key = new SecretKeySpec(new byte[32], "AES");
    @TempDir Path root;
    private PrivateWorkspace db;
    private DelegationStore store;
    private RawItem quiz;
    private TaskStore.Snapshot task;

    @BeforeEach void start() throws Exception {
        db = new PrivateWorkspace(root.resolve("practice.qc"), key);
        store = new DelegationStore(db);
        quiz = AutomationPractice.sync(db, plugins, clock).stream()
                .filter(i -> i.key().localId().equals("quiz")).findFirst().orElseThrow();
        task = AutomationPractice.task(db, quiz);
    }

    @AfterEach void end() {
        db.close();
        plugins.close();
    }

    private void reopen() {
        db.close();
        db = PrivateWorkspace.openExisting(root.resolve("practice.qc"), key);
        store = new DelegationStore(db);
        task = AutomationPractice.task(db, quiz);
    }

    private void allow() {
        store.allow(quiz, clock.instant().plusSeconds(60));
    }

    private BackgroundTasks queue(SubmissionPreparation.Solver model, ActionCommands.ReceiptLookup lookup) {
        return new BackgroundTasks(db, plugins, clock, new SubmissionPreparation(plugins, campus, model,
                HtmlMaterial::render), Map.of(SOURCE, campus.supportedActions()), lookup);
    }

    private BackgroundTasks.Decision run(BackgroundTasks worker) throws Exception {
        return worker.submit(task, quiz).toCompletableFuture().get(6, TimeUnit.SECONDS);
    }

    @Test void defaultDenyExpiredRevokedWrongScopeAndChangedRevisionNeverReadQuestions() throws Exception {
        try (var worker = queue(AutomationPractice::answer, campus::lookup)) {
            assertEquals(MANUAL, run(worker).result());
            store.allow(quiz, clock.instant());
            assertEquals(MANUAL, run(worker).result());
            allow();
            var other = new SourceKey(SOURCE.pluginId(), "different", SOURCE.scope());
            assertTrue(store.find(copy(new ItemKey(other, quiz.key().localId()), 1)).isEmpty());
            assertTrue(store.find(copy(quiz.key(), 2)).isEmpty());
            store.revoke(quiz.key());
            assertEquals(MANUAL, run(worker).result());
        }
        assertEquals(0, campus.reads());
    }

    private RawItem copy(ItemKey id, long revision) {
        return new RawItem(id, revision, quiz.kind(), quiz.title(), quiz.body(), quiz.observedAt(),
                quiz.dueAt(), quiz.progress());
    }

    @Test void missingAuthorityAndStaleTaskStopBeforePreparation() throws Exception {
        allow();
        try (var worker = new BackgroundTasks(db, plugins, clock, (i, op, guard) -> fail(), Map.of(), campus::lookup)) {
            assertEquals(MANUAL, run(worker).result());
        }
        Task t = task.task();
        db.tasks().save(new Task(t.id(), "edited", t.dueAt(), t.status(), t.urgency(), t.handler(), t.evidence()),
                task.version());
        try (var worker = queue(AutomationPractice::answer, campus::lookup)) {
            assertEquals(MANUAL, run(worker).result());
            assertEquals(0, campus.reads());
        }
    }

    @Test void anInvalidAnswerFallsBackOnceEvenAfterReplayAndRestart() throws Exception {
        allow();
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        try (var worker = queue((instruction, prompt) -> {
            calls.incrementAndGet();
            return "{}";
        }, campus::lookup)) {
            var results = java.util.stream.IntStream.range(0, 8)
                    .mapToObj(i -> worker.submit(task, quiz).toCompletableFuture()).toList();
            for (var result : results) assertEquals(MANUAL, result.get(8, TimeUnit.SECONDS).result());
        }
        reopen();
        try (var worker = queue((instruction, prompt) -> {
            calls.incrementAndGet();
            return AutomationPractice.answer(instruction, prompt);
        }, campus::lookup)) {
            assertEquals(MANUAL, run(worker).result());
            assertEquals(1, calls.get());
            assertTrue(store.previous(quiz.key()).isEmpty());
            assertEquals(0, campus.confirmed());
            allow();
            assertEquals(COMPLETED, run(worker).result());
            assertEquals(2, calls.get());
            assertEquals(1, campus.confirmed());
        }
    }

    @Test void crashAfterPreparationClaimCannotReadTheQuestionsAgain() throws Exception {
        allow();
        var original = store.find(quiz).orElseThrow();
        assertTrue(store.claimPreparation(quiz, original));
        reopen();
        try (var worker = queue(AutomationPractice::answer, campus::lookup)) {
            assertEquals(MANUAL, run(worker).result());
            assertEquals(0, campus.reads());
            assertEquals(0, campus.confirmed());
        }
        allow();
        assertFalse(store.claimPreparation(quiz, original));
        assertTrue(store.claimPreparation(quiz, store.find(quiz).orElseThrow()));
    }

    @Test void replacingPermissionWhileSolvingCannotSpendTheNewPermission() throws Exception {
        allow();
        try (var worker = queue((instruction, prompt) -> {
            allow();
            return AutomationPractice.answer(instruction, prompt);
        }, campus::lookup)) {
            assertEquals(MANUAL, run(worker).result());
            assertTrue(store.previous(quiz.key()).isEmpty());
        }
        reopen();
        try (var worker = queue(AutomationPractice::answer, campus::lookup)) {
            assertEquals(COMPLETED, run(worker).result());
            assertEquals(1, campus.confirmed());
        }
    }

    @Test void simultaneousWorkersDoNotBothEnterPreparation() throws Exception {
        allow();
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        SubmissionPreparation.Solver solver = (instruction, prompt) -> {
            if (calls.incrementAndGet() == 1) {
                entered.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) fail("Missing release");
            }
            return "{}";
        };
        try (var first = queue(solver, campus::lookup); var second = queue(solver, campus::lookup)) {
            var running = first.submit(task, quiz).toCompletableFuture();
            try {
                assertTrue(entered.await(6, TimeUnit.SECONDS));
                assertEquals(MANUAL, run(second).result());
            } finally {
                release.countDown();
            }
            assertEquals(MANUAL, running.get(6, TimeUnit.SECONDS).result());
            assertEquals(1, calls.get());
        }
    }

    @Test void revokeDuringSolveAndIncompleteOrMisboundAnswersDoNotReachOutput() throws Exception {
        allow();
        try (var worker = queue((instruction, prompt) -> {
            store.revoke(quiz.key());
            return AutomationPractice.answer(instruction, prompt);
        }, campus::lookup)) {
            assertEquals(MANUAL, run(worker).result());
        }
        for (String replacement : List.of("Q1", "Q3")) {
            allow();
            try (var worker = queue((instruction, prompt) ->
                    AutomationPractice.answer(instruction, prompt).replace("Q2", replacement), campus::lookup)) {
                assertEquals(MANUAL, run(worker).result());
            }
        }
        assertTrue(store.previous(quiz.key()).isEmpty());
        assertEquals(0, campus.confirmed());
    }

    @Test void malformedFragmentOrMissingIllustrationStopsBeforeModel() throws Exception {
        for (String html : List.of("<p>broken", "<img src='missing'>", "<script>bad()</script>")) {
            allow();
            var preparation = new SubmissionPreparation(plugins, campus,
                    (instruction, prompt) -> fail("Unusable material reached model"),
                    value -> HtmlMaterial.render(value.contains("6 m") ? html : value));
            try (var worker = new BackgroundTasks(db, plugins, clock, preparation,
                    Map.of(SOURCE, campus.supportedActions()), campus::lookup)) {
                assertEquals(MANUAL, run(worker).result());
                assertTrue(store.previous(quiz.key()).isEmpty());
            }
        }
        assertEquals(0, campus.confirmed());
    }

    @Test void truncatedAssignmentFailsReadbackAndRestoresManualPathAcrossRestart() throws Exception {
        var assignment = db.inbox().items(SOURCE).stream()
                .filter(i -> i.kind() == RawItem.Kind.ASSIGNMENT).findFirst().orElseThrow();
        var current = AutomationPractice.task(db, assignment);
        store.allow(assignment, clock.instant().plusSeconds(60));
        try (var worker = queue((instruction, markdown) ->
                AutomationPractice.answer(instruction, markdown).replace("路程为", "长".repeat(4097)), campus::lookup)) {
            assertEquals(MANUAL, worker.submit(current, assignment).toCompletableFuture().get(6, TimeUnit.SECONDS).result());
        }
        var operation = store.previous(assignment.key()).orElseThrow().operation();
        assertEquals(ActionJournal.Status.REJECTED,
                new PrivateActionJournal(db).find(operation).orElseThrow().status());
        reopen();
        try (var worker = queue(AutomationPractice::answer, campus::lookup)) {
            assertEquals(MANUAL, worker.submit(current, assignment).toCompletableFuture().get(6, TimeUnit.SECONDS).result());
            assertEquals(current, AutomationPractice.task(db, assignment));
            assertTrue(store.completed(operation).isEmpty());
            assertEquals(0, campus.confirmed());
            var reminders = new PersonalReminders(new SqliteReminderStore(root.resolve("reminders.db"), clock),
                    clock, db.tasks());
            reminders.reconcile(new WorkspaceSnapshot(1, List.of(assignment), List.of(current.task()),
                    Map.of(SOURCE, db.inbox().state(SOURCE))), item -> true, Set.of());
            var notified = new java.util.ArrayList<UUID>();
            reminders.deliver(new PersonalReminders.Sink() {
                @Override public void task(String eventId, UUID id) { notified.add(id); }
                @Override public void message(String eventId, ItemKey item) { fail("Unexpected message"); }
            }, true);
            assertEquals(List.of(current.task().id()), notified);
        }
    }

    @Test void stalledQuizDoesNotDelayAnotherTaskAndCloseInterruptsIt() throws Exception {
        allow();
        var assignment = db.inbox().items(SOURCE).stream()
                .filter(i -> i.kind() == RawItem.Kind.ASSIGNMENT).findFirst().orElseThrow();
        var current = AutomationPractice.task(db, assignment);
        store.allow(assignment, clock.instant().plusSeconds(60));
        var started = new CountDownLatch(1);
        var blocker = new CountDownLatch(1);
        java.util.concurrent.CompletableFuture<BackgroundTasks.Decision> pending;
        try (var worker = queue((instruction, markdown) -> {
            if (markdown.contains("[Q1]")) {
                started.countDown();
                if (blocker.await(10, TimeUnit.SECONDS)) fail("Unexpected release");
            }
            return AutomationPractice.answer(instruction, markdown);
        }, campus::lookup)) {
            pending = worker.submit(task, quiz).toCompletableFuture();
            assertTrue(started.await(4, TimeUnit.SECONDS));
            var other = worker.submit(current, assignment).toCompletableFuture().get(4, TimeUnit.SECONDS);
            assertTrue(other.newReport());
            assertFalse(pending.isDone());
        }
        assertEquals(MANUAL, pending.get(3, TimeUnit.SECONDS).result());
        assertTrue(store.previous(quiz.key()).isEmpty());
        assertEquals(1, campus.confirmed());
    }

    @Test void concurrentReplaysDeliverOneReportAndNeverTransferSuccessToAnotherTask() throws Exception {
        allow();
        try (var worker = queue(AutomationPractice::answer, campus::lookup)) {
            var requests = IntStream.range(0, 16).mapToObj(i -> worker.submit(task, quiz).toCompletableFuture()).toList();
            int count = 0;
            for (var future : requests) {
                var result = future.get(8, TimeUnit.SECONDS);
                assertEquals(COMPLETED, result.result());
                if (result.newReport()) count++;
            }
            assertEquals(1, count);
            Task t = task.task();
            task = db.tasks().save(new Task(UUID.randomUUID(), t.title(), t.dueAt(), t.status(),
                    t.urgency(), t.handler(), t.evidence()), 0);
            assertEquals(CHECK_PLATFORM, run(worker).result());
            assertEquals(1, campus.confirmed());
        }
    }

    @Test void lostAndUnrelatedReceiptsOnlyReconcileAfterRestart() throws Exception {
        allow();
        try (var worker = queue(AutomationPractice::answer, ignored -> Optional.empty())) {
            assertEquals(CHECK_PLATFORM, run(worker).result());
        }
        UUID operation = store.previous(quiz.key()).orElseThrow().operation();
        int reads = campus.reads();
        reopen();
        assertEquals(Task.Status.OPEN, task.task().status());
        assertTrue(store.completed(operation).isEmpty());
        try (var worker = queue(AutomationPractice::answer, id -> Optional.of(new ActionCommands.Receipt(
                id, new ItemKey(SOURCE, "manual"), "offline.quiz", ActionOutput.Outcome.CONFIRMED)))) {
            assertEquals(CHECK_PLATFORM, run(worker).result());
        }
        store.revoke(quiz.key());
        reopen();
        try (var worker = queue(AutomationPractice::answer, campus::lookup)) {
            assertEquals(new BackgroundTasks.Decision(COMPLETED, true), run(worker));
            assertEquals(new BackgroundTasks.Decision(COMPLETED, false), run(worker));
            assertEquals(task.task().id(), store.completed(operation).orElseThrow());
            assertEquals(1, campus.confirmed());
            assertEquals(reads, campus.reads());
        }
    }

    @Test void restartBeforeReservationAndWithAnUnresolvedReservationNeverResends() throws Exception {
        allow();
        UUID id = UUID.randomUUID();
        store.begin(quiz.key(), new DelegationStore.Attempt(id, task.task().id(), task.version(),
                quiz.revision(), quiz.kind()));
        reopen();
        try (var worker = queue(AutomationPractice::answer, campus::lookup)) {
            assertEquals(MANUAL, run(worker).result());
        }
        assertTrue(new PrivateActionJournal(db).reserve(new ActionJournal.Entry(id, UUID.randomUUID(),
                UUID.randomUUID(), ActionJournal.Status.PENDING)));
        reopen();
        try (var worker = queue(AutomationPractice::answer, campus::lookup)) {
            assertEquals(CHECK_PLATFORM, run(worker).result());
            assertEquals(0, campus.reads());
            assertEquals(0, campus.confirmed());
        }
    }

    @Test void crashAfterCompletionBeforeReportRebuildsOnlyTheMissingReport() throws Exception {
        allow();
        try (var worker = queue(AutomationPractice::answer, campus::lookup)) {
            assertTrue(run(worker).newReport());
        }
        var operation = store.previous(quiz.key()).orElseThrow().operation();
        var keySet = Set.of("delegate.completed." + operation);
        db.updateMetadata(db.metadataBatch(keySet).version(), Map.of(), keySet);
        reopen();
        assertEquals(Task.Status.COMPLETED, task.task().status());
        try (var worker = queue(AutomationPractice::answer, campus::lookup)) {
            assertTrue(run(worker).newReport());
            assertFalse(run(worker).newReport());
            assertEquals(task, AutomationPractice.task(db, quiz));
            assertEquals(1, campus.confirmed());
        }
    }
}
