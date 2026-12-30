package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.domain.Task;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.domain.Task.Status.*;
import static org.quietcampus.storage.TaskFixture.*;

class TaskPaginationTest {
    @TempDir Path dir;

    private Path file() {
        return dir.resolve("分页.db");
    }

    private SqliteTaskStore open() {
        return new SqliteTaskStore(file());
    }

    private List<Task> collect(TaskQuery query, int size) {
        var tasks = new ArrayList<Task>();
        Optional<TaskPage.Cursor> after = Optional.empty();
        do {
            var page = open().page(query, after, size);
            assertTrue(page.entries().size() <= size);
            for (var snapshot : page.entries()) {
                assertFalse(tasks.contains(snapshot.task()), "Duplicate across pages");
                tasks.add(snapshot.task());
            }
            after = page.next();
        } while (after.isPresent());
        return tasks;
    }

    @Test
    void sameDeadlineAndUndatedTiesSurviveReopenAndEvidenceDoesNotConsumePageSlots() {
        addItem(file(), FIRST, 1);
        addItem(file(), SECOND, 1);
        var store = open();
        var first = task(1, TIME, NEEDS_CONFIRMATION, SECOND, FIRST);
        var second = task(2, TIME, OPEN);
        var third = new Task(new UUID(Long.MIN_VALUE, 0), "另一项", Optional.of(TIME), OPEN,
                Task.Urgency.BRIEFING, Task.Handler.HUMAN, List.of());
        var fourth = task(4, null, CANCELLED);
        var fifth = task(5, null, COMPLETED);
        for (var task : List.of(fifth, third, fourth, second, first)) {
            store.save(task, 0);
        }
        var expected = List.of(first, second, third, fourth, fifth);
        assertEquals(expected, collect(TaskQuery.all(), 1));
        assertEquals(expected, collect(TaskQuery.all(), 2));
        var exact = store.page(TaskQuery.all(), Optional.empty(), 5);
        assertTrue(exact.next().isEmpty());
        assertEquals(5, exact.entries().size());
        assertThrows(UnsupportedOperationException.class, () -> exact.entries().clear());
        var closed = new TaskQuery(Optional.of(CANCELLED), Optional.empty(), Optional.empty());
        assertEquals(List.of(fourth), collect(closed, 2));
    }

    @Test
    void localDayIsHalfOpenDownToOneNanosecondAndFiltersStatus() {
        var zone = ZoneId.of("Asia/Shanghai");
        var day = LocalDate.of(2026, 12, 30);
        var start = day.atStartOfDay(zone).toInstant();
        var end = day.plusDays(1).atStartOfDay(zone).toInstant();
        var before = task(1, start.minusNanos(1), OPEN);
        var atStart = task(2, start, OPEN);
        var afterStart = task(3, start.plusNanos(1), OPEN);
        var closed = task(4, start, COMPLETED);
        var last = task(5, end.minusNanos(1), OPEN);
        var atEnd = task(6, end, OPEN);
        var missing = task(7, null, OPEN);
        var store = open();
        for (var task : List.of(before, atStart, afterStart, closed, last, atEnd, missing)) {
            store.save(task, 0);
        }
        var query = new TaskQuery(Optional.of(OPEN), Optional.of(start), Optional.of(end));
        assertEquals(List.of(atStart, afterStart, last), collect(query, 1));
        var from = new TaskQuery(Optional.empty(), Optional.of(end.minusNanos(1)), Optional.empty());
        assertEquals(List.of(last, atEnd), collect(from, 2));
        var until = new TaskQuery(Optional.empty(), Optional.empty(), Optional.of(start.plusNanos(1)));
        assertEquals(List.of(before, atStart, closed), collect(until, 2));
        var none = new TaskQuery(Optional.of(CANCELLED), Optional.of(start), Optional.of(end));
        assertTrue(collect(none, 5).isEmpty());
    }

    @Test
    void maximumSizePageAndManyDeadlineTiesAgreeWithInMemoryOrdering() {
        var store = open();
        var expected = new ArrayList<Task>();
        for (int id = 201; id >= 1; id--) {
            var status = Task.Status.values()[id % Task.Status.values().length];
            var due = id % 5 == 0 ? null : TIME.plusNanos(id % 3);
            var task = task(id, due, status);
            store.save(task, 0);
            expected.add(task);
        }
        expected.sort(Comparator.comparing((Task task) -> task.dueAt().orElse(null),
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(task -> task.id().toString()));
        var firstPage = store.page(TaskQuery.all(), Optional.empty(), 200);
        assertEquals(expected.subList(0, 200),
                firstPage.entries().stream().map(SqliteTaskStore.Snapshot::task).toList());
        assertTrue(firstPage.next().isPresent());
        var last = open().page(TaskQuery.all(), firstPage.next(), 200);
        assertEquals(1, last.entries().size());
        assertEquals(expected.getLast(), last.entries().getFirst().task());
        assertTrue(last.next().isEmpty());
        var pending = new TaskQuery(Optional.of(NEEDS_CONFIRMATION), Optional.of(TIME),
                Optional.of(TIME.plusNanos(2)));
        var filtered = expected.stream().filter(task -> task.status() == NEEDS_CONFIRMATION)
                .filter(task -> task.dueAt().filter(t -> t.isBefore(TIME.plusNanos(2))).isPresent()).toList();
        assertEquals(filtered, collect(pending, 7));
    }

    @Test
    void fullInstantRangeAndPreEpochFractionsSortBeforeMissingDeadlines() {
        var expected = List.of(task(8, Instant.MIN, OPEN), task(7, Instant.EPOCH.minusNanos(1), OPEN),
                task(6, Instant.EPOCH, OPEN), task(5, Instant.MAX, OPEN), task(4, null, OPEN));
        var store = open();
        for (var task : expected.reversed()) {
            store.save(task, 0);
        }
        assertEquals(expected, collect(TaskQuery.all(), 1));
    }

    @Test
    void retriesFailedWritesAndInboxChangesDoNotInvalidateCursorButActualTaskChangesDo() {
        var store = open();
        var first = task(1, TIME, OPEN);
        var second = task(2, TIME, OPEN);
        store.save(first, 0);
        store.save(second, 0);
        var all = TaskQuery.all();
        var after = store.page(all, Optional.empty(), 1).next();
        assertTrue(after.isPresent());
        open().save(first, 0);
        assertThrows(IllegalStateException.class, () -> store.save(task(2, TIME, OPEN, FIRST), 1));
        addItem(file(), FIRST, 1);
        assertEquals(second, open().page(all, after, 2).entries().getFirst().task());
        var moved = task(1, TIME.plusSeconds(1), OPEN);
        open().save(moved, 1);
        assertThrows(ConcurrentModificationException.class, () -> store.page(all, after, 1));
        assertEquals(List.of(second, moved), collect(all, 1));
    }

    @Test
    void rejectsOtherQueriesDatabasesAndInvalidBounds() {
        var store = open();
        store.save(task(1, TIME, OPEN), 0);
        store.save(task(2, TIME, OPEN), 0);
        var all = TaskQuery.all();
        var after = store.page(all, Optional.empty(), 1).next();
        var other = new SqliteTaskStore(dir.resolve("其他.db"));
        assertThrows(ConcurrentModificationException.class, () -> other.page(all, after, 1));
        var restricted = new TaskQuery(Optional.of(OPEN), Optional.empty(), Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> store.page(restricted, after, 1));
        assertThrows(IllegalArgumentException.class, () -> store.page(all, Optional.empty(), 0));
        assertThrows(IllegalArgumentException.class, () -> store.page(all, Optional.empty(), 201));
        assertThrows(IllegalArgumentException.class,
                () -> new TaskQuery(Optional.empty(), Optional.of(TIME), Optional.of(TIME)));
        assertThrows(IllegalArgumentException.class,
                () -> new TaskQuery(Optional.empty(), Optional.of(TIME), Optional.of(Instant.EPOCH)));
    }

    @Test
    void keysetSelectionUsesMatchingIndexesWithoutSortingAllTasks() throws SQLException {
        var store = open();
        store.save(task(1, TIME, OPEN), 0);
        store.save(task(2, TIME, OPEN), 0);
        assertIndexed(TaskQuery.all(), "tasks_by_due");
        assertIndexed(new TaskQuery(Optional.of(OPEN), Optional.of(Instant.EPOCH), Optional.of(Instant.MAX)),
                "tasks_by_status_due");
    }

    private void assertIndexed(TaskQuery query, String index) throws SQLException {
        var after = open().page(query, Optional.empty(), 1).next();
        assertTrue(after.isPresent());
        var selection = TaskPagination.select(query, after, 1);
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file());
             var explain = connection.prepareStatement("EXPLAIN QUERY PLAN " + selection.sql())) {
            selection.bind(explain);
            try (var rows = explain.executeQuery()) {
                var plan = new ArrayList<String>();
                while (rows.next()) {
                    plan.add(rows.getString("detail"));
                }
                assertTrue(plan.stream().anyMatch(line -> line.contains("SEARCH") && line.contains(index)),
                        plan::toString);
                assertFalse(plan.stream().anyMatch(line -> line.contains("TEMP B-TREE")), plan::toString);
            }
        }
    }
}
