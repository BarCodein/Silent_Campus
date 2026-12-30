package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.LocalTaskActions;
import org.quietcampus.core.TaskStore;
import org.quietcampus.domain.Task;

import java.nio.file.Path;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.domain.Task.Status.*;
import static org.quietcampus.storage.TaskFixture.*;

class LocalTaskActionsSqliteTest {
    @TempDir Path dir;

    private Path file() {
        return dir.resolve("状态切换.db");
    }

    private TaskStore open() {
        return new SqliteTaskRepository(file());
    }

    private Task createWithEvidence() {
        addItem(file(), FIRST, 1);
        addItem(file(), SECOND, 1);
        var task = task(1, TIME, OPEN, SECOND, FIRST);
        var original = new Task(task.id(), task.title(), task.dueAt(), OPEN,
                Task.Urgency.URGENT, Task.Handler.AGENT_CANDIDATE, task.evidence());
        return open().save(original, 0).task();
    }

    @Test
    void completeReplayAndReopenOnlyChangeLocalStatusAndVersion() {
        var original = createWithEvidence();
        var inbox = new SqliteInboxStore(file());
        var before = inbox.state(FIRST.source());
        var items = inbox.items(FIRST.source());
        var displayed = open().page(TaskStore.Query.all(), Optional.empty(), 10).entries().getFirst().task();
        var expected = new Task(original.id(), original.title(), original.dueAt(), COMPLETED,
                original.urgency(), original.handler(), List.of(SECOND, FIRST));
        assertEquals(expected, new LocalTaskActions(open()).setStatus(displayed, COMPLETED));
        assertEquals(expected, new LocalTaskActions(open()).setStatus(displayed, COMPLETED));
        assertEquals(new TaskStore.Snapshot(expected, 2), open().find(original.id()).orElseThrow());
        var completed = new TaskStore.Query(Optional.of(COMPLETED), Optional.empty(), Optional.empty());
        var page = open().page(completed, Optional.empty(), 1);
        assertEquals(List.of(new TaskStore.Snapshot(expected, 2)), page.entries());

        assertEquals(original, new LocalTaskActions(open()).setStatus(expected, OPEN));
        assertEquals(new TaskStore.Snapshot(original, 3), open().find(original.id()).orElseThrow());
        assertTrue(open().page(completed, Optional.empty(), 1).entries().isEmpty());
        assertEquals(before, inbox.state(FIRST.source()));
        assertEquals(items, inbox.items(FIRST.source()));
    }

    @Test
    void competingWindowsCompletingSameManualTaskAdvanceVersionOnce() throws Exception {
        var original = task(2, null, OPEN);
        open().save(original, 0);
        var left = new LocalTaskActions(open());
        var right = new LocalTaskActions(open());
        var results = StorageConcurrencyTest.race(() -> left.setStatus(original, COMPLETED),
                () -> right.setStatus(original, COMPLETED));
        var expected = task(2, null, COMPLETED);
        assertEquals(List.of(expected, expected), results);
        assertEquals(new TaskStore.Snapshot(expected, 2), open().find(original.id()).orElseThrow());
    }

    @Test
    void competingEvidenceChangeAndCompletionDoNotMergeStaleSnapshots() throws Exception {
        var original = createWithEvidence();
        var actions = new LocalTaskActions(open());
        var editor = open();
        var edited = new Task(original.id(), original.title(), original.dueAt(), OPEN,
                original.urgency(), original.handler(), List.of(FIRST, SECOND));
        var completed = new Task(original.id(), original.title(), original.dueAt(), COMPLETED,
                original.urgency(), original.handler(), original.evidence());
        var results = StorageConcurrencyTest.race(
                () -> attempt(() -> actions.setStatus(original, COMPLETED)),
                () -> attempt(() -> editor.save(edited, 1).task()));
        assertNotEquals(results.getFirst().isPresent(), results.getLast().isPresent());
        var winner = results.getFirst().isPresent() ? completed : edited;
        assertEquals(winner, results.getFirst().or(results::getLast).orElseThrow());
        assertEquals(new TaskStore.Snapshot(winner, 2), open().find(original.id()).orElseThrow());
    }

    private static Optional<Task> attempt(Supplier<Task> write) {
        try {
            return Optional.of(write.get());
        } catch (ConcurrentModificationException conflict) {
            return Optional.empty();
        }
    }

    @Test
    void sameTargetButDifferentEvidenceIsNotTreatedAsSuccessfulReplay() {
        var original = createWithEvidence();
        var changed = new Task(original.id(), original.title(), original.dueAt(), COMPLETED,
                original.urgency(), original.handler(), List.of(FIRST));
        var saved = open().save(changed, 1);
        var actions = new LocalTaskActions(open());
        assertThrows(ConcurrentModificationException.class, () -> actions.setStatus(original, COMPLETED));
        assertEquals(saved, open().find(original.id()).orElseThrow());
    }

    @Test
    void confirmationCancellationAndMissingTasksAreNeverSilentlyCompleted() {
        var actions = new LocalTaskActions(open());
        for (var status : List.of(NEEDS_CONFIRMATION, CANCELLED)) {
            var locked = task(status.ordinal(), TIME, status);
            var saved = open().save(locked, 0);
            assertThrows(IllegalArgumentException.class, () -> actions.setStatus(locked, COMPLETED));
            assertEquals(saved, open().find(locked.id()).orElseThrow());
        }
        var absent = task(9, null, OPEN);
        assertThrows(ConcurrentModificationException.class, () -> actions.setStatus(absent, COMPLETED));
        assertTrue(open().find(absent.id()).isEmpty());
    }
}
