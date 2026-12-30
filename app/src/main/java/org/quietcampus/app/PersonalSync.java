package org.quietcampus.app;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.core.InboxStore;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceRefresh;
import org.quietcampus.core.SyncScheduler;
import org.quietcampus.core.SyncService;
import org.quietcampus.dingtalk.DingTalkInput;
import org.quietcampus.dingtalk.DwsHistoryReader;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** One refresh owner per selected source. Live plugins are constructed only after decrypting consent. */
final class PersonalSync implements AutoCloseable {
    private static final SyncScheduler.Limits LIMITS = new SyncScheduler.Limits(
            6, Duration.ofSeconds(95), 1, Duration.ofSeconds(1), Duration.ofSeconds(4));
    private final PluginCatalog catalog;
    private final SyncScheduler scheduler;
    private final Map<SourceKey, SourceRefresh> active = new HashMap<>();
    private final Set<SourceKey> sources;
    private boolean closed;

    static PersonalSync live(Path executable, PersonalVault.Profile profile, InboxStore inbox, Clock clock) {
        var reader = new DwsHistoryReader(executable, profile.bindings());
        var input = new DingTalkInput(reader, profile.bindings().keySet(), clock,
                CampusPlugin.Origin.LIVE, profile.since());
        return new PersonalSync(input, profile.bindings().keySet(), inbox, clock);
    }

    PersonalSync(DingTalkInput input, Set<SourceKey> sources, InboxStore inbox, Clock clock) {
        this.sources = Set.copyOf(sources);
        catalog = new PluginCatalog(List.of(input));
        catalog.enable(input.id());
        scheduler = new SyncScheduler(new SyncService(catalog, inbox, clock, input.origin()), 4);
    }

    synchronized void setEnabled(SourceKey source, boolean enabled) {
        if (closed || !sources.contains(source)) throw new IllegalStateException("Unknown or closed source");
        if (enabled) {
            active.computeIfAbsent(source, key -> new SourceRefresh(scheduler, key, LIMITS));
        } else {
            var prior = active.remove(source);
            if (prior != null) prior.close();
        }
    }

    synchronized CompletionStage<SyncScheduler.Result> request(SourceKey source) {
        var worker = active.get(source);
        if (worker == null) return CompletableFuture.failedStage(new IllegalStateException("Inactive source"));
        return worker.request();
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        active.values().forEach(SourceRefresh::close);
        active.clear();
        scheduler.close();
        catalog.close();
    }
}
