package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.TaskStore;
import org.quietcampus.core.TaskStore.Query;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.domain.Task.Status.*;
import static org.quietcampus.storage.TaskFixture.*;

class SqliteTaskRepositoryTest {
    @TempDir Path dir;

    private Path file() {
        return dir.resolve("仓储联调.db");
    }

    private TaskStore open() {
        return new SqliteTaskRepository(file());
    }

    @Test
    void newAndExistingStoresShareVersionsRetriesAndConflictsAcrossReopen() {
        var old = new SqliteTaskStore(file());
        var original = task(1, TIME, OPEN);
        assertTrue(open().find(original.id()).isEmpty());
        var created = open().save(original, 0);
        assertEquals(1, created.version());
        assertEquals(created, open().save(original, 0));
        assertEquals(original, old.find(original.id()).orElseThrow().task());

        var edited = task(1, TIME, COMPLETED);
        var saved = old.save(edited, created.version());
        assertEquals(new TaskStore.Snapshot(edited, saved.version()), open().find(edited.id()).orElseThrow());
        var cancelled = task(1, null, CANCELLED);
        assertThrows(ConcurrentModificationException.class, () -> open().save(cancelled, created.version()));
        var updated = open().save(cancelled, saved.version());
        assertEquals(3, updated.version());
        assertEquals(updated, open().find(original.id()).orElseThrow());
    }

    @Test
    void statusAndHalfOpenDeadlineBoundsSurviveContinuationWithDifferentPageSize() {
        var store = open();
        var first = task(1, TIME, OPEN);
        var second = task(2, TIME, OPEN);
        var third = task(3, TIME.plusNanos(1), OPEN);
        for (var task : List.of(third, second, first, task(4, TIME, COMPLETED), task(5, null, OPEN),
                task(6, TIME.minusNanos(1), OPEN), task(7, TIME.plusNanos(2), OPEN))) {
            store.save(task, 0);
        }
        var query = new Query(Optional.of(OPEN), Optional.of(TIME), Optional.of(TIME.plusNanos(2)));
        var page = store.page(query, Optional.empty(), 1);
        assertEquals(List.of(new TaskStore.Snapshot(first, 1)), page.entries());
        assertTrue(page.next().isPresent());
        var remaining = new SqliteTaskRepository(dir.resolve(".").resolve(file().getFileName()))
                .page(query, page.next(), 2);
        assertEquals(List.of(second, third), remaining.entries().stream().map(TaskStore.Snapshot::task).toList());
        assertTrue(remaining.next().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> remaining.entries().clear());
        assertThrows(IllegalArgumentException.class, () -> store.page(Query.all(), page.next(), 1));
        assertThrows(IllegalArgumentException.class, () -> store.page(query, Optional.empty(), 201));
    }

    @Test
    void cursorIsOpaqueAndForeignImplementationCannotInjectItsOwnRepresentation() {
        var store = open();
        var first = task(1, TIME, OPEN);
        store.save(first, 0);
        store.save(task(2, TIME, OPEN), 0);
        var page = store.page(Query.all(), Optional.empty(), 1);
        var cursor = page.next().orElseThrow();
        assertEquals("TaskCursor[opaque]", cursor.toString());
        for (var text : List.of(cursor.toString(), page.toString(), page.entries().getFirst().toString())) {
            assertFalse(text.contains(file().toString()));
            assertFalse(text.contains(first.title()));
            assertFalse(text.contains(first.id().toString()));
            assertFalse(text.contains(TIME.toString()));
        }
        TaskStore.Cursor foreign = new TaskStore.Cursor() {
            @Override
            public String toString() {
                throw new AssertionError("Foreign cursor must not be rendered");
            }
        };
        assertThrows(IllegalArgumentException.class, () -> store.page(Query.all(), Optional.of(foreign), 1));
    }

    @Test
    void independentAndCopiedDatabasesBothRejectAnotherFilesCursor() throws IOException {
        var store = open();
        var first = task(1, TIME, OPEN);
        store.save(first, 0);
        store.save(task(2, null, OPEN), 0);
        var next = store.page(Query.all(), Optional.empty(), 1).next();
        assertTrue(next.isPresent());
        TaskStore separate = new SqliteTaskRepository(dir.resolve("独立.db"));
        assertTrue(separate.find(first.id()).isEmpty());
        assertThrows(ConcurrentModificationException.class, () -> separate.page(Query.all(), next, 1));

        // 同一份临时库的副本包含完全相同的目录标记，仍应按库路径隔离。
        var copiedFile = Files.copy(file(), dir.resolve("副本.db"));
        TaskStore copied = new SqliteTaskRepository(copiedFile);
        assertEquals(first, copied.find(first.id()).orElseThrow().task());
        assertThrows(ConcurrentModificationException.class, () -> copied.page(Query.all(), next, 1));
        copied.save(task(1, TIME, CANCELLED), 1);
        assertEquals(first, store.find(first.id()).orElseThrow().task());
    }

    @Test
    void failedEvidenceWriteAndReplayKeepCursorValidWhileRealEditInvalidatesIt() {
        addItem(file(), FIRST, 1);
        var original = task(1, TIME, NEEDS_CONFIRMATION, FIRST);
        var store = open();
        store.save(original, 0);
        var nextTask = task(2, null, OPEN);
        store.save(nextTask, 0);
        var after = store.page(Query.all(), Optional.empty(), 1).next();
        var invalid = task(1, TIME, OPEN, FIRST, SECOND);
        assertThrows(IllegalStateException.class, () -> store.save(invalid, 1));
        assertEquals(1, store.save(original, 0).version());
        assertEquals(original, open().find(original.id()).orElseThrow().task());
        assertEquals(nextTask, open().page(Query.all(), after, 1).entries().getFirst().task());
        open().save(task(1, TIME, COMPLETED, FIRST), 1);
        assertThrows(ConcurrentModificationException.class, () -> store.page(Query.all(), after, 1));
    }
}
