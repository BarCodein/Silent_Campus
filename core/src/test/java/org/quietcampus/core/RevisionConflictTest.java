package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.CampusPlugin.Origin.DEMO;
import static org.quietcampus.core.SourceState.Status.*;
import static org.quietcampus.core.SyncEvent.Kind.*;

class RevisionConflictTest extends SyncFixture {
    private static final ItemKey KEY = new ItemKey(SOURCE, "card");
    private static final RawItem FIRST = card("原始", 3, Instant.EPOCH);
    private static final RawItem CHANGED = card("变更", 3, Instant.EPOCH.plusSeconds(1));
    private static final Optional<String> CHECKPOINT = Optional.of("resume");

    private static RawItem card(String body, long revision, Instant observed) {
        return new RawItem(KEY, revision, RawItem.Kind.QUIZ, "标题", body, observed,
                Optional.of(Instant.EPOCH), RawItem.Progress.UNKNOWN);
    }

    private static class TrackingStore extends Memory {
        final List<Integer> writes = new ArrayList<>();

        @Override
        public List<RawItem> items(SourceKey source) {
            throw new AssertionError("Sync must not scan stored items");
        }

        List<RawItem> saved() {
            return super.items(SOURCE);
        }

        @Override
        public void commit(SourceKey source, SourceState next, List<RawItem> items) {
            writes.add(items.size());
            super.commit(source, next, items);
        }
    }

    private final List<SyncEvent> events = new ArrayList<>();

    private SyncService observe(InboxStore memory, Reader input) {
        var sync = new SyncService(new PluginCatalog(List.of(input)), memory, clock, DEMO);
        sync.subscribe(events::add);
        return sync;
    }

    static Stream<RawItem> contradictoryItems() {
        return Stream.of(
                new RawItem(KEY, 3, RawItem.Kind.LESSON, FIRST.title(), FIRST.body(),
                        FIRST.observedAt(), FIRST.dueAt(), FIRST.progress()),
                new RawItem(KEY, 3, FIRST.kind(), "标题 ", FIRST.body(),
                        FIRST.observedAt(), FIRST.dueAt(), FIRST.progress()),
                CHANGED,
                new RawItem(KEY, 3, FIRST.kind(), FIRST.title(), FIRST.body(),
                        FIRST.observedAt(), Optional.empty(), FIRST.progress()),
                new RawItem(KEY, 3, FIRST.kind(), FIRST.title(), FIRST.body(),
                        FIRST.observedAt(), Optional.of(Instant.EPOCH.plusNanos(1)), FIRST.progress()),
                new RawItem(KEY, 3, FIRST.kind(), FIRST.title(), FIRST.body(),
                        FIRST.observedAt(), FIRST.dueAt(), RawItem.Progress.DONE));
    }

    @ParameterizedTest
    @MethodSource("contradictoryItems")
    void samePageConflictNeverSubmitsRecordsEvenWithInterveningNewerRevision(RawItem changed)
            throws Exception {
        var memory = new TrackingStore();
        var sync = observe(memory, (key, cursor) -> more("bad", FIRST, item(key, 3),
                card("新修订", 4, Instant.EPOCH), changed));
        assertEquals(INVALID_DATA, sync.pullOnce(SOURCE).status());
        assertEquals(List.of(0), memory.writes);
        assertEquals(new SourceState(1, Optional.empty(), INVALID_DATA, Optional.empty()), memory.state(SOURCE));
        assertTrue(memory.saved().isEmpty());
        assertEquals(List.of(new SyncEvent(STATUS_CHANGED, SOURCE, 1, NEVER, INVALID_DATA)), events);
    }

    @Test
    void rolledBackPageKeepsProgressAndOnlyPublishesFailureAfterEmptyCommitThenResumes() throws Exception {
        var memory = new TrackingStore();
        var calls = new AtomicInteger();
        var sync = observe(memory, (key, cursor) -> {
            if (calls.incrementAndGet() == 1) {
                return more("resume", FIRST);
            }
            assertEquals(CHECKPOINT, cursor);
            clock.advance(Duration.ofSeconds(1));
            return more("must-not-advance", item(key, 4), CHANGED);
        });
        sync.subscribe(event -> assertEquals(event.generation(), memory.state(SOURCE).generation()));
        try (var scheduler = new SyncScheduler(sync)) {
            var result = await(scheduler.start(SOURCE, LIMITS));
            assertEquals(SyncScheduler.Stop.INVALID_DATA, result.stop());
            assertEquals(1, result.pages());
            assertEquals(0, result.retries());
            assertEquals(Optional.of(memory.state(SOURCE)), result.lastCommit());
        }
        assertEquals(List.of(1, 2, 0), memory.writes);
        assertEquals(List.of(FIRST), memory.saved());
        assertEquals(new SourceState(2, CHECKPOINT, INVALID_DATA, Optional.of(Instant.EPOCH)), memory.state(SOURCE));
        assertEquals(List.of(
                new SyncEvent(PAGE_COMMITTED, SOURCE, 1, NEVER, MORE),
                new SyncEvent(STATUS_CHANGED, SOURCE, 1, NEVER, MORE),
                new SyncEvent(STATUS_CHANGED, SOURCE, 2, MORE, INVALID_DATA)), events);

        events.clear();
        assertEquals(INVALID_DATA, sync.pullOnce(SOURCE).status());
        assertTrue(events.isEmpty());
        assertEquals(CHECKPOINT, memory.state(SOURCE).cursor());
        var corrected = card("变更", 4, clock.instant());
        var restarted = observe(memory, (key, cursor) -> {
            assertEquals(CHECKPOINT, cursor);
            return done(corrected);
        });
        assertEquals(CURRENT, restarted.pullOnce(SOURCE).status());
        assertEquals(List.of(corrected), memory.saved());
        assertEquals(List.of(new SyncEvent(PAGE_COMMITTED, SOURCE, 4, INVALID_DATA, CURRENT),
                new SyncEvent(STATUS_CHANGED, SOURCE, 4, INVALID_DATA, CURRENT)), events);
    }

    @Test
    void observedAtMayChangeAndOlderRevisionsAndDistinctKeysAreNotConflicts() throws Exception {
        var memory = new TrackingStore();
        var replay = card(FIRST.body(), FIRST.revision(), Instant.EPOCH.plusSeconds(1));
        var another = item(SOURCE, FIRST.revision());
        var sync = observe(memory, (key, cursor) -> cursor.isEmpty()
                ? more("resume", FIRST, replay, another)
                : done(replay, card("旧版", 2, Instant.EPOCH)));
        assertEquals(MORE, sync.pullOnce(SOURCE).status());
        assertEquals(CURRENT, sync.pullOnce(SOURCE).status());
        assertEquals(List.of(3, 2), memory.writes);
        assertEquals(2, memory.saved().size());
        assertTrue(memory.saved().containsAll(List.of(FIRST, another)));
        assertEquals(2, events.stream().filter(event -> event.kind() == PAGE_COMMITTED).count());
    }

    @Test
    void newerRevisionInThePageCannotHideAConflictWithPreexistingData() throws Exception {
        var memory = new TrackingStore();
        var sync = observe(memory, (key, cursor) -> cursor.isEmpty()
                ? more("resume", FIRST)
                : done(card("新修订", 4, Instant.EPOCH), CHANGED));
        assertEquals(MORE, sync.pullOnce(SOURCE).status());
        assertEquals(INVALID_DATA, sync.pullOnce(SOURCE).status());
        assertEquals(List.of(FIRST), memory.saved());
        assertEquals(List.of(1, 2, 0), memory.writes);
        assertEquals(CHECKPOINT, memory.state(SOURCE).cursor());
    }

    @Test
    void concurrentWriterAfterRollbackCannotBeOverwrittenByFailureState() throws Exception {
        var winner = new SourceState(2, Optional.of("winner"), CURRENT, Optional.of(Instant.EPOCH.plusSeconds(2)));
        var replacement = card("其他写入", 4, Instant.EPOCH.plusSeconds(2));
        var memory = new TrackingStore() {
            @Override
            public void commit(SourceKey source, SourceState next, List<RawItem> items) {
                try {
                    super.commit(source, next, items);
                } catch (RevisionConflictException conflict) {
                    super.commit(source, winner, List.of(replacement));
                    throw conflict;
                }
            }
        };
        var sync = observe(memory, (key, cursor) -> cursor.isEmpty() ? more("resume", FIRST) : done(CHANGED));
        sync.pullOnce(SOURCE);
        events.clear();
        assertThrows(ConcurrentModificationException.class, () -> sync.pullOnce(SOURCE));
        assertEquals(winner, memory.state(SOURCE));
        assertEquals(List.of(replacement), memory.saved());
        assertEquals(List.of(1, 1, 1, 0), memory.writes);
        assertTrue(events.isEmpty());
    }

    @Test
    void disablingAfterRollbackStopsFollowupWriteAndAllowsResume() throws Exception {
        Reader reader = (key, cursor) -> cursor.isEmpty() ? more("resume", FIRST) : done(CHANGED);
        try (var catalog = new PluginCatalog(List.of(reader))) {
            var memory = new TrackingStore() {
                @Override
                public void commit(SourceKey source, SourceState next, List<RawItem> items) {
                    try {
                        super.commit(source, next, items);
                    } catch (RevisionConflictException conflict) {
                        catalog.disable(reader.id());
                        throw conflict;
                    }
                }
            };
            var sync = new SyncService(catalog, memory, clock, DEMO);
            sync.subscribe(events::add);
            var before = sync.pullOnce(SOURCE);
            events.clear();
            try (var scheduler = new SyncScheduler(sync)) {
                var result = await(scheduler.start(SOURCE, LIMITS));
                assertEquals(SyncScheduler.Stop.CANCELLED, result.stop());
                assertTrue(result.lastCommit().isEmpty());
            }
            assertEquals(List.of(1, 1), memory.writes);
            assertTrue(events.isEmpty());
            assertEquals(before, memory.state(SOURCE));
            assertEquals(List.of(FIRST), memory.saved());
            var corrected = observe(memory, (source, cursor) -> {
                assertEquals(CHECKPOINT, cursor);
                return done(card("新修订", 4, Instant.EPOCH));
            });
            assertEquals(CURRENT, corrected.pullOnce(SOURCE).status());
        }
    }

    @Test
    void unconfirmedRollbackIsNeverConvertedToAnInputFailure() {
        var conflict = new RevisionConflictException();
        conflict.addSuppressed(new IllegalStateException("Rollback failure"));
        var memory = new TrackingStore() {
            @Override
            public void commit(SourceKey source, SourceState next, List<RawItem> items) {
                assertFalse(items.isEmpty());
                throw conflict;
            }
        };
        var sync = observe(memory, (key, cursor) -> done(CHANGED));
        assertSame(conflict, assertThrows(RevisionConflictException.class, () -> sync.pullOnce(SOURCE)));
        assertEquals(SourceState.initial(), memory.state(SOURCE));
        assertTrue(events.isEmpty());
    }

    @Test
    void fallbackWriteErrorsPropagateWithoutRetryOrFalseSignal() {
        for (var failure : List.of(new ConcurrentModificationException(),
                new IllegalStateException(), new RevisionConflictException())) {
            var memory = new TrackingStore() {
                @Override
                public void commit(SourceKey source, SourceState next, List<RawItem> items) {
                    writes.add(items.size());
                    if (!items.isEmpty()) {
                        throw new RevisionConflictException();
                    }
                    assertEquals(INVALID_DATA, next.status());
                    throw failure;
                }
            };
            var sync = observe(memory, (key, cursor) -> done(CHANGED));
            assertSame(failure, assertThrows(RuntimeException.class, () -> sync.pullOnce(SOURCE)));
            assertEquals(List.of(1, 0), memory.writes);
            assertEquals(SourceState.initial(), memory.state(SOURCE));
            assertTrue(events.isEmpty());
        }
    }
}
