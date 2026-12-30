package org.quietcampus.app;

import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.core.ActionCommands;
import org.quietcampus.core.ActionJournal;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.TaskStore;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.PrivateActionJournal;
import org.quietcampus.storage.PrivateWorkspace;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.ReentrantLock;

import static org.quietcampus.app.DelegationStore.action;

/** Called between a successful sync and reminder delivery. No catalog or authority is implicit. */
final class BackgroundTasks implements AutoCloseable {
    enum Result { MANUAL, CHECK_PLATFORM, COMPLETED }
    record Decision(Result result, boolean newReport) {
        static final Decision MANUAL = new Decision(Result.MANUAL, false);
        static final Decision CHECK = new Decision(Result.CHECK_PLATFORM, false);
    }

    interface Preparation extends AutoCloseable {
        @Override void close();
    }

    @FunctionalInterface
    interface Prepare {
        Preparation stage(RawItem item, UUID operation, Runnable check) throws InputFailure, InterruptedException;
    }

    private final PrivateWorkspace db;
    private final PluginCatalog plugins;
    private final DelegationStore store;
    private final Clock clock;
    private final ActionCommands commands;
    private final ActionJournal journal;
    private final Prepare prepare;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private static final class Gate {
        final ReentrantLock lock = new ReentrantLock();
        int users; // only accessed inside compute for this key
    }
    private final Map<ItemKey, Gate> active = new ConcurrentHashMap<>();
    private volatile boolean closed;

    BackgroundTasks(PrivateWorkspace db, PluginCatalog plugins, Clock clock, Prepare prepare,
                    Map<SourceKey, Set<String>> authorized, ActionCommands.ReceiptLookup receipts) {
        this.db = db;
        this.plugins = plugins;
        this.clock = clock;
        this.prepare = prepare;
        store = new DelegationStore(db);
        journal = new PrivateActionJournal(db);
        commands = new ActionCommands(plugins, db.tasks(), journal, clock, authorized, receipts);
    }

    CompletionStage<Decision> submit(TaskStore.Snapshot expected, RawItem item) {
        if (closed) throw new IllegalStateException("Closed");
        return CompletableFuture.supplyAsync(() -> {
            var key = item.key();
            // Serialise only this evidence. A slow platform must not block unrelated sources.
            var gate = active.compute(key, (k, current) -> {
                var result = current == null ? new Gate() : current;
                result.users++;
                return result;
            });
            gate.lock.lock();
            try {
                return process(expected, item);
            } finally {
                gate.lock.unlock();
                active.compute(key, (k, current) -> --gate.users == 0 ? null : gate);
            }
        }, workers).minimalCompletionStage();
    }

    private boolean current(TaskStore.Snapshot expected, RawItem item) {
        return db.tasks().find(expected.task().id()).filter(expected::equals).isPresent()
                && db.inbox().items(item.key().source()).stream().anyMatch(item::equals);
    }

    private void check(TaskStore.Snapshot expected, RawItem item, DelegationStore.Permit permit) {
        var now = clock.instant();
        if (closed || Thread.currentThread().isInterrupted() || !permit.until().isAfter(now)
                || item.dueAt().filter(d -> !d.isAfter(now)).isPresent()
                || !current(expected, item) || store.find(item).filter(permit::equals).isEmpty()) {
            throw new SecurityException("Delegation expired or revoked");
        }
    }

    private Decision process(TaskStore.Snapshot expected, RawItem item) {
        var task = expected.task();
        if (!task.evidence().equals(List.of(item.key()))
                || (item.kind() != RawItem.Kind.QUIZ && item.kind() != RawItem.Kind.ASSIGNMENT)) {
            return Decision.MANUAL;
        }
        var prior = store.previous(item.key());
        if (prior.isPresent()) {
            var attempt = prior.get();
            if (!attempt.taskId().equals(task.id()) || attempt.revision() != item.revision()
                    || attempt.kind() != item.kind()) return Decision.CHECK;
            return recover(attempt, item);
        }
        if (task.status() != Task.Status.OPEN || task.handler() != Task.Handler.AGENT_CANDIDATE
                || item.progress() != RawItem.Progress.OPEN) return Decision.MANUAL;
        var capability = plugins.capabilities().get(item.key().source().pluginId());
        if (capability == null || !capability.enabled() || !capability.output()
                || capability.origin() != CampusPlugin.Origin.DEMO
                || item.kind() == RawItem.Kind.QUIZ && !capability.quizInput()) return Decision.MANUAL;
        var permission = store.find(item);
        if (permission.isEmpty()) return Decision.MANUAL;
        var permit = permission.get();
        var operation = UUID.randomUUID();
        var attempt = new DelegationStore.Attempt(operation, task.id(), expected.version(), item.revision(), item.kind());
        var request = new ActionOutput.Request(operation, item.key(), action(item.kind()), Map.of());
        boolean dispatchStarted = false;
        try {
            Runnable guard = () -> check(expected, item, permit);
            guard.run();
            var grant = commands.authorize(expected, request, permit.until());
            if (!store.claimPreparation(item, permit)) return Decision.MANUAL;
            guard.run();
            try (var staged = prepare.stage(item, operation, guard)) {
                if (staged == null) return Decision.MANUAL;
                guard.run();
                store.begin(item.key(), attempt);
                dispatchStarted = true;
                return finish(attempt, item, commands.execute(grant));
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (InputFailure | RuntimeException failure) {
            // A failed acknowledgement cannot prove that the platform did not receive a request.
        }
        // SQLite rejects work on interrupted threads. Resolve any possible dispatch on the next open.
        if (Thread.currentThread().isInterrupted()) return dispatchStarted ? Decision.CHECK : Decision.MANUAL;
        var saved = store.previous(item.key());
        if (saved.isEmpty()) return Decision.MANUAL;
        return journal.find(saved.get().operation()).map(entry -> switch (entry.status()) {
            case REJECTED, NOT_SENT -> Decision.MANUAL;
            default -> Decision.CHECK;
        }).orElse(Decision.MANUAL);
    }

    private Decision recover(DelegationStore.Attempt previous, RawItem item) {
        var entry = journal.find(previous.operation());
        if (entry.isEmpty()) return Decision.MANUAL; // crash before the pre-dispatch reservation
        var saved = entry.get();
        if (saved.status() == ActionJournal.Status.PENDING || saved.status() == ActionJournal.Status.UNKNOWN) {
            try {
                saved = commands.reconcile(previous.operation());
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return Decision.CHECK;
            }
        }
        return finish(previous, item, saved);
    }

    private Decision finish(DelegationStore.Attempt attempt, RawItem item, ActionJournal.Entry entry) {
        return switch (entry.status()) {
            case REJECTED, NOT_SENT -> Decision.MANUAL;
            case UNKNOWN, PENDING -> Decision.CHECK;
            case CONFIRMED -> {
                var saved = db.tasks().find(attempt.taskId()).orElseThrow();
                var task = saved.task();
                if (item.revision() != attempt.revision() || item.kind() != attempt.kind()
                        || !task.evidence().equals(List.of(item.key())) || !current(saved, item)) yield Decision.CHECK;
                if (task.status() == Task.Status.OPEN && attempt.matches(saved, item)) {
                    var done = new Task(task.id(), task.title(), task.dueAt(), Task.Status.COMPLETED,
                            task.urgency(), task.handler(), task.evidence());
                    db.tasks().save(done, saved.version());
                } else if (task.status() != Task.Status.COMPLETED || saved.version() != attempt.version() + 1) {
                    yield Decision.CHECK;
                }
                yield new Decision(Result.COMPLETED, store.report(attempt));
            }
        };
    }

    @Override public void close() {
        closed = true;
        workers.shutdownNow();
        workers.close();
        active.clear();
    }
}
