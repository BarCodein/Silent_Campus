package org.quietcampus.core;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import static org.quietcampus.core.SourceState.Status;

/** 每次只处理一页，调度器可以在任意两页之间取消、休眠或重启。 */
public final class SyncService {
    public interface Registration extends AutoCloseable {
        @Override
        void close();
    }

    private final PluginCatalog plugins;
    private final InboxStore store;
    private final Clock clock;
    private final CampusPlugin.Origin mode;
    private final List<Listener> observers = new CopyOnWriteArrayList<>();

    public SyncService(PluginCatalog plugins, InboxStore store, Clock clock, CampusPlugin.Origin mode) {
        this.plugins = Objects.requireNonNull(plugins);
        this.store = Objects.requireNonNull(store);
        this.clock = Objects.requireNonNull(clock);
        this.mode = Objects.requireNonNull(mode);
    }

    /** 与提交同线程通知。不同来源可以并发，观察者应快速返回。 */
    public Registration subscribe(Consumer<SyncEvent> observer) {
        var registration = new Listener(Objects.requireNonNull(observer));
        observers.add(registration);
        return registration;
    }

    private final class Listener implements Registration {
        private volatile Consumer<SyncEvent> callback;

        Listener(Consumer<SyncEvent> callback) {
            this.callback = callback;
        }

        @Override
        public void close() {
            // 发布中的列表快照可能仍持有此项。阻止尚未开始的投递。
            callback = null;
            observers.remove(this);
        }
    }

    public SourceState pullOnce(SourceKey source) throws InterruptedException {
        try (var session = open(source)) {
            return pullOnce(session);
        }
    }

    PullSession open(SourceKey source) {
        return plugins.openPull(source, mode, clock);
    }

    SourceState pullOnce(PullSession session) throws InterruptedException {
        session.check();
        var source = session.source();
        SourceState before = store.state(source);
        PullInput.Page page;
        try {
            page = session.pull(before.cursor());
        } catch (InputFailure failure) {
            return fail(session, before, switch (failure.reason()) {
                case LOGIN_REQUIRED -> Status.LOGIN_REQUIRED;
                case UNAVAILABLE -> Status.UNAVAILABLE;
                case INVALID_DATA -> Status.INVALID_DATA;
            });
        }
        session.check();
        if (page == null || session.loops(page) || !validItems(source, page.items())) {
            return fail(session, before, Status.INVALID_DATA);
        }

        var after = new SourceState(before.generation() + 1, page.nextCursor(),
                page.hasMore() ? Status.MORE : Status.CURRENT, Optional.of(clock.instant()));
        return commit(session, before, after, page.items());
    }

    private static boolean validItems(SourceKey source, List<RawItem> items) {
        // 保留每个修订的首条记录，避免中间夹着更高修订时漏掉同页矛盾。
        record Revision(ItemKey key, long number) {}
        var seen = new HashMap<Revision, RawItem>();
        for (var item : items) {
            if (!item.key().source().equals(source)) {
                return false;
            }
            var first = seen.putIfAbsent(new Revision(item.key(), item.revision()), item);
            if (first != null && (first.kind() != item.kind()
                    || !first.title().equals(item.title())
                    || !first.body().equals(item.body())
                    || !first.dueAt().equals(item.dueAt())
                    || first.progress() != item.progress())) {
                return false;
            }
        }
        return true;
    }

    private static SourceState failureState(SourceState before, Status status) {
        return new SourceState(before.generation() + 1, before.cursor(), status, before.lastSuccess());
    }

    private SourceState fail(PullSession session, SourceState before, Status status) throws InterruptedException {
        return commit(session, before, failureState(before, status), List.of());
    }

    private SourceState commit(PullSession session, SourceState before, SourceState after, List<RawItem> items)
            throws InterruptedException {
        session.check();
        var source = session.source();
        try {
            store.commit(source, after, items);
        } catch (RevisionConflictException conflict) {
            // 回滚或资源清理另有错误时无法确认事务结果。空提交也不应出现修订冲突。
            if (items.isEmpty() || conflict.getSuppressed().length != 0 || conflict.getCause() != null) {
                throw conflict;
            }
            session.check();
            after = failureState(before, Status.INVALID_DATA);
            store.commit(source, after, List.of());
        }
        if (after.status() == Status.MORE || after.status() == Status.CURRENT) {
            publish(new SyncEvent(SyncEvent.Kind.PAGE_COMMITTED, source, after.generation(),
                    before.status(), after.status()));
        }
        if (before.status() != after.status()) {
            publish(new SyncEvent(SyncEvent.Kind.STATUS_CHANGED, source, after.generation(),
                    before.status(), after.status()));
        }
        return after;
    }

    private void publish(SyncEvent event) {
        for (var listener : observers) {
            var observer = listener.callback;
            if (observer == null) {
                continue;
            }
            try {
                observer.accept(event);
            } catch (RuntimeException failure) {
                System.getLogger(SyncService.class.getName()).log(System.Logger.Level.WARNING,
                        "Sync observer failed: {0}", failure.getClass().getSimpleName());
            }
        }
    }
}
