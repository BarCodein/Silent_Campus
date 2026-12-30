package org.quietcampus.core;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.CampusPlugin.Origin.DEMO;
import static org.quietcampus.core.SourceState.Status.*;
import static org.quietcampus.core.SyncEvent.Kind.*;

/** 第二页各边界发生故障后，丢弃服务与目录，只保留已经落库的进度。 */
class SyncRecoveryTest extends SyncFixture {
    enum Fault { READ, PULL_INTERRUPTED, BEFORE_COMMIT, AFTER_COMMIT }

    private InboxStore faultyStore(Fault fault) {
        return new InboxStore() {
            public SourceState state(SourceKey key) {
                var saved = store.state(key);
                if (saved.generation() == 1 && fault == Fault.READ) {
                    throw new IllegalStateException("Checkpoint unavailable");
                }
                return saved;
            }

            public List<RawItem> items(SourceKey key) {
                return store.items(key);
            }

            public void commit(SourceKey key, SourceState next, List<RawItem> items) {
                if (next.generation() == 2 && fault == Fault.BEFORE_COMMIT) {
                    throw new IllegalStateException("Write rejected");
                }
                store.commit(key, next, items);
                if (next.generation() == 2 && fault == Fault.AFTER_COMMIT) {
                    throw new IllegalStateException("Acknowledgement lost");
                }
            }
        };
    }

    @ParameterizedTest
    @EnumSource(Fault.class)
    void reopensActualCheckpointAndConvergesAfterOverlappingDeliveryAndOutage(Fault fault) throws Exception {
        var events = new ArrayList<SyncEvent>();
        var requests = new ArrayList<String>();
        Reader first = (key, cursor) -> {
            requests.add(cursor.orElse("start"));
            if (cursor.isEmpty()) {
                return more("a", item(key, 1));
            }
            if (fault == Fault.PULL_INTERRUPTED) {
                throw new InterruptedException();
            }
            return more("b", item(key, 2));
        };
        try (var plugins = new PluginCatalog(List.of(first))) {
            var service = new SyncService(plugins, faultyStore(fault), clock, DEMO);
            try (var registration = service.subscribe(events::add);
                 var scheduler = new SyncScheduler(service, clock::advance)) {
                var error = assertThrows(ExecutionException.class, () -> await(scheduler.start(SOURCE, LIMITS)));
                if (fault == Fault.PULL_INTERRUPTED) {
                    assertInstanceOf(InterruptedException.class, error.getCause());
                } else {
                    assertInstanceOf(IllegalStateException.class, error.getCause());
                }
            }
        }
        boolean landed = fault == Fault.AFTER_COMMIT;
        assertEquals(fault == Fault.READ ? List.of("start") : List.of("start", "a"), requests);
        assertEquals(List.of(item(SOURCE, landed ? 2 : 1)), store.items(SOURCE));
        assertEquals(Optional.of(landed ? "b" : "a"), store.state(SOURCE).cursor());
        assertEquals(List.of(new SyncEvent(PAGE_COMMITTED, SOURCE, 1, NEVER, MORE),
                new SyncEvent(STATUS_CHANGED, SOURCE, 1, NEVER, MORE)), events);

        requests.clear();
        events.clear();
        var offline = new AtomicBoolean(true);
        Reader restarted = (key, cursor) -> {
            requests.add(cursor.orElseThrow());
            if (cursor.get().equals("a")) {
                return more("b", item(key, 1), item(key, 2));
            }
            assertEquals("b", cursor.get());
            if (offline.getAndSet(false)) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            return done(item(key, 3), item(key, 2));
        };
        try (var plugins = new PluginCatalog(List.of(restarted))) {
            var service = new SyncService(plugins, store, clock, DEMO);
            try (var registration = service.subscribe(events::add);
                 var scheduler = new SyncScheduler(service, clock::advance)) {
                var result = await(scheduler.start(SOURCE, LIMITS));
                assertEquals(SyncScheduler.Stop.CURRENT, result.stop());
                assertEquals(landed ? 1 : 2, result.pages());
                assertEquals(1, result.retries());
            }
        }
        assertEquals(landed ? List.of("b", "b") : List.of("a", "b", "b"), requests);
        assertEquals(List.of(item(SOURCE, 3)), store.items(SOURCE));
        assertEquals(new SourceState(4, Optional.empty(), CURRENT, Optional.of(Instant.EPOCH.plusSeconds(1))),
                store.state(SOURCE));
        var expected = new ArrayList<SyncEvent>();
        if (!landed) {
            expected.add(new SyncEvent(PAGE_COMMITTED, SOURCE, 2, MORE, MORE));
        }
        expected.add(new SyncEvent(STATUS_CHANGED, SOURCE, 3, MORE, UNAVAILABLE));
        expected.add(new SyncEvent(PAGE_COMMITTED, SOURCE, 4, UNAVAILABLE, CURRENT));
        expected.add(new SyncEvent(STATUS_CHANGED, SOURCE, 4, UNAVAILABLE, CURRENT));
        assertEquals(expected, events);
    }
}
