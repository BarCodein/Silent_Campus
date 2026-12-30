package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class ProjectionTest extends RuleFixture {
    private final ReplayMeasurement.CountingTasks tasks = new ReplayMeasurement.CountingTasks();
    private final TaskProcessor processor = new TaskProcessor(tasks, RULES);

    @Test
    void restartProjectionAgreesOnAllMessagesWithNoPerTaskReadsOrWrites() {
        var run = new ReplayMeasurement(1200);
        var process = run.measure(false);
        var project = run.measure(true);
        assertEquals(900, process.reads());
        assertEquals(0, project.reads());
        assertEquals(1200, project.decisions());
        assertEquals(0, project.writes());
    }

    @Test
    void projectionValidatesPayloadAndMappingBeforeFastReturnAndStillProcessesNewRevisions() {
        var item = work(A, 1, "作业", NOW.plusSeconds(60));
        processor.project(item, EMPTY);
        String initial = processor.exportState();
        var restored = new TaskProcessor(tasks, RULES, initial);
        tasks.reads = 0;
        assertEquals(RULES.evaluate(item, EMPTY), restored.project(item, EMPTY));
        assertThrows(RevisionConflictException.class, () -> restored.project(work(A, 1, "不同内容", null), EMPTY));
        assertThrows(ConcurrentModificationException.class, () -> restored.project(item, TEACHER));
        assertEquals(0, tasks.reads);
        assertSame(initial, restored.exportState());
        var updated = work(A, 2, "变更", NOW.plusSeconds(3600));
        restored.project(updated, EMPTY);
        assertNotEquals(initial, restored.exportState());
        assertEquals(2, tasks.saves);
        assertEquals("变更", tasks.tasks.values().iterator().next().task().title());
    }

    @Test
    void fullProcessStillChecksForExternalEditsWhileProjectionDoesNotClaimToReadTaskStatus() {
        var item = work(A, 1, "作业", NOW.plusSeconds(60));
        var original = processor.process(item, EMPTY).saved().orElseThrow().task();
        tasks.save(new Task(original.id(), "人工修改", original.dueAt(), original.status(),
                original.urgency(), original.handler(), original.evidence()), 1);
        assertEquals(RULES.evaluate(item, EMPTY), processor.project(item, EMPTY));
        assertThrows(ConcurrentModificationException.class, () -> processor.process(item, EMPTY));
    }

    @Test
    void checkpointCacheInvalidatesOnEveryKindOfStateChange() {
        var empty = processor.exportState();
        var item = work(A, 1, "作业", NOW.plusSeconds(60));
        processor.suppressHistory(List.of(item));
        var quiet = processor.exportState();
        assertNotEquals(empty, quiet);
        processor.suppressHistory(List.of(item));
        assertSame(quiet, processor.exportState());
        var cancellation = new RawItem(A, 2, RawItem.Kind.MESSAGE, "作业", "作业已取消", NOW,
                Optional.empty(), RawItem.Progress.UNKNOWN);
        processor.project(cancellation, TEACHER);
        var inactive = processor.exportState();
        assertNotEquals(quiet, inactive);
        processor.project(work(A, 3, "重新发布", NOW.plusSeconds(60)), TEACHER);
        var active = processor.exportState();
        assertNotEquals(inactive, active);
        processor.project(work(B, 1, "作业", NOW.plusSeconds(120)), TEACHER);
        var pending = processor.exportState();
        assertNotEquals(active, pending);
        var current = tasks.tasks.values().iterator().next();
        processor.resolve(current, Optional.empty());
        assertNotEquals(pending, processor.exportState());
    }
}
