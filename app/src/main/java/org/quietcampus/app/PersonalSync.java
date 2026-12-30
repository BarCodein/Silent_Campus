package org.quietcampus.app;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.core.InboxStore;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceRefresh;
import org.quietcampus.core.SyncScheduler;
import org.quietcampus.core.SyncService;
import org.quietcampus.dingtalk.DingTalkInput;
import org.quietcampus.dingtalk.DwsEvents;
import org.quietcampus.dingtalk.DwsHistoryReader;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.PrivateWorkspace;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** One refresh owner per selected source. Live plugins are constructed only after decrypting consent. */
final class PersonalSync implements AutoCloseable {
    private static final SyncScheduler.Limits LIMITS = new SyncScheduler.Limits(
            6, Duration.ofSeconds(95), 1, Duration.ofSeconds(1), Duration.ofSeconds(4));
    private final PluginCatalog catalog;
    private final SyncScheduler scheduler;
    private final SyncScheduler.Limits limits;
    private final Predicate<SourceKey> admission;
    private final Set<SourceKey> running = new HashSet<>();
    private final Map<SourceKey, SourceRefresh> active = new HashMap<>();
    private final Set<SourceKey> sources;
    private final DwsEvents events;
    private final boolean practice;
    private final AtomicLong signals = new AtomicLong();
    private Consumer<SourceKey> listener;
    private boolean closed;

    static PersonalSync live(Path executable, PersonalVault.Profile profile, PrivateWorkspace db, Clock clock) {
        return messages(new DwsHistoryReader(executable, profile.bindings()), profile.bindings().keySet(),
                db, clock, CampusPlugin.Origin.LIVE, profile.since(),
                new DwsEvents(executable, profile.bindings()));
    }

    static PersonalSync messages(HistoryReader reader, Set<SourceKey> sources, PrivateWorkspace db, Clock clock,
                                 CampusPlugin.Origin mode, Instant since, DwsEvents events) {
        return messages(reader, sources, db, clock, mode, since, events, LIMITS, null);
    }

    /** A bounded read can decline a new round before the scheduler touches the source state. */
    static PersonalSync messages(HistoryReader reader, Set<SourceKey> sources, PrivateWorkspace db, Clock clock,
                                 CampusPlugin.Origin mode, Instant since, DwsEvents events,
                                 SyncScheduler.Limits limits, Predicate<SourceKey> admission) {
        var inbox = new DingTalkInbox(db);
        var input = new DingTalkInput(reader, sources, clock, mode, since, inbox);
        return new PersonalSync(input, sources, inbox, clock, events, limits, admission);
    }

    PersonalSync(DingTalkInput input, Set<SourceKey> sources, InboxStore inbox, Clock clock) {
        this(input, sources, inbox, clock, null, LIMITS, null);
    }

    private PersonalSync(DingTalkInput input, Set<SourceKey> sources, InboxStore inbox, Clock clock,
                         DwsEvents events, SyncScheduler.Limits limits, Predicate<SourceKey> admission) {
        this.limits = Objects.requireNonNull(limits);
        this.admission = admission;
        this.events = events;
        this.practice = input.origin() == CampusPlugin.Origin.DEMO;
        this.sources = Set.copyOf(sources);
        catalog = new PluginCatalog(List.of(input));
        catalog.enable(input.id());
        scheduler = new SyncScheduler(new SyncService(catalog, inbox, clock, input.origin()), 4);
    }

    synchronized void listen(Consumer<SourceKey> signal) {
        if (closed || listener != null) throw new IllegalStateException("Inactive subscription owner");
        listener = source -> {
            signals.incrementAndGet();
            signal.accept(source);
        };
        if (events != null) active.keySet().forEach(key -> events.start(key, listener));
    }

    long signals() { return signals.get(); }

    boolean canListen() {
        return events != null;
    }

    boolean practice() {
        return practice;
    }

    DwsEvents.State state(SourceKey source) {
        return events == null ? DwsEvents.State.STOPPED : events.state(source);
    }

    synchronized void setEnabled(SourceKey source, boolean enabled) {
        if (closed || !sources.contains(source)) throw new IllegalStateException("Unknown or closed source");
        if (enabled) {
            active.computeIfAbsent(source, key -> new SourceRefresh(scheduler, key, limits));
            if (events != null && listener != null) events.start(source, listener);
        } else {
            if (events != null) events.stop(source);
            var prior = active.remove(source);
            if (prior != null) prior.close();
        }
    }

    synchronized CompletionStage<SyncScheduler.Result> request(SourceKey source) {
        var worker = active.get(source);
        if (worker == null) return CompletableFuture.failedStage(new IllegalStateException("Inactive source"));
        if (admission == null) return worker.request();
        // A pending SourceRefresh request would otherwise start immediately after CURRENT,
        // without rechecking whether the preceding read consumed the one-off allowance.
        if (!admission.test(source) || !running.add(source)) {
            return CompletableFuture.completedStage(new SyncScheduler.Result(
                    SyncScheduler.Stop.CANCELLED, 0, 0, Optional.empty()));
        }
        return worker.request().whenComplete((result, failure) -> {
            synchronized (PersonalSync.this) {
                running.remove(source);
            }
        });
    }

    synchronized void cancel(SourceKey source) {
        if (active.containsKey(source)) scheduler.cancel(source);
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        if (events != null) events.close();
        active.values().forEach(SourceRefresh::close);
        active.clear();
        scheduler.close();
        catalog.close();
    }
}
