package org.quietcampus.app;

import com.google.gson.Gson;
import org.quietcampus.core.ActionCommands;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.material.html.HtmlMaterial;
import org.quietcampus.desktop.WorkspaceHost.Delegation.Entry;
import org.quietcampus.desktop.WorkspaceHost.Delegation.Mode;
import org.quietcampus.desktop.WorkspaceHost.Delegation.Summary;
import org.quietcampus.domain.RawItem;
import org.quietcampus.storage.PrivateActionJournal;
import org.quietcampus.storage.PrivateWorkspace;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.quietcampus.app.PracticeCampus.SOURCE;

/** Serial work on the offline host queue. The fixed sample set survives restarts, permits use real time. */
final class PracticeDelegation {
    private static final Duration VALIDITY = Duration.ofHours(1);
    private final PracticeCampus campus;
    private final List<RawItem> samples;
    private final PrivateWorkspace db;
    private final DelegationStore store;
    private final Clock clock;

    PracticeDelegation(PrivateWorkspace db, Clock clock) {
        this(db, clock, new PracticeCampus(Instant.parse("2026-01-01T08:00:00Z"), false));
    }

    PracticeDelegation(PrivateWorkspace db, Clock clock, PracticeCampus campus) {
        this.campus = campus;
        samples = campus.pull(SOURCE, Optional.empty()).items();
        this.db = db;
        this.clock = clock;
        store = new DelegationStore(db);
    }

    private Entry describe(RawItem item) {
        var previous = store.previous(item.key());
        if (previous.isPresent()) {
            var attempt = previous.get();
            Mode mode = Mode.CHECK;
            if (attempt.revision() == item.revision() && attempt.kind() == item.kind()) {
                // Match BackgroundTasks.recover. A crash before reservation cannot have sent the request.
                mode = new PrivateActionJournal(db).find(attempt.operation()).map(entry -> switch (entry.status()) {
                    case REJECTED, NOT_SENT -> Mode.MANUAL;
                    case UNKNOWN, PENDING -> Mode.CHECK;
                    case CONFIRMED -> store.completed(attempt.operation()).filter(attempt.taskId()::equals)
                            .isPresent() ? Mode.COMPLETED : Mode.CHECK;
                }).orElse(Mode.MANUAL);
            }
            return new Entry(item, mode, Optional.empty(), false);
        }
        if (item.key().localId().equals("manual")) {
            return new Entry(item, Mode.MANUAL, Optional.empty(), false);
        }
        var until = store.find(item).map(DelegationStore.Permit::until);
        var mode = until.map(t -> t.isAfter(clock.instant()) ? Mode.ALLOWED : Mode.EXPIRED).orElse(Mode.MANUAL);
        return new Entry(item, mode, until, true);
    }

    Summary inspect() {
        return new Summary(samples.stream().map(this::describe).toList(), 0);
    }

    Summary change(Entry expected, boolean allow) {
        var item = samples.stream().filter(expected.item()::equals).findFirst().orElseThrow();
        if (!expected.configurable() || !describe(item).equals(expected)
                || allow == (expected.mode() == Mode.ALLOWED)) {
            throw new ConcurrentModificationException("Refresh the demo");
        }
        if (allow) store.allow(item, clock.instant().plus(VALIDITY));
        else store.revoke(item.key());
        return inspect();
    }

    private static byte[] sampleResponse(String model, String instruction, String markdown) {
        if (!model.equals("deepseek-flash")) throw new IllegalArgumentException("Unsupported sample");
        var reply = AutomationPractice.answer(instruction, markdown);
        var response = Map.of("choices", List.of(Map.of("finish_reason", "stop",
                        "message", Map.of("role", "assistant", "content", reply))),
                "usage", Map.of("prompt_tokens", 1, "completion_tokens", 1, "total_tokens", 2));
        return new Gson().toJson(response).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    Summary simulate() {
        return simulate(campus::lookup);
    }

    Summary simulate(ActionCommands.ReceiptLookup receipts) {
        try (var catalog = new PluginCatalog(List.of(campus))) {
            var values = AutomationPractice.sync(db, catalog, clock);
            if (values.size() != samples.size() || !values.containsAll(samples)) {
                throw new IllegalStateException("Unexpected demo revision");
            }
            var prepare = new SubmissionPreparation(catalog, campus,
                    new BackgroundSolver(PracticeDelegation::sampleResponse), HtmlMaterial::render);
            var work = samples.stream().map(item ->
                    new AutomationBatch.Work(AutomationPractice.task(db, item), item)).toList();
            try (var queue = new BackgroundTasks(db, catalog, clock, prepare,
                    Map.of(SOURCE, campus.supportedActions()), receipts)) {
                var results = new AutomationBatch(queue).run(work).toCompletableFuture().join();
                int reports = 0;
                for (int i = 0; i < results.size(); i++) {
                    var outcome = results.get(i);
                    var item = samples.get(i);
                    if (!item.key().equals(outcome.key())) throw new IllegalStateException("Mismatched result");
                    if (outcome.decision().newReport()) reports++;
                    if (outcome.decision().result() == BackgroundTasks.Result.MANUAL
                            && store.find(item).filter(p -> p.until().isAfter(clock.instant())).isPresent()) {
                        store.revoke(outcome.key());
                    }
                }
                return new Summary(inspect().entries(), reports);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Demo interrupted");
        }
    }
}
