package org.quietcampus.dingtalk;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ConsentWindowTest {
    private final SourceKey source = new SourceKey("dingtalk", "local", "course");
    private final Instant now = Instant.parse("2026-09-11T10:15:12.125Z");
    private final List<HistoryReader.Query> reads = new ArrayList<>();

    private DingTalkInput plugin(Instant at, Instant since, boolean more) {
        HistoryReader reader = q -> {
            reads.add(q);
            return new HistoryReader.Batch(source, List.of(),
                    more ? HistoryReader.Coverage.MORE : HistoryReader.Coverage.COMPLETE,
                    more ? Optional.of("next") : Optional.empty());
        };
        return new DingTalkInput(reader, Set.of(source), Clock.fixed(at, ZoneOffset.UTC),
                CampusPlugin.Origin.DEMO, since);
    }

    @Test
    void initialReadAndOverlapNeverPrecedeExplicitConsent() throws Exception {
        Instant since = now.minusSeconds(50);
        var result = plugin(now, since, false).pull(source, Optional.empty());
        plugin(now.plusSeconds(90), since, false).pull(source, result.nextCursor());
        for (var read : reads) assertEquals(Instant.parse("2026-09-11T10:14:23Z"), read.fromInclusive());
        assertEquals(Instant.parse("2026-09-11T10:15:12Z"), reads.getFirst().untilExclusive());
    }

    @Test
    void oldContinuationExpiresWithoutLeakingTheTokenIntoTheNewRange() throws Exception {
        Instant since = now.minus(Duration.ofDays(9));
        var first = plugin(now, since, true).pull(source, Optional.empty());
        plugin(now.plusSeconds(9), since, false).pull(source, first.nextCursor());
        assertEquals(Optional.of("next"), reads.getLast().pageToken());
        assertEquals(reads.getFirst().fromInclusive(), reads.getLast().fromInclusive());
        Instant restart = now.plus(Duration.ofDays(3));
        plugin(restart, since, false).pull(source, first.nextCursor());
        var last = reads.getLast();
        assertTrue(last.pageToken().isEmpty());
        assertTrue(last.fromInclusive().isAfter(restart.minus(Duration.ofDays(1))));
    }

    @Test
    void futureEnrollmentDoesNotReadDataOrAdvanceProgress() {
        assertThrows(InputFailure.class, () -> plugin(now, now.plusSeconds(1), false).pull(source, Optional.empty()));
        assertTrue(reads.isEmpty());
    }

    @Test void partialEnrollmentSecondNeedsAFullAuthorizedSecondBeforeReading() throws Exception {
        var boundary = Instant.parse("2026-09-11T10:15:13Z");
        var failure = assertThrows(InputFailure.class, () -> plugin(boundary.plusMillis(999), now, false)
                .pull(source, Optional.empty()));
        assertEquals(InputFailure.Reason.UNAVAILABLE, failure.reason());
        assertTrue(reads.isEmpty());
        plugin(boundary.plusSeconds(1), now, false).pull(source, Optional.empty());
        assertEquals(boundary, reads.getFirst().fromInclusive());
        assertEquals(boundary.plusSeconds(1), reads.getFirst().untilExclusive());
    }

    @Test void deliveryAtFrozenEndBelongsToNextScanEvenAfterInterruptionOnPageTwo() throws Exception {
        var boundary = Instant.parse("2026-09-11T10:15:12Z");
        var since = boundary.minusSeconds(60);
        var late = new HistoryReader.Message(source, "late", boundary, Optional.empty(),
                HistoryReader.Type.TEXT, "late arrival");
        var reader = (HistoryReader) q -> {
            reads.add(q);
            return switch (reads.size()) {
                case 1 -> new HistoryReader.Batch(source, List.of(), HistoryReader.Coverage.MORE, Optional.of("two"));
                case 2 -> throw new InterruptedException();
                case 4 -> new HistoryReader.Batch(source, List.of(), HistoryReader.Coverage.COMPLETE, Optional.empty());
                default -> new HistoryReader.Batch(source, List.of(late), HistoryReader.Coverage.COMPLETE, Optional.empty());
            };
        };
        var initial = new DingTalkInput(reader, Set.of(source), Clock.fixed(now, ZoneOffset.UTC),
                CampusPlugin.Origin.DEMO, since).pull(source, Optional.empty());
        assertTrue(initial.hasMore());
        assertEquals(1, reads.size());
        var resumed = new DingTalkInput(reader, Set.of(source), Clock.fixed(now.plusSeconds(10), ZoneOffset.UTC),
                CampusPlugin.Origin.DEMO, since);
        assertThrows(InterruptedException.class, () -> resumed.pull(source, initial.nextCursor()));
        assertEquals(InputFailure.Reason.INVALID_DATA, assertThrows(InputFailure.class,
                () -> resumed.pull(source, initial.nextCursor())).reason());
        var done = resumed.pull(source, initial.nextCursor());
        assertFalse(done.hasMore());
        for (var query : reads.subList(1, 4)) {
            assertEquals(boundary, query.untilExclusive());
            assertEquals(Optional.of("two"), query.pageToken());
        }
        var next = resumed.pull(source, done.nextCursor());
        assertEquals(1, next.items().size());
        assertEquals("late", next.items().getFirst().key().localId());
        assertEquals(Optional.empty(), reads.getLast().pageToken());
        assertEquals(boundary.plusSeconds(10), reads.getLast().untilExclusive());
    }
}
