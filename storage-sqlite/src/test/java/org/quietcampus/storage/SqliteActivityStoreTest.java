package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ConcurrentModificationException;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SqliteActivityStoreTest {
    @TempDir Path dir;
    private static final LocalDate DAY = LocalDate.of(2026, 3, 8);
    private static final ZoneId ZONE = ZoneId.of("America/New_York");

    private SqliteActivityStore open() {
        return new SqliteActivityStore(dir.resolve("activity.db"));
    }

    @Test
    void splitsElapsedTimeAtRealMidnightAndMergesOverlaps() {
        var first = DAY.atStartOfDay(ZONE).toInstant();
        var last = DAY.plusDays(1).atStartOfDay(ZONE).toInstant();
        var store = open();
        store.recordSession(new UUID(0, 1), first.minusNanos(1), last);
        store.recordSession(new UUID(0, 2), first, first.plusSeconds(10));
        store.recordUsage(new UUID(0, 3), "editor", first.minusSeconds(10), first.plusSeconds(10));
        store.recordUsage(new UUID(0, 4), "editor", first, first.plusSeconds(20));
        var days = open().daily(DAY.minusDays(1), DAY.plusDays(2), ZONE);
        assertEquals(Duration.ofNanos(1), days.getFirst().focus());
        assertEquals(Duration.ofHours(23), days.get(1).focus());
        assertEquals(Map.of("editor", Duration.ofSeconds(20)), days.get(1).usage());
        assertEquals(Duration.ZERO, days.getLast().focus());
        assertTrue(days.getLast().usage().isEmpty());
        assertTrue(store.sessions(last, last.plusSeconds(1)).isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> days.get(1).usage().clear());
    }

    @Test
    void cutoffTrimsBothKindsAndDelayedReplayDoesNotRestorePurgedHistory() {
        var start = DAY.atStartOfDay(ZONE).toInstant();
        var end = start.plusSeconds(40);
        var cutoff = start.plusSeconds(20);
        var store = open();
        var id = new UUID(0, 1);
        assertTrue(store.recordSession(id, start, end));
        assertFalse(open().recordSession(id, start, end));
        assertThrows(ConcurrentModificationException.class, () -> store.recordUsage(id, "editor", start, end));
        store.recordUsage(new UUID(0, 2), "editor", start, cutoff);
        store.recordUsage(new UUID(0, 3), "reader", start, end);
        assertEquals(3, store.purgeBefore(cutoff));
        assertEquals(0, open().purgeBefore(start));
        assertFalse(open().recordSession(id, start, end));
        assertFalse(store.recordUsage(new UUID(0, 4), "other", start, cutoff));
        assertEquals(cutoff, open().sessions(start, end).getFirst().start());
        var day = store.daily(DAY, DAY.plusDays(1), ZONE).getFirst();
        assertEquals(Duration.ofSeconds(20), day.focus());
        assertEquals(Map.of("reader", Duration.ofSeconds(20)), day.usage());
    }

    @Test
    void rejectsTitlesPathsAndEmptyIntervals() {
        var now = TaskFixture.TIME;
        var id = new UUID(0, 1);
        var store = open();
        assertThrows(IllegalArgumentException.class, () -> store.recordSession(id, now, now));
        assertThrows(IllegalArgumentException.class, () -> store.recordUsage(id, "C:/path", now, now.plusSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> store.recordUsage(id, "窗口标题", now, now.plusSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> store.daily(DAY, DAY.plusDays(367), ZONE));
    }
}
