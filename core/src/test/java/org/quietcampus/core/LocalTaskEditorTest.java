package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.domain.Task;

import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.domain.Task.Status.*;

class LocalTaskEditorTest extends RuleFixture {
    private final MemoryTasks tasks = new MemoryTasks();
    private final UUID id = UUID.randomUUID();
    private final LocalTaskEditor editor = new LocalTaskEditor(tasks);

    @Test
    void createEditCancelRetryAndReminderIntegration() {
        var original = editor.create(id, "  资料整理  ", Optional.empty());
        assertEquals("资料整理", original.task().title());
        assertEquals(Task.Handler.HUMAN, original.task().handler());
        assertEquals(OPEN, original.task().status());
        assertTrue(original.task().evidence().isEmpty());
        assertEquals(original, editor.create(id, "资料整理", Optional.empty()));
        assertThrows(ConcurrentModificationException.class, () -> editor.create(id, "其他", Optional.empty()));
        var due = Optional.of(NOW.plusSeconds(30));
        var update = editor.edit(original, "归档", due);
        assertEquals(update, editor.edit(original, "归档", due));
        assertEquals(update, editor.edit(update, "归档", due));
        assertEquals(List.of(update), new ReminderPlanner(CLOCK).plan(tasks, true).urgent());
        var cancelled = editor.cancel(update);
        assertEquals(cancelled, editor.cancel(update));
        assertEquals(CANCELLED, cancelled.task().status());
        assertEquals(due, cancelled.task().dueAt());
        assertEquals("归档", cancelled.task().title());
        assertThrows(IllegalArgumentException.class, () -> editor.edit(cancelled, "重写", due));
        assertTrue(new ReminderPlanner(CLOCK).plan(tasks, false).urgent().isEmpty());
        assertEquals(3, tasks.saves);
    }

    @Test
    void cannotEditPlatformEvidenceEvenWithForgedOrConflictingSnapshot() {
        var processor = new TaskProcessor(tasks, RULES);
        var item = work(A, 1, "作业", NOW.plusSeconds(1800));
        var platform = processor.process(item, EMPTY).saved().orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> editor.cancel(platform));
        assertThrows(IllegalArgumentException.class, () -> editor.edit(platform, "替换", Optional.empty()));
        var task = platform.task();
        var forged = new TaskStore.Snapshot(new Task(task.id(), task.title(), task.dueAt(), task.status(),
                task.urgency(), task.handler(), List.of()), platform.version());
        assertThrows(ConcurrentModificationException.class, () -> editor.cancel(forged));
        assertThrows(ConcurrentModificationException.class,
                () -> editor.create(task.id(), "碰撞", Optional.empty()));
        var manual = editor.create(id, "作业", task.dueAt());
        assertEquals(platform, processor.process(item, EMPTY).saved().orElseThrow());
        assertEquals(manual, tasks.find(id).orElseThrow());
    }

    @Test
    void concurrentEditorAndOlderReplaysNeverOverwriteNewerDecisions() {
        var first = editor.create(id, "甲", Optional.empty());
        tasks.beforeSave = () -> {
            tasks.beforeSave = () -> {};
            editor.edit(first, "乙", Optional.empty());
        };
        assertThrows(ConcurrentModificationException.class, () -> editor.cancel(first));
        var second = tasks.find(id).orElseThrow();
        assertEquals("乙", second.task().title());
        var third = editor.edit(second, "丙", Optional.empty());
        var last = editor.edit(third, "乙", Optional.empty());
        assertThrows(ConcurrentModificationException.class, () -> editor.edit(first, "乙", Optional.empty()));
        assertEquals(last, tasks.find(id).orElseThrow());
    }

    @Test
    void lostAcknowledgmentCanBeRetriedWithOriginalConfirmation() {
        tasks.afterSave = () -> { throw new IllegalStateException("lost"); };
        assertThrows(IllegalStateException.class, () -> editor.create(id, "甲", Optional.empty()));
        var original = editor.create(id, "甲", Optional.empty());
        assertThrows(IllegalStateException.class, () -> editor.edit(original, "乙", Optional.empty()));
        var edit = editor.edit(original, "乙", Optional.empty());
        assertThrows(IllegalStateException.class, () -> editor.cancel(edit));
        assertEquals(3, editor.cancel(edit).version());
        assertEquals(3, tasks.saves);
    }

    @Test
    void completionIsPreservedAndInvalidLabelsNeverWrite() {
        assertThrows(IllegalArgumentException.class, () -> editor.create(id, "  ", Optional.empty()));
        var first = editor.create(id, "任务", Optional.of(NOW));
        new LocalTaskActions(tasks).setStatus(first.task(), COMPLETED);
        var done = tasks.find(id).orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> editor.edit(done, "\t", Optional.empty()));
        var corrected = editor.edit(done, "手动更新", Optional.empty());
        assertEquals(COMPLETED, corrected.task().status());
        assertTrue(corrected.task().dueAt().isEmpty());
        assertThrows(ConcurrentModificationException.class, () -> editor.cancel(first));
        tasks.tasks.clear();
        assertThrows(ConcurrentModificationException.class, () -> editor.cancel(corrected));
    }
}
