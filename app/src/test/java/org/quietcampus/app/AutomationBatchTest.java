package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.core.ActionCommands;
import org.quietcampus.core.ActionJournal;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.TaskStore;
import org.quietcampus.core.material.html.HtmlMaterial;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.PrivateActionJournal;
import org.quietcampus.storage.PrivateWorkspace;
import org.quietcampus.app.AutomationBatch.Outcome;
import org.quietcampus.app.AutomationBatch.Work;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.quietcampus.app.BackgroundTasks.Result.CHECK_PLATFORM;
import static org.quietcampus.app.BackgroundTasks.Result.COMPLETED;
import static org.quietcampus.app.BackgroundTasks.Result.MANUAL;
import static org.quietcampus.app.PracticeCampus.SOURCE;

@Timeout(value = 30, unit = TimeUnit.SECONDS)
class AutomationBatchTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-05-03T14:00:00Z"), ZoneOffset.UTC);
    private static final SecretKey KEY = new SecretKeySpec(new byte[32], "AES");
    private static final String PLUGIN_ID = "batch.test";
    private static final String ACTION = "offline.assignment";
    private static final SourceKey ALPHA = new SourceKey(PLUGIN_ID, "alpha", "physics");
    private static final SourceKey BETA = new SourceKey(PLUGIN_ID, "beta", "physics");
    private static final Map<SourceKey, Set<String>> AUTHORIZED =
            Map.of(ALPHA, Set.of(ACTION), BETA, Set.of(ACTION));

    @TempDir Path root;

    @Test
    void existingPracticeAnswerRunsThroughBatchAndReplayReportsNothingNew() throws Exception {
        var file = root.resolve("practice.qc");
        var campus = new PracticeCampus(CLOCK);
        var works = new ArrayList<Work>();
        int reads;
        try (var plugins = new PluginCatalog(List.of(campus))) {
            try (var db = new PrivateWorkspace(file, KEY)) {
                var items = AutomationPractice.sync(db, plugins, CLOCK);
                var byId = items.stream().collect(Collectors.toMap(item -> item.key().localId(), item -> item));
                var manual = byId.get("manual");
                var quiz = byId.get("quiz");
                var assignment = byId.get("assignment");
                var store = new DelegationStore(db);
                store.allow(quiz, CLOCK.instant().plusSeconds(120));
                store.allow(assignment, CLOCK.instant().plusSeconds(120));
                works.add(new Work(AutomationPractice.task(db, manual), manual));
                works.add(new Work(AutomationPractice.task(db, quiz), quiz));
                works.add(new Work(AutomationPractice.task(db, assignment), assignment));
                works.add(new Work(AutomationPractice.task(db, quiz), quiz));
                try (var queue = new BackgroundTasks(db, plugins, CLOCK,
                        new SubmissionPreparation(plugins, campus, AutomationPractice::answer, HtmlMaterial::render),
                        Map.of(SOURCE, campus.supportedActions()), campus::lookup)) {
                    var outcomes = await(new AutomationBatch(queue).run(works));
                    assertEquals(List.of("manual", "quiz", "assignment"), keys(outcomes));
                    assertEquals(List.of(MANUAL, COMPLETED, COMPLETED), results(outcomes));
                    assertEquals(List.of(false, true, true), reports(outcomes));
                    assertEquals(2, campus.confirmed());
                    reads = campus.reads();
                }
            }
            try (var db = PrivateWorkspace.openExisting(file, KEY);
                 var queue = new BackgroundTasks(db, plugins, CLOCK,
                         new SubmissionPreparation(plugins, campus, AutomationPractice::answer, HtmlMaterial::render),
                         Map.of(SOURCE, campus.supportedActions()), campus::lookup)) {
                var outcomes = await(new AutomationBatch(queue).run(works));
                assertEquals(List.of("manual", "quiz", "assignment"), keys(outcomes));
                assertEquals(List.of(MANUAL, COMPLETED, COMPLETED), results(outcomes));
                assertEquals(List.of(false, false, false), reports(outcomes));
                assertEquals(2, campus.confirmed());
                assertEquals(reads, campus.reads());
            }
        }
    }

    @Test
    void mixedBatchReportsOnceAndUnknownReceiptIsOnlyReconciledAfterReopen() throws Exception {
        var file = root.resolve("mixed.qc");
        var campus = new StubCampus();
        var prepareCalls = new AtomicInteger();
        BackgroundTasks.Prepare prepare = (item, operation, guard) -> {
            prepareCalls.incrementAndGet();
            return () -> {};
        };
        var works = new ArrayList<Work>();
        try (var plugins = new PluginCatalog(List.of(campus))) {
            try (var db = new PrivateWorkspace(file, KEY)) {
                var manual = assignment(ALPHA, "manual", 1);
                var success = assignment(ALPHA, "success", 1);
                var failure = assignment(BETA, "failure", 1);
                var unknown = assignment(BETA, "unknown", 1);
                commit(db, ALPHA, List.of(manual, success));
                commit(db, BETA, List.of(failure, unknown));
                works.add(new Work(openTask(db, manual, Task.Handler.HUMAN), manual));
                works.add(new Work(openTask(db, success), success));
                works.add(new Work(openTask(db, failure), failure));
                works.add(new Work(openTask(db, unknown), unknown));
                var store = new DelegationStore(db);
                store.allow(success, CLOCK.instant().plusSeconds(120));
                store.allow(failure, CLOCK.instant().plusSeconds(120));
                store.allow(unknown, CLOCK.instant().plusSeconds(120));
                campus.outcome(failure.key(), ActionOutput.Outcome.REJECTED);
                campus.outcome(unknown.key(), ActionOutput.Outcome.UNKNOWN);
                try (var queue = queue(db, plugins, campus, prepare)) {
                    var first = await(new AutomationBatch(queue).run(works));
                    assertEquals(List.of("manual", "success", "failure", "unknown"), keys(first));
                    assertEquals(List.of(MANUAL, COMPLETED, MANUAL, CHECK_PLATFORM), results(first));
                    assertEquals(List.of(false, true, false, false), reports(first));
                    assertEquals(3, prepareCalls.get());
                    assertEquals(3, campus.dispatches());
                    assertEquals(2, campus.lookups());
                    assertEquals(1, reportCount(first));
                    assertEquals(ActionJournal.Status.REJECTED, journalStatus(db, failure));
                    assertEquals(ActionJournal.Status.UNKNOWN, journalStatus(db, unknown));
                    assertEquals(Task.Status.COMPLETED,
                            db.tasks().find(works.get(1).expected().task().id()).orElseThrow().task().status());
                    assertEquals(Task.Status.OPEN,
                            db.tasks().find(works.get(3).expected().task().id()).orElseThrow().task().status());
                }
            }

            prepareCalls.set(0);
            campus.resetCounters();
            try (var db = PrivateWorkspace.openExisting(file, KEY);
                 var queue = queue(db, plugins, campus, prepare)) {
                var pending = await(new AutomationBatch(queue).run(works));
                assertEquals(List.of(MANUAL, COMPLETED, MANUAL, CHECK_PLATFORM), results(pending));
                assertEquals(List.of(false, false, false, false), reports(pending));
                assertEquals(0, prepareCalls.get());
                assertEquals(0, campus.dispatches());
                assertEquals(1, campus.lookups());
                assertEquals(0, reportCount(pending));

                campus.confirm(works.get(3).item().key());
                prepareCalls.set(0);
                campus.resetCounters();
                var recovered = await(new AutomationBatch(queue).run(works));
                assertEquals(List.of("manual", "success", "failure", "unknown"), keys(recovered));
                assertEquals(List.of(MANUAL, COMPLETED, MANUAL, COMPLETED), results(recovered));
                assertEquals(List.of(false, false, false, true), reports(recovered));
                assertEquals(0, prepareCalls.get());
                assertEquals(0, campus.dispatches());
                assertEquals(1, campus.lookups());
                assertEquals(1, reportCount(recovered));

                prepareCalls.set(0);
                campus.resetCounters();
                var repeated = await(new AutomationBatch(queue).run(works));
                assertEquals(List.of(MANUAL, COMPLETED, MANUAL, COMPLETED), results(repeated));
                assertEquals(List.of(false, false, false, false), reports(repeated));
                assertEquals(0, prepareCalls.get());
                assertEquals(0, campus.dispatches());
                assertEquals(0, campus.lookups());
                assertEquals(0, reportCount(repeated));
                assertEquals(Task.Status.COMPLETED,
                        db.tasks().find(works.get(3).expected().task().id()).orElseThrow().task().status());
            }
        }
    }

    @Test
    void duplicateCollapseAndConflictsAreRejectedBeforeAnyDispatch() throws Exception {
        var file = root.resolve("conflicts.qc");
        var campus = new StubCampus();
        var prepareCalls = new AtomicInteger();
        BackgroundTasks.Prepare prepare = (item, operation, guard) -> {
            prepareCalls.incrementAndGet();
            return () -> {};
        };
        try (var plugins = new PluginCatalog(List.of(campus));
             var db = new PrivateWorkspace(file, KEY)) {
            var item = assignment(ALPHA, "item", 1);
            var other = assignment(ALPHA, "other", 1);
            commit(db, ALPHA, List.of(item, other));
            var itemTask = openTask(db, item);
            var otherTask = openTask(db, other);
            var store = new DelegationStore(db);
            store.allow(item, CLOCK.instant().plusSeconds(120));
            store.allow(other, CLOCK.instant().plusSeconds(120));
            var otherWork = new Work(otherTask, other);
            var itemWork = new Work(itemTask, item);
            try (var queue = queue(db, plugins, campus, prepare)) {
                var batch = new AutomationBatch(queue);
                assertTrue(await(batch.run(List.of())).isEmpty());
                assertThrows(NullPointerException.class, () -> batch.run(null));
                assertThrows(NullPointerException.class,
                        () -> batch.run(Arrays.asList(otherWork, null)));
                assertEquals(0, prepareCalls.get());
                assertEquals(0, campus.dispatches());

                var versionConflict = new Work(
                        new TaskStore.Snapshot(itemWork.expected().task(), itemWork.expected().version() + 1), item);
                assertThrows(IllegalArgumentException.class,
                        () -> batch.run(List.of(otherWork, itemWork, versionConflict)));
                var changed = new RawItem(item.key(), item.revision() + 1, item.kind(), item.title(), item.body(),
                        item.observedAt(), item.dueAt(), item.progress());
                var contentConflict = new Work(itemWork.expected(), changed);
                assertThrows(IllegalArgumentException.class,
                        () -> batch.run(List.of(otherWork, contentConflict, itemWork)));
                assertEquals(0, prepareCalls.get());
                assertEquals(0, campus.dispatches());

                var outcomes = await(batch.run(List.of(
                        new Work(otherWork.expected(), otherWork.item()), new Work(itemWork.expected(), itemWork.item()),
                        otherWork, itemWork)));
                assertEquals(List.of("other", "item"), keys(outcomes));
                assertEquals(List.of(COMPLETED, COMPLETED), results(outcomes));
                assertEquals(List.of(true, true), reports(outcomes));
                assertEquals(2, prepareCalls.get());
                assertEquals(2, campus.dispatches());
                assertEquals(2, campus.lookups());
            }
        }
    }

    @Test
    void runDoesNotWaitAndSnapshotsInputWithoutMergingEqualLocalIdsAcrossSources() throws Exception {
        var file = root.resolve("snapshot.qc");
        var campus = new StubCampus();
        var prepareCalls = new AtomicInteger();
        var entered = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        BackgroundTasks.Prepare prepare = (item, operation, guard) -> {
            prepareCalls.incrementAndGet();
            entered.countDown();
            if (!release.await(8, TimeUnit.SECONDS)) throw new AssertionError("Not released");
            return () -> {};
        };
        try (var plugins = new PluginCatalog(List.of(campus));
             var db = new PrivateWorkspace(file, KEY)) {
            var alpha = assignment(ALPHA, "same", 1);
            var beta = assignment(BETA, "same", 1);
            commit(db, ALPHA, List.of(alpha));
            commit(db, BETA, List.of(beta));
            var store = new DelegationStore(db);
            store.allow(alpha, CLOCK.instant().plusSeconds(120));
            store.allow(beta, CLOCK.instant().plusSeconds(120));
            var input = new ArrayList<>(List.of(
                    new Work(openTask(db, beta), beta), new Work(openTask(db, alpha), alpha)));
            try (var queue = queue(db, plugins, campus, prepare)) {
                var pending = new AutomationBatch(queue).run(input);
                input.clear();
                try {
                    assertFalse(pending.toCompletableFuture().isDone());
                    assertTrue(entered.await(4, TimeUnit.SECONDS));
                } finally {
                    release.countDown();
                }
                var outcomes = await(pending);
                assertEquals(2, outcomes.size());
                assertEquals(BETA, outcomes.get(0).key().source());
                assertEquals(ALPHA, outcomes.get(1).key().source());
                assertEquals("same", outcomes.get(0).key().localId());
                assertEquals("same", outcomes.get(1).key().localId());
                assertEquals(List.of(COMPLETED, COMPLETED), results(outcomes));
                assertEquals(List.of(true, true), reports(outcomes));
                assertEquals(2, prepareCalls.get());
                assertEquals(2, campus.dispatches());
            }
        }
    }

    @Test
    void slowSourceDoesNotDelayOtherSourceAndInFlightWorkIsBounded() throws Exception {
        var file = root.resolve("fair.qc");
        var campus = new StubCampus();
        var release = new CountDownLatch(1);
        var bDispatched = new CountDownLatch(1);
        var active = new AtomicInteger();
        var maxActive = new AtomicInteger();
        var prepareCalls = new AtomicInteger();
        BackgroundTasks.Prepare prepare = (item, operation, guard) -> {
            prepareCalls.incrementAndGet();
            int current = active.incrementAndGet();
            maxActive.accumulateAndGet(current, Math::max);
            try {
                if (item.key().source().equals(ALPHA) && !release.await(8, TimeUnit.SECONDS)) {
                    throw new AssertionError("Not released");
                }
            } catch (InterruptedException interrupted) {
                active.decrementAndGet();
                throw interrupted;
            } catch (RuntimeException | Error failure) {
                active.decrementAndGet();
                throw failure;
            }
            return () -> active.decrementAndGet();
        };
        try (var plugins = new PluginCatalog(List.of(campus));
             var db = new PrivateWorkspace(file, KEY)) {
            var alphaItems = new ArrayList<RawItem>();
            for (int i = 1; i <= 6; i++) alphaItems.add(assignment(ALPHA, "a" + i, 1));
            var betaItem = assignment(BETA, "b1", 1);
            commit(db, ALPHA, alphaItems);
            commit(db, BETA, List.of(betaItem));
            var store = new DelegationStore(db);
            var works = new ArrayList<Work>();
            for (var item : alphaItems) {
                store.allow(item, CLOCK.instant().plusSeconds(120));
                works.add(new Work(openTask(db, item), item));
            }
            store.allow(betaItem, CLOCK.instant().plusSeconds(120));
            works.add(new Work(openTask(db, betaItem), betaItem));
            campus.signalDispatch(betaItem.key(), bDispatched);
            try (var queue = queue(db, plugins, campus, prepare)) {
                var pending = new AutomationBatch(queue).run(works);
                try {
                    assertTrue(bDispatched.await(4, TimeUnit.SECONDS));
                    assertTrue(maxActive.get() <= AutomationBatch.MAX_IN_FLIGHT);
                } finally {
                    release.countDown();
                }
                var outcomes = await(pending);
                assertEquals(List.of("a1", "a2", "a3", "a4", "a5", "a6", "b1"), keys(outcomes));
                assertEquals(List.of(COMPLETED, COMPLETED, COMPLETED, COMPLETED, COMPLETED, COMPLETED, COMPLETED),
                        results(outcomes));
                assertEquals(List.of(true, true, true, true, true, true, true), reports(outcomes));
                assertEquals(7, prepareCalls.get());
                assertEquals(7, campus.dispatches());
                assertTrue(maxActive.get() <= AutomationBatch.MAX_IN_FLIGHT);
            }
        }
    }

    @Test
    void concurrentBatchRunsShareQueueProtectionAndReportOnlyOnce() throws Exception {
        var file = root.resolve("concurrent.qc");
        var campus = new StubCampus();
        var prepareCalls = new AtomicInteger();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        BackgroundTasks.Prepare prepare = (item, operation, guard) -> {
            prepareCalls.incrementAndGet();
            entered.countDown();
            if (!release.await(8, TimeUnit.SECONDS)) throw new AssertionError("Not released");
            return () -> {};
        };
        try (var plugins = new PluginCatalog(List.of(campus));
             var db = new PrivateWorkspace(file, KEY)) {
            var item = assignment(ALPHA, "one", 1);
            commit(db, ALPHA, List.of(item));
            var works = List.of(new Work(openTask(db, item), item));
            new DelegationStore(db).allow(item, CLOCK.instant().plusSeconds(120));
            try (var queue = queue(db, plugins, campus, prepare)) {
                var batch = new AutomationBatch(queue);
                var first = batch.run(works).toCompletableFuture();
                CompletableFuture<List<Outcome>> second = null;
                try {
                    assertTrue(entered.await(4, TimeUnit.SECONDS));
                    second = batch.run(works).toCompletableFuture();
                    Thread.sleep(150);
                    assertFalse(first.isDone());
                    assertNotNull(second);
                    assertFalse(second.isDone());
                } finally {
                    release.countDown();
                }
                var firstOutcomes = first.get(8, TimeUnit.SECONDS);
                assertNotNull(second);
                var secondOutcomes = second.get(8, TimeUnit.SECONDS);
                assertEquals(List.of(COMPLETED), results(firstOutcomes));
                assertEquals(List.of(COMPLETED), results(secondOutcomes));
                assertEquals(1, reportCount(firstOutcomes) + reportCount(secondOutcomes));
                assertEquals(1, prepareCalls.get());
                assertEquals(1, campus.dispatches());
                assertEquals(1, campus.lookups());
            }
        }
    }

    @Test
    void closedQueueFailsTheStageWithoutInventingAnOutcome() throws Exception {
        var file = root.resolve("closed.qc");
        var campus = new StubCampus();
        var prepareCalls = new AtomicInteger();
        BackgroundTasks.Prepare prepare = (item, operation, guard) -> {
            prepareCalls.incrementAndGet();
            return () -> {};
        };
        try (var plugins = new PluginCatalog(List.of(campus));
             var db = new PrivateWorkspace(file, KEY)) {
            var item = assignment(ALPHA, "closed", 1);
            commit(db, ALPHA, List.of(item));
            var works = List.of(new Work(openTask(db, item), item));
            new DelegationStore(db).allow(item, CLOCK.instant().plusSeconds(120));
            var queue = queue(db, plugins, campus, prepare);
            var batch = new AutomationBatch(queue);
            queue.close();
            var pending = batch.run(works).toCompletableFuture();
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> pending.get(4, TimeUnit.SECONDS));
            assertNotNull(failure.getCause());
            assertTrue(pending.isCompletedExceptionally());
            assertFalse(pending.isCancelled());
            assertEquals(0, prepareCalls.get());
            assertEquals(0, campus.dispatches());
        }
    }

    private static BackgroundTasks queue(PrivateWorkspace db, PluginCatalog plugins, StubCampus campus,
                                         BackgroundTasks.Prepare prepare) {
        return new BackgroundTasks(db, plugins, CLOCK, prepare, AUTHORIZED, campus::lookup);
    }

    private static List<Outcome> await(CompletionStage<List<Outcome>> stage) throws Exception {
        return stage.toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    private static List<String> keys(List<Outcome> outcomes) {
        return outcomes.stream().map(outcome -> outcome.key().localId()).toList();
    }

    private static List<BackgroundTasks.Result> results(List<Outcome> outcomes) {
        return outcomes.stream().map(outcome -> outcome.decision().result()).toList();
    }

    private static List<Boolean> reports(List<Outcome> outcomes) {
        return outcomes.stream().map(outcome -> outcome.decision().newReport()).toList();
    }

    private static int reportCount(List<Outcome> outcomes) {
        return (int) outcomes.stream().filter(outcome -> outcome.decision().newReport()).count();
    }

    private static RawItem assignment(SourceKey source, String id, long revision) {
        return new RawItem(new ItemKey(source, id), revision, RawItem.Kind.ASSIGNMENT, "合成作业 " + id,
                "合成内容", CLOCK.instant(), Optional.of(CLOCK.instant().plusSeconds(300)), RawItem.Progress.OPEN);
    }

    private static void commit(PrivateWorkspace db, SourceKey source, List<RawItem> items) {
        db.inbox().commit(source, new SourceState(1, Optional.empty(), SourceState.Status.CURRENT,
                Optional.of(CLOCK.instant())), items);
    }

    private static TaskStore.Snapshot openTask(PrivateWorkspace db, RawItem item) {
        return openTask(db, item, Task.Handler.AGENT_CANDIDATE);
    }

    private static TaskStore.Snapshot openTask(PrivateWorkspace db, RawItem item, Task.Handler handler) {
        var id = UUID.nameUUIDFromBytes(item.key().toString().getBytes(StandardCharsets.UTF_8));
        return db.tasks().save(new Task(id, item.title(), item.dueAt(), Task.Status.OPEN, Task.Urgency.URGENT,
                handler, List.of(item.key())), 0);
    }

    private static ActionJournal.Status journalStatus(PrivateWorkspace db, RawItem item) {
        var attempt = new DelegationStore(db).previous(item.key()).orElseThrow();
        return new PrivateActionJournal(db).find(attempt.operation()).orElseThrow().status();
    }

    private static final class StubCampus implements ActionOutput {
        private final Map<ItemKey, ActionOutput.Outcome> outcomes = new ConcurrentHashMap<>();
        private final Map<ItemKey, ActionOutput.Request> unresolved = new ConcurrentHashMap<>();
        private final Map<UUID, ActionCommands.Receipt> receipts = new ConcurrentHashMap<>();
        private final Map<ItemKey, CountDownLatch> dispatchSignals = new ConcurrentHashMap<>();
        private final AtomicInteger dispatches = new AtomicInteger();
        private final AtomicInteger lookups = new AtomicInteger();

        @Override public String id() {
            return PLUGIN_ID;
        }

        @Override public int apiMajor() {
            return CampusPlugin.API_MAJOR;
        }

        @Override public CampusPlugin.Origin origin() {
            return CampusPlugin.Origin.DEMO;
        }

        @Override public Set<String> supportedActions() {
            return Set.of(ACTION, "offline.quiz");
        }

        @Override public ActionOutput.Outcome execute(ActionOutput.Request request) {
            dispatches.incrementAndGet();
            var outcome = outcomes.getOrDefault(request.target(), ActionOutput.Outcome.CONFIRMED);
            if (outcome == ActionOutput.Outcome.UNKNOWN) {
                unresolved.put(request.target(), request);
            } else {
                receipts.put(request.operationId(), new ActionCommands.Receipt(request.operationId(),
                        request.target(), request.action(), outcome));
            }
            var signal = dispatchSignals.get(request.target());
            if (signal != null) signal.countDown();
            return outcome;
        }

        Optional<ActionCommands.Receipt> lookup(UUID operation) {
            lookups.incrementAndGet();
            return Optional.ofNullable(receipts.get(operation));
        }

        void outcome(ItemKey key, ActionOutput.Outcome outcome) {
            outcomes.put(key, outcome);
        }

        void signalDispatch(ItemKey key, CountDownLatch signal) {
            dispatchSignals.put(key, signal);
        }

        void confirm(ItemKey key) {
            var request = unresolved.remove(key);
            if (request == null) throw new IllegalStateException("No unresolved request");
            receipts.put(request.operationId(), new ActionCommands.Receipt(request.operationId(),
                    request.target(), request.action(), ActionOutput.Outcome.CONFIRMED));
        }

        void resetCounters() {
            dispatches.set(0);
            lookups.set(0);
        }

        int dispatches() {
            return dispatches.get();
        }

        int lookups() {
            return lookups.get();
        }
    }
}
