package org.quietcampus.core;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

import static org.quietcampus.core.SourceState.Status;

/** 每次只处理一页，调度器可以在任意两页之间取消、休眠或重启。 */
public final class SyncService {
    private final PluginCatalog plugins;
    private final InboxStore store;
    private final Clock clock;
    private final CampusPlugin.Origin mode;

    public SyncService(PluginCatalog plugins, InboxStore store, Clock clock, CampusPlugin.Origin mode) {
        this.plugins = plugins;
        this.store = store;
        this.clock = clock;
        this.mode = mode;
    }

    public SourceState pullOnce(SourceKey source) throws InterruptedException {
        PullInput input = plugins.requirePull(source.pluginId(), mode);
        SourceState before = store.state(source);
        PullInput.Page page;
        try {
            page = input.pull(source, before.cursor());
        } catch (InputFailure failure) {
            return fail(source, before, switch (failure.reason()) {
                case LOGIN_REQUIRED -> Status.LOGIN_REQUIRED;
                case UNAVAILABLE -> Status.UNAVAILABLE;
                case INVALID_DATA -> Status.INVALID_DATA;
            });
        } catch (RuntimeException malformed) {
            return fail(source, before, Status.INVALID_DATA);
        }
        if (page == null || (page.hasMore() && page.nextCursor().equals(before.cursor()))
                || page.items().stream().anyMatch(item -> !item.key().source().equals(source))) {
            return fail(source, before, Status.INVALID_DATA);
        }

        var after = new SourceState(before.generation() + 1, page.nextCursor(),
                page.hasMore() ? Status.MORE : Status.CURRENT, Optional.of(clock.instant()));
        store.commit(source, after, page.items());
        return after;
    }

    private SourceState fail(SourceKey source, SourceState before, Status status) {
        var failed = new SourceState(before.generation() + 1, before.cursor(), status, before.lastSuccess());
        store.commit(source, failed, List.of());
        return failed;
    }
}
