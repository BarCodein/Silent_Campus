package org.quietcampus.core;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

class SyncFixture {
    static final SourceKey SOURCE = new SourceKey("fixture", "local", "group");
    static final SourceKey OTHER = new SourceKey("fixture", "local", "other");
    static final SyncScheduler.Limits LIMITS = new SyncScheduler.Limits(
            8, Duration.ofMinutes(1), 4, Duration.ofSeconds(1), Duration.ofSeconds(3));

    @FunctionalInterface
    interface Reader extends PullInput {
        default String id() { return SOURCE.pluginId(); }
        default Origin origin() { return Origin.DEMO; }
        default int apiMajor() { return API_MAJOR; }
    }

    static final class TestClock extends Clock {
        private final AtomicReference<Instant> now = new AtomicReference<>(Instant.EPOCH);

        void advance(Duration elapsed) { now.updateAndGet(time -> time.plus(elapsed)); }
        public Instant instant() { return now.get(); }
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
    }

    static class Memory implements InboxStore {
        private final Map<SourceKey, SourceState> states = new HashMap<>();
        private final Map<ItemKey, RawItem> rows = new HashMap<>();

        public synchronized SourceState state(SourceKey key) {
            return states.getOrDefault(key, SourceState.initial());
        }

        public synchronized List<RawItem> items(SourceKey key) {
            return rows.values().stream().filter(item -> item.key().source().equals(key)).toList();
        }

        public synchronized void commit(SourceKey key, SourceState next, List<RawItem> items) {
            if (state(key).generation() + 1 != next.generation()) {
                throw new ConcurrentModificationException();
            }
            // 先按键核对提交前的快照，全部通过后才允许整页写入。
            for (var item : items) {
                var existing = rows.get(item.key());
                if (existing != null && existing.revision() == item.revision()) {
                    var replay = new RawItem(existing.key(), existing.revision(), existing.kind(), existing.title(),
                            existing.body(), item.observedAt(), existing.dueAt(), existing.progress());
                    if (!replay.equals(item)) {
                        throw new RevisionConflictException();
                    }
                }
            }
            for (var item : items) {
                rows.merge(item.key(), item, (old, fresh) -> fresh.revision() > old.revision() ? fresh : old);
            }
            states.put(key, next);
        }
    }

    final TestClock clock = new TestClock();
    final Memory store = new Memory();

    SyncService service(Reader input) {
        return new SyncService(new PluginCatalog(List.of(input)), store, clock, CampusPlugin.Origin.DEMO);
    }

    static RawItem item(SourceKey key, long revision) {
        return new RawItem(new ItemKey(key, "one"), revision, RawItem.Kind.MESSAGE,
                "样本标题", "样本正文", Instant.EPOCH, Optional.empty(), RawItem.Progress.UNKNOWN);
    }

    static PullInput.Page more(String cursor, RawItem... items) {
        return new PullInput.Page(List.of(items), Optional.of(cursor), true);
    }

    static PullInput.Page done(RawItem... items) {
        return new PullInput.Page(List.of(items), Optional.empty(), false);
    }

    static SyncScheduler.Result await(CompletionStage<SyncScheduler.Result> work) throws Exception {
        return work.toCompletableFuture().get(5, TimeUnit.SECONDS);
    }
}
