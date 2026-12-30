package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.SqliteReminderStore.Ref;
import org.quietcampus.storage.SqliteReminderStore.Status;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.storage.TaskFixture.*;

class SqliteReminderStoreTest {
    @TempDir Path dir;
    private static final Duration LEASE = Duration.ofSeconds(10);
    private static final Ref REF = Ref.task(new UUID(0, 1));
    private static final Ref SOURCE = Ref.source(new SourceKey("demo", "local", "scope"));

    private Path file() {
        return dir.resolve("state.db");
    }

    private SqliteReminderStore at(Instant time) {
        return new SqliteReminderStore(file(), Clock.fixed(time, ZoneOffset.UTC));
    }

    @Test
    void concurrentClaimExpiryAndRestartProtectReceipts() throws Exception {
        var first = at(TIME);
        assertTrue(first.enqueue("k", REF, TIME));
        assertFalse(first.enqueue("k", REF, TIME));
        assertThrows(IllegalStateException.class, () -> first.enqueue("k", SOURCE, TIME));
        var other = at(TIME);
        var leases = StorageConcurrencyTest.race(() -> first.claim(LEASE), () -> other.claim(LEASE));
        assertNotEquals(leases.getFirst().isPresent(), leases.getLast().isPresent());
        var old = leases.getFirst().or(leases::getLast).orElseThrow();
        assertEquals(REF, old.ref());
        assertFalse(old.toString().contains(old.token().toString()));
        assertTrue(at(TIME.plus(LEASE).minusNanos(1)).claim(LEASE).isEmpty());
        var restarted = at(TIME.plus(LEASE));
        assertFalse(restarted.acknowledge(old));
        var fresh = restarted.claim(LEASE).orElseThrow();
        assertEquals(2, fresh.attempts());
        assertNotEquals(old.token(), fresh.token());
        assertFalse(restarted.fail(old));
        assertFalse(restarted.snooze(old, TIME.plusSeconds(50)));
        assertTrue(restarted.acknowledge(fresh));
        assertFalse(restarted.acknowledge(fresh));
        assertFalse(restarted.enqueue("k", REF, TIME));
        assertEquals(Status.ACKNOWLEDGED, at(TIME).receipt("k").orElseThrow().status());
        assertTrue(at(TIME.plusSeconds(9999)).claim(LEASE).isEmpty());
    }

    @Test
    void failureBackoffSnoozeAndCancellationSurviveReopen() {
        var queue = at(TIME);
        queue.enqueue("src", SOURCE, TIME.plusNanos(1));
        assertTrue(queue.claim(LEASE).isEmpty());
        var now = TIME.plusNanos(1);
        for (long delay : List.of(30L, 60L, 120L, 240L, 480L, 960L, 1920L, 3600L, 3600L)) {
            var current = at(now);
            var lease = current.claim(LEASE).orElseThrow();
            assertEquals(SOURCE, lease.ref());
            assertTrue(current.fail(lease));
            now = now.plusSeconds(delay);
            assertEquals(now, current.receipt("src").orElseThrow().nextAttempt().orElseThrow());
            assertTrue(at(now.minusNanos(1)).claim(LEASE).isEmpty());
        }
        var ready = at(now);
        var lease = ready.claim(LEASE).orElseThrow();
        assertTrue(ready.snooze(lease, now.plusSeconds(15)));
        assertTrue(ready.claim(LEASE).isEmpty());
        var later = at(now.plusSeconds(15));
        var next = later.claim(LEASE).orElseThrow();
        assertTrue(later.cancel("src"));
        assertFalse(later.acknowledge(next));
        assertEquals(Status.CANCELLED, later.receipt("src").orElseThrow().status());
        assertTrue(at(now.plusSeconds(30)).claim(LEASE).isEmpty());
    }

    @Test
    void scanRepairsMissedSchedulesAndRetiresCompletedTasksWithoutChangingManualEntries() {
        var tasks = new SqliteTaskRepository(dir.resolve("inbox.db"));
        tasks.save(task(1, TIME.plusSeconds(5), Task.Status.OPEN), 0);
        tasks.save(task(2, null, Task.Status.OPEN), 0);
        tasks.save(task(3, TIME.plusSeconds(6), Task.Status.NEEDS_CONFIRMATION), 0);
        tasks.save(task(4, TIME, Task.Status.CANCELLED), 0);
        var queue = at(TIME);
        var lead = Duration.ofSeconds(5);
        assertEquals(2, queue.rescan(tasks, lead));
        assertEquals(0, at(TIME).rescan(tasks, lead));
        var lease = queue.claim(LEASE).orElseThrow();
        assertEquals(REF, lease.ref());
        assertTrue(queue.claim(LEASE).isEmpty());
        queue.enqueue("manual", REF, TIME);
        tasks.save(task(1, TIME, Task.Status.COMPLETED), 1);
        assertEquals(0, queue.rescan(tasks, lead));
        assertFalse(queue.acknowledge(lease));
        assertEquals(Status.CANCELLED, queue.receipt(lease.key()).orElseThrow().status());
        assertEquals("manual", queue.claim(LEASE).orElseThrow().key());
        var later = at(TIME.plusSeconds(1));
        var waiting = later.claim(LEASE).orElseThrow();
        assertEquals(Ref.task(new UUID(0, 3)), waiting.ref());
        assertTrue(later.acknowledge(waiting));
        assertEquals(0, later.rescan(tasks, lead));
        assertTrue(later.claim(LEASE).isEmpty());
        tasks.save(task(1, TIME, Task.Status.OPEN), 2);
        assertEquals(1, later.rescan(tasks, lead));
        assertEquals(REF, later.claim(LEASE).orElseThrow().ref());
    }

    @Test
    void changedLeadOnlyReschedulesUnclaimedWork() {
        var tasks = new SqliteTaskRepository(dir.resolve("inbox.db"));
        tasks.save(task(1, TIME.plusSeconds(60), Task.Status.OPEN), 0);
        var queue = at(TIME);
        assertEquals(1, queue.rescan(tasks, Duration.ZERO));
        assertTrue(queue.claim(LEASE).isEmpty());
        assertEquals(0, queue.rescan(tasks, Duration.ofMinutes(1)));
        var lease = queue.claim(LEASE).orElseThrow();
        assertTrue(queue.snooze(lease, TIME.plusSeconds(120)));
        queue.rescan(tasks, Duration.ZERO);
        assertTrue(at(TIME.plusSeconds(60)).claim(LEASE).isEmpty());
    }

    @Test
    void failedScanRollsBackCheckpointAndAllowsRetry() throws Exception {
        var tasks = new SqliteTaskRepository(dir.resolve("inbox.db"));
        tasks.save(task(1, TIME, Task.Status.OPEN), 0);
        tasks.save(task(2, TIME, Task.Status.OPEN), 0);
        var queue = at(TIME);
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file()); var sql = db.createStatement()) {
            sql.execute("""
                    CREATE TRIGGER reject_second BEFORE INSERT ON reminders
                    WHEN (SELECT count(*) FROM reminders)>0 BEGIN SELECT RAISE(ABORT,'test'); END""");
            assertThrows(IllegalStateException.class, () -> queue.rescan(tasks, Duration.ZERO));
            assertTrue(queue.claim(LEASE).isEmpty());
            sql.execute("DROP TRIGGER reject_second");
        }
        assertEquals(2, at(TIME).rescan(tasks, Duration.ZERO));
    }
}
