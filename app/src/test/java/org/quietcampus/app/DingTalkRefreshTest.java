package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.PushInput;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceRefresh;
import org.quietcampus.core.SyncScheduler;
import org.quietcampus.core.SyncService;
import org.quietcampus.dingtalk.DingTalkInput;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.SqliteInboxStore;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.dingtalk.HistoryReader.*;

/** Synthetic event delivery is only a wake-up. A frozen, scoped history scan supplies the records. */
class DingTalkRefreshTest {
    private static final SourceKey SOURCE = new SourceKey("dingtalk", "sandbox", "course");
    private static final Instant START = Instant.parse("2026-01-15T00:00:00Z");
    private static final SyncScheduler.Limits LIMITS = new SyncScheduler.Limits(
            4, Duration.ofSeconds(20), 1, Duration.ofMillis(5), Duration.ofMillis(10));
    @TempDir Path temp;

    private static final class SignalSource implements PullInput, PushInput {
        private final DingTalkInput input;
        private Consumer<RawItem> deliver;
        private int closed;

        SignalSource(Clock clock, HistoryReader reader) {
            input = new DingTalkInput(reader, Set.of(SOURCE), clock, Origin.DEMO);
        }

        public String id() { return input.id(); }
        public Origin origin() { return input.origin(); }
        public int apiMajor() { return input.apiMajor(); }
        public Page pull(SourceKey source, Optional<String> cursor) throws InputFailure, InterruptedException {
            return input.pull(source, cursor);
        }

        public Subscription subscribe(SourceKey source, Consumer<RawItem> items, Consumer<InputFailure> errors) {
            assertEquals(SOURCE, source);
            this.deliver = items;
            return () -> closed++;
        }

        void emit(SourceKey key) {
            deliver.accept(new RawItem(new ItemKey(key, "signal"), 1, RawItem.Kind.MESSAGE,
                    "合成信号", "此文本不可入库", START, Optional.empty(), RawItem.Progress.UNKNOWN));
        }
    }

    @Test
    void burstInsideFrozenWindowTriggersExactlyOneCatchUpWithoutTrustingEventPayload() throws Exception {
        var now = new AtomicReference<>(START);
        var clock = ((InstantSource) now::get).withZone(ZoneOffset.UTC);
        var firstRead = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var earlier = new Message(SOURCE, "earlier", START.minusSeconds(2), Optional.empty(), Type.TEXT, "之前");
        var later = new Message(SOURCE, "later", START.plusSeconds(1), Optional.empty(), Type.TEXT, "之后");
        var plugin = new SignalSource(clock, query -> {
            switch (calls.incrementAndGet()) {
                case 1 -> {
                    assertEquals(START, query.untilExclusive());
                    firstRead.countDown();
                    assertTrue(release.await(8, TimeUnit.SECONDS));
                    return new Batch(SOURCE, List.of(earlier), Coverage.COMPLETE, Optional.empty());
                }
                case 2 -> {
                    assertEquals(START.plusSeconds(3), query.untilExclusive());
                    assertEquals(START.minusSeconds(600), query.fromInclusive());
                    return new Batch(SOURCE, List.of(earlier, later), Coverage.COMPLETE, Optional.empty());
                }
                default -> throw new AssertionError("one pull per signal would start an extra round");
            }
        });
        var file = temp.resolve("signals.db");
        var store = new SqliteInboxStore(file);
        var pending = new AtomicReference<CompletionStage<SyncScheduler.Result>>();
        var invalid = new AtomicReference<InputFailure.Reason>();
        var received = new AtomicInteger();
        try (var plugins = new PluginCatalog(List.of(plugin));
             var scheduler = new SyncScheduler(new SyncService(plugins, store, clock, CampusPlugin.Origin.DEMO));
             var refresh = new SourceRefresh(scheduler, SOURCE, LIMITS);
             var subscription = plugins.subscribe(SOURCE, CampusPlugin.Origin.DEMO, ignored -> {
                 received.incrementAndGet();
                 pending.set(refresh.request());
             }, failure -> invalid.set(failure.reason()))) {
            var first = refresh.request();
            try {
                assertTrue(firstRead.await(8, TimeUnit.SECONDS));
                plugin.emit(new SourceKey("dingtalk", "other", "course"));
                assertEquals(InputFailure.Reason.INVALID_DATA, invalid.get());
                assertNull(pending.get());
                now.set(START.plusSeconds(3));
                for (int i = 0; i < 500; i++) plugin.emit(SOURCE);
                assertEquals(500, received.get());
                assertEquals(1, calls.get());
                assertTrue(store.items(SOURCE).isEmpty());
            } finally {
                release.countDown();
            }
            assertEquals(SyncScheduler.Stop.CURRENT, first.toCompletableFuture().get(8, TimeUnit.SECONDS).stop());
            assertEquals(SyncScheduler.Stop.CURRENT, pending.get().toCompletableFuture().get(8, TimeUnit.SECONDS).stop());
            assertEquals(2, calls.get());
            plugins.disable(plugin.id());
            plugin.emit(SOURCE);
            assertEquals(500, received.get());
        }
        assertEquals(1, plugin.closed);
        var restart = new SqliteInboxStore(file);
        assertEquals(2, restart.state(SOURCE).generation());
        var rows = restart.items(SOURCE);
        assertEquals(List.of("之前", "之后"), rows.stream().map(RawItem::body).toList());
        assertEquals(earlier.createdAt().toEpochMilli(), rows.getFirst().revision());
        assertEquals(later.createdAt().toEpochMilli(), rows.getLast().revision());
    }
}
