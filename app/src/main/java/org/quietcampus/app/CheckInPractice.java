package org.quietcampus.app;

import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.core.ActionCommands;
import org.quietcampus.core.ActionJournal;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncService;
import org.quietcampus.dingtalk.CheckInRehearsal;
import org.quietcampus.dingtalk.DingTalkInput;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.dingtalk.GroupCheckIn;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.PrivateActionJournal;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.KeyGenerator;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.quietcampus.dingtalk.GroupCheckIn.*;

/** Simulates a single authorized group window without using DWS, handset, sensor or network. */
final class CheckInPractice {
    enum Scenario { RECEIPT, DECLINED, LOST_RESPONSE, NO_RECEIPT }
    record Result(int submissions, ActionJournal.Status status, boolean blockedSecondCard) {}

    private CheckInPractice() {}

    static void run() throws Exception {
        var result = exercise(Scenario.RECEIPT);
        if (result.submissions() != 1 || result.status() != ActionJournal.Status.CONFIRMED
                || !result.blockedSecondCard()) throw new IllegalStateException("Check-in practice failed");
        System.out.println("CHECKIN_OK demo=true simulated=1 verified=1 restart=true secondBlocked=true external=0");
    }

    static Result exercise(Scenario scenario) throws Exception {
        var now = Instant.parse("2026-01-01T00:00:00Z");
        var clock = Clock.fixed(now, ZoneOffset.UTC);
        var source = new SourceKey(DingTalkInput.ID, "synthetic", "group");
        var owner = new DwsBinding("org", "user", DwsBinding.Kind.GROUP, "chat", "chat");
        var permit = new Permit(UUID.randomUUID(), source, owner, now.minusSeconds(120), now.plusSeconds(120));
        var keygen = KeyGenerator.getInstance("AES");
        keygen.init(256);
        var key = keygen.generateKey();
        var dir = Files.createTempDirectory("quietcampus-checkin-");
        var file = dir.resolve("sample.qc");
        var presses = new AtomicInteger();
        var confirmation = new AtomicReference<Receipt>();
        try {
            try (var db = new PrivateWorkspace(file, key)) {
                var created = now.minusSeconds(20);
                HistoryReader reader = q -> new HistoryReader.Batch(q.source(),
                        List.of("first", "second").stream().map(id -> new HistoryReader.Message(source,
                                id, created, Optional.empty(), HistoryReader.Type.INTERACTIVE_CARD,
                                "https://example.invalid/attendance/chatCheckin "
                                + "https://example.invalid/attendance/chatDistribution 已签到 2 未签到 3")).toList(),
                        HistoryReader.Coverage.COMPLETE, Optional.empty());
                var input = new DingTalkInput(reader, java.util.Set.of(source), clock, CampusPlugin.Origin.DEMO);
                try (var plugins = new PluginCatalog(List.of(input))) {
                    var sync = new SyncService(plugins, db.inbox(), clock, CampusPlugin.Origin.DEMO);
                    if (sync.pullOnce(source).status() != SourceState.Status.CURRENT) throw new IllegalStateException();
                }
                var card = db.inbox().items(source).stream().filter(i -> i.key().localId().equals("first"))
                        .findFirst().orElseThrow();
                var activity = new Activity(owner, card.key(), card.revision(), UUID.randomUUID(),
                        created, permit.until());
                var page = new Page(activity, PageState.READY, now, Location.CURRENT_DEVICE, Optional.of(now));
                var snapshot = new Observation(card, created, List.of(page));
                if (GroupCheckIn.evaluate(permit, snapshot, now) != Reason.READY) throw new IllegalStateException();
                var task = db.tasks().save(new Task(UUID.randomUUID(), "合成群签到", Optional.of(permit.until()),
                        Task.Status.OPEN, Task.Urgency.URGENT, Task.Handler.AGENT_CANDIDATE, List.of(card.key())), 0);
                var store = new CheckInLedger(db, permit);
                var output = new CheckInRehearsal(clock, permit, () -> snapshot, store, attempt -> {
                    if (!store.previous().orElseThrow().equals(attempt)) throw new IllegalStateException();
                    presses.incrementAndGet();
                    var outcome = scenario == Scenario.DECLINED
                            ? ActionOutput.Outcome.REJECTED : ActionOutput.Outcome.CONFIRMED;
                    if (scenario != Scenario.NO_RECEIPT) {
                        confirmation.set(new Receipt(attempt.operation(), activity, now, outcome));
                    }
                    if (scenario == Scenario.LOST_RESPONSE) throw new IllegalStateException("Synthetic timeout");
                    return outcome;
                });
                try (var catalog = new PluginCatalog(List.of(output))) {
                    var service = new ActionCommands(catalog, db.tasks(), new PrivateActionJournal(db), clock,
                            Map.of(source, output.supportedActions()), id -> Optional.empty());
                    var request = new ActionOutput.Request(UUID.randomUUID(), card.key(), CheckInRehearsal.ACTION, Map.of());
                    var grant = service.authorize(task, request, permit.until());
                    if (service.execute(grant).status() != ActionJournal.Status.UNKNOWN) throw new IllegalStateException();
                }
            }
            try (var db = PrivateWorkspace.openExisting(file, key)) {
                var store = new CheckInLedger(db, permit);
                var previous = store.previous().orElseThrow();
                var next = db.inbox().items(source).stream().filter(i -> i.key().localId().equals("second"))
                        .findFirst().orElseThrow();
                var other = new Activity(owner, next.key(), next.revision(), UUID.randomUUID(),
                        previous.activity().start(), permit.until());
                boolean blocked = !store.reserve(new Attempt(permit.id(), UUID.randomUUID(), other, now));
                // A restarted host can inspect a receipt without access to a submission control.
                var verifyOnly = new CheckInRehearsal(clock, permit, () -> { throw new AssertionError(); },
                        store, attempt -> { throw new AssertionError(); });
                try (var catalog = new PluginCatalog(List.of(verifyOnly))) {
                    var service = new ActionCommands(catalog, db.tasks(), new PrivateActionJournal(db), clock,
                            Map.of(source, verifyOnly.supportedActions()), id -> {
                        if (!previous.operation().equals(id)) return Optional.empty();
                        var result = previous.verify(permit, Optional.ofNullable(confirmation.get()), now);
                        return Optional.of(new ActionCommands.Receipt(id, previous.activity().card(),
                                CheckInRehearsal.ACTION, result));
                    });
                    var entry = service.reconcile(previous.operation());
                    if (!entry.equals(service.reconcile(previous.operation()))) throw new IllegalStateException();
                    return new Result(presses.get(), entry.status(), blocked);
                }
            }
        } finally {
            try (var files = Files.list(dir)) {
                for (var part : files.toList()) Files.deleteIfExists(part);
            }
            Files.deleteIfExists(dir);
        }
    }
}
