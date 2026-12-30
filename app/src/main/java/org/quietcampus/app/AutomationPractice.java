package org.quietcampus.app;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.core.AssignmentExchange;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.QuizExchange;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncService;
import org.quietcampus.core.TaskStore;
import org.quietcampus.core.material.html.HtmlMaterial;
import org.quietcampus.desktop.WorkspaceSnapshot;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.PrivateWorkspace;
import org.quietcampus.storage.SqliteReminderStore;

import javax.crypto.KeyGenerator;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.quietcampus.app.PracticeCampus.SOURCE;

/** Explicit offline application entry. No credentials, real account, native notification or model client. */
final class AutomationPractice {
    private AutomationPractice() {}

    static String answer(String instruction, String markdown) {
        var id = UUID.fromString(markdown.lines().findFirst().orElseThrow().substring("requestId: ".length()));
        String prefix = "{\"version\":1,\"requestId\":\"" + id + "\",";
        if (markdown.contains("<p>") || markdown.contains("distance-6") || markdown.contains("<strong>")
                || markdown.contains("fixture.invalid") || markdown.contains("&nbsp;")) throw new IllegalArgumentException();
        if (QuizExchange.instruction().equals(instruction) && markdown.contains("[Q1]")
                && markdown.contains("6 m") && markdown.contains("一分钟")) {
            return prefix + "\"answers\":[{\"question\":\"Q1\",\"choices\":[\"B\"]},"
                    + "{\"question\":\"Q2\",\"text\":\"60\"}]}";
        }
        if (AssignmentExchange.instruction().equals(instruction)
                && markdown.contains("小车") && markdown.contains("4 秒")) {
            return prefix + "\"title\":\"匀速运动\",\"body\":\"路程为 3 × 4 = 12 米。\","
                    + "\"warnings\":[],\"needsReview\":false}";
        }
        throw new IllegalArgumentException("Unknown fixture");
    }

    static TaskStore.Snapshot task(PrivateWorkspace db, RawItem item) {
        var id = UUID.nameUUIDFromBytes(("practice/" + item.key().localId())
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return db.tasks().find(id).orElseGet(() -> db.tasks().save(new Task(id, item.title(), item.dueAt(),
                Task.Status.OPEN, Task.Urgency.URGENT, Task.Handler.AGENT_CANDIDATE, List.of(item.key())), 0));
    }

    static List<RawItem> sync(PrivateWorkspace db, PluginCatalog plugins, Clock clock) throws InterruptedException {
        var sync = new SyncService(plugins, db.inbox(), clock, CampusPlugin.Origin.DEMO);
        if (sync.pullOnce(SOURCE).status() != SourceState.Status.CURRENT) throw new IllegalStateException("Offline sync");
        return db.inbox().items(SOURCE);
    }

    static void run() throws Exception {
        run(Set.of("quiz", "assignment"));
    }

    static void run(Set<String> automatic) throws Exception {
        if (!Set.of("quiz", "assignment", "--late-receipt").containsAll(automatic)) {
            throw new IllegalArgumentException("Unknown example");
        }
        var delayed = automatic.contains("--late-receipt");
        int delegated = automatic.size() - (delayed ? 1 : 0);
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T08:00:00Z"), ZoneOffset.UTC);
        var generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        var key = generator.generateKey();
        var root = Files.createTempDirectory("quietcampus-practice-");
        var file = root.resolve("sample.qc");
        var campus = new PracticeCampus(clock);
        var calls = new AtomicInteger();
        var reports = new AtomicInteger();
        var notified = new HashSet<UUID>();
        var checks = new HashSet<UUID>();
        try (var catalog = new PluginCatalog(List.of(campus))) {
            var solver = new SubmissionPreparation(catalog, campus, (instruction, message) -> {
                calls.incrementAndGet();
                return answer(instruction, message);
            }, HtmlMaterial::render);
            for (int pass = 0; pass < 2; pass++) {
                boolean missing = delayed && pass == 0;
                try (var db = pass == 0 ? new PrivateWorkspace(file, key) : PrivateWorkspace.openExisting(file, key);
                     var queue = new BackgroundTasks(db, catalog, clock, solver,
                             Map.of(SOURCE, campus.supportedActions()),
                             missing ? ignored -> java.util.Optional.empty() : campus::lookup)) {
                    var items = sync(db, catalog, clock);
                    var store = new DelegationStore(db);
                    var unresolved = new HashSet<UUID>();
                    for (RawItem item : items) {
                        boolean manual = !automatic.contains(item.key().localId());
                        if (!manual && pass == 0) store.allow(item, clock.instant().plusSeconds(90));
                        var snapshot = task(db, item);
                        var decision = queue.submit(snapshot, item).toCompletableFuture().get(10, TimeUnit.SECONDS);
                        if (decision.newReport()) reports.incrementAndGet();
                        if (decision.result() == BackgroundTasks.Result.CHECK_PLATFORM) unresolved.add(snapshot.task().id());
                        var target = manual ? BackgroundTasks.Result.MANUAL
                                : missing ? BackgroundTasks.Result.CHECK_PLATFORM : BackgroundTasks.Result.COMPLETED;
                        if (decision.result() != target) {
                            throw new IllegalStateException("Unexpected routing: " + decision.result());
                        }
                    }
                    var reminders = new PersonalReminders(new SqliteReminderStore(root.resolve("reminders.db"), clock),
                            clock, db.tasks());
                    var tasks = items.stream().map(i -> task(db, i).task()).toList();
                    var view = new WorkspaceSnapshot(pass + 1, items, tasks, Map.of(SOURCE, db.inbox().state(SOURCE)));
                    reminders.reconcile(view, ignored -> true, unresolved);
                    reminders.deliver(new PersonalReminders.Sink() {
                        @Override public void verifyResult(String event, UUID id) {
                            if (!checks.add(id)) throw new IllegalStateException("Duplicate check");
                            reminders.reply(new org.quietcampus.desktop.WorkspaceCommand.Reminder(event,
                                    java.util.Optional.empty()));
                        }
                        @Override public void task(String event, UUID id) {
                            if (!notified.add(id)) throw new IllegalStateException("Duplicate reminder");
                            reminders.reply(new org.quietcampus.desktop.WorkspaceCommand.Reminder(event,
                                    java.util.Optional.empty()));
                        }
                        @Override public void message(String event, ItemKey item) {
                            throw new IllegalStateException("Unexpected message");
                        }
                    }, true);
                    var expected = items.stream().filter(i -> !automatic.contains(i.key().localId()))
                            .map(i -> task(db, i).task().id()).collect(java.util.stream.Collectors.toSet());
                    int verified = missing ? 0 : delegated;
                    if (tasks.size() != 3 || !notified.equals(expected) || missing && !checks.equals(unresolved)
                            || checks.size() != (delayed ? delegated : 0)
                            || calls.get() != delegated || reports.get() != verified
                            || campus.confirmed() != delegated
                            || tasks.stream().filter(t -> t.status() == Task.Status.COMPLETED).count() != verified) {
                        throw new IllegalStateException("Practice invariant failed");
                    }
                }
            }
        } finally {
            cleanup(root);
        }
        System.out.printf("AUTOMATION_OK synthetic=true manualReminders=%d delegated=%d reports=%d reopened=true external=0 checks=%d%n",
                notified.size(), campus.confirmed(), reports.get(), checks.size());
    }

    private static void cleanup(Path root) throws IOException {
        try (var files = Files.list(root)) {
            for (var file : files.toList()) Files.deleteIfExists(file);
        }
        Files.deleteIfExists(root);
    }
}
