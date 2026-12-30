package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.domain.Task.Status.*;
import static org.quietcampus.storage.TaskFixture.*;

class SqliteTaskStoreTest {
    @TempDir Path dir;

    private Path file() {
        return dir.resolve("任务.db");
    }

    private SqliteTaskStore open() {
        return new SqliteTaskStore(file());
    }

    @Test
    void manualTaskWithoutDeadlineCanBeCompletedAndCancelled() {
        var store = open();
        var manual = task(1, null, OPEN);
        assertTrue(store.find(manual.id()).isEmpty());
        var first = store.save(manual, 0);
        assertEquals(1, first.version());
        assertEquals(manual, open().find(manual.id()).orElseThrow().task());
        var done = task(1, TIME, COMPLETED);
        var updated = open().save(done, first.version());
        assertEquals(2, updated.version());
        assertEquals(done, open().find(manual.id()).orElseThrow().task());
        var cancelled = task(1, null, CANCELLED);
        store.save(cancelled, updated.version());
        assertEquals(cancelled, open().find(manual.id()).orElseThrow().task());
    }

    @Test
    void orderedEvidenceRetainsFullIdentityAndIsIndependentOfSourceProgress() {
        addItem(file(), FIRST, 1);
        addItem(file(), SECOND, 1);
        var candidate = task(2, TIME, NEEDS_CONFIRMATION);
        var withEvidence = new Task(candidate.id(), candidate.title(), candidate.dueAt(), candidate.status(),
                Task.Urgency.URGENT, Task.Handler.AGENT_CANDIDATE, List.of(SECOND, FIRST));
        var created = open().save(withEvidence, 0);
        addItem(file(), FIRST, 2);
        assertEquals(withEvidence, open().find(candidate.id()).orElseThrow().task());
        var done = task(2, TIME, COMPLETED, FIRST);
        open().save(done, created.version());
        assertEquals(done, open().find(candidate.id()).orElseThrow().task());
        var item = new SqliteInboxStore(file()).items(FIRST.source()).getFirst();
        assertEquals(2, item.revision());
        assertEquals(RawItem.Progress.UNKNOWN, item.progress());
        var manual = task(2, null, OPEN);
        open().save(manual, 2);
        assertEquals(manual, open().find(candidate.id()).orElseThrow().task());
    }

    @Test
    void missingEvidenceAfterFirstInsertRestoresPreviousTaskVersionAndEvidence() {
        addItem(file(), FIRST, 1);
        addItem(file(), SECOND, 1);
        var original = open().save(task(3, TIME, OPEN, SECOND), 0);
        var missing = new ItemKey(new SourceKey("demo", "b", "另一范围"), SECOND.localId());
        var edited = task(3, null, CANCELLED, FIRST, missing);
        assertThrows(IllegalStateException.class, () -> open().save(edited, 1));
        assertEquals(Optional.of(original), open().find(edited.id()));
        var invalid = task(4, TIME, OPEN, missing);
        assertThrows(IllegalStateException.class, () -> open().save(invalid, 0));
        assertTrue(open().find(invalid.id()).isEmpty());
        addItem(file(), missing, 1);
        open().save(edited, 1);
        assertEquals(edited, open().find(edited.id()).orElseThrow().task());
    }

    @Test
    void ignoredEvidenceWriteCannotBeReportedAsSuccessful() throws SQLException {
        addItem(file(), FIRST, 1);
        addItem(file(), SECOND, 1);
        var store = open();
        var original = store.save(task(1, TIME, OPEN, SECOND), 0);
        var revised = task(1, TIME, NEEDS_CONFIRMATION, FIRST, SECOND);
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file());
             var sql = connection.createStatement()) {
            sql.execute("""
                    CREATE TRIGGER skip_evidence BEFORE INSERT ON task_evidence WHEN NEW.position=1
                    BEGIN SELECT RAISE(IGNORE); END""");
            assertThrows(IllegalStateException.class, () -> store.save(revised, 1));
            assertEquals(original, open().find(revised.id()).orElseThrow());
            sql.execute("DROP TRIGGER skip_evidence");
        }
        store.save(revised, 1);
        assertEquals(revised, open().find(revised.id()).orElseThrow().task());
    }

    @Test
    void ignoredTaskEditOrEvidenceRemovalLeavesTheWholePreviousSnapshot() throws SQLException {
        addItem(file(), FIRST, 1);
        var store = open();
        var original = store.save(task(1, TIME, OPEN, FIRST), 0);
        var revised = task(1, TIME, CANCELLED);
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file());
             var sql = connection.createStatement()) {
            sql.execute("CREATE TRIGGER skip_edit BEFORE UPDATE ON tasks BEGIN SELECT RAISE(IGNORE); END");
            assertThrows(IllegalStateException.class, () -> store.save(revised, 1));
            assertEquals(original, open().find(revised.id()).orElseThrow());
            sql.execute("DROP TRIGGER skip_edit");
            sql.execute("CREATE TRIGGER skip_removal BEFORE DELETE ON task_evidence BEGIN SELECT RAISE(IGNORE); END");
            assertThrows(IllegalStateException.class, () -> store.save(revised, 1));
            assertEquals(original, open().find(revised.id()).orElseThrow());
        }
    }

    @Test
    void replayIsIdempotentButStaleChangesCannotOverwriteAnotherEdit() {
        addItem(file(), FIRST, 1);
        var store = open();
        var first = task(5, TIME, OPEN, FIRST);
        var created = store.save(first, 0);
        assertEquals(created, open().save(first, 0));
        assertEquals(created, store.save(first, 1));
        var revised = task(5, TIME, COMPLETED, FIRST);
        var updated = open().save(revised, 1);
        assertEquals(updated, store.save(revised, 1));
        assertThrows(ConcurrentModificationException.class, () -> store.save(first, 1));
        assertThrows(ConcurrentModificationException.class, () -> store.save(first, 3));
        assertThrows(ConcurrentModificationException.class, () -> store.save(task(6, TIME, OPEN), 1));
        assertThrows(IllegalArgumentException.class, () -> store.save(revised, -1));
        assertEquals(updated, open().find(first.id()).orElseThrow());
    }

    @Test
    void sameTitleAndEvidenceCanBelongToDistinctLocalTasksAndFiles() {
        addItem(file(), FIRST, 1);
        var first = task(7, TIME, OPEN, FIRST);
        var second = task(8, TIME, OPEN, FIRST);
        open().save(first, 0);
        open().save(second, 0);
        var other = new SqliteTaskStore(dir.resolve("独立.db"));
        assertTrue(other.find(first.id()).isEmpty());
        assertThrows(IllegalStateException.class, () -> other.save(first, 0));
        assertEquals(first, open().find(first.id()).orElseThrow().task());
        assertEquals(second, open().find(second.id()).orElseThrow().task());
    }
}
