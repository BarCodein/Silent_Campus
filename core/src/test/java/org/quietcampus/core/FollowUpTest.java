package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FollowUpTest extends RuleFixture {
    final MemoryTasks tasks = new MemoryTasks();
    final TaskProcessor processor = new TaskProcessor(tasks, RULES);
    final RawItem item = message("合成资料位置");
    final Optional<java.time.Instant> due = Optional.of(NOW.plusSeconds(600));

    @Test
    void manualFollowUpSupportsRetriesAndEditsWithoutLosingEvidence() {
        assertTrue(processor.process(item, EMPTY).saved().isEmpty());
        var created = processor.followUp(item, EMPTY, "  归档  ", due);
        assertTrue(created.created());
        assertTrue(created.editable());
        var first = created.snapshot();
        assertEquals(List.of(A), first.task().evidence());
        assertEquals(Task.Handler.HUMAN, first.task().handler());
        assertEquals("归档", first.task().title());
        var retry = processor.followUp(item, EMPTY, "另一个标题", Optional.empty());
        assertFalse(retry.created());
        assertEquals(first, retry.snapshot());
        var edit = processor.editFollowUp(first, "整理", Optional.empty());
        assertEquals(edit, processor.editFollowUp(first, "整理", Optional.empty()));
        assertTrue(edit.task().dueAt().isEmpty());
        assertEquals(List.of(A), edit.task().evidence());
        assertEquals(2, tasks.saves);
        assertThrows(ConcurrentModificationException.class, () -> processor.editFollowUp(first, "失效", due));
        assertThrows(IllegalArgumentException.class, () -> new LocalTaskEditor(tasks).edit(edit, "替换", due));
    }

    @Test
    void existingAutoTaskIsReturnedWithoutTakingOwnershipOrChangingIt() {
        var automatic = work(A, 1, "作业", NOW);
        var first = processor.process(automatic, TEACHER).saved().orElseThrow();
        var previous = processor.exportState();
        var found = processor.followUp(automatic, TEACHER, "手工", due);
        assertEquals(first, found.snapshot());
        assertFalse(found.created());
        assertFalse(found.editable());
        assertFalse(processor.isFollowUp(first.task()));
        assertThrows(IllegalArgumentException.class, () -> processor.editFollowUp(first, "强行编辑", due));
        assertEquals(previous, processor.exportState());
        assertEquals(1, tasks.saves);
        assertThrows(ConcurrentModificationException.class,
                () -> processor.followUp(work(B, 1, "other", NOW), TEACHER, "其他", due));
    }

    @Test
    void higherRevisionCannotStealTitleDeadlineOrCompletionAfterRestart() {
        var manual = processor.followUp(item, EMPTY, "人工核对", due).snapshot();
        var done = new LocalTaskActions(tasks).setStatus(manual.task(), Task.Status.COMPLETED);
        var resumed = new TaskProcessor(tasks, RULES, processor.exportState());
        assertTrue(resumed.isFollowUp(done));
        var automated = work(A, 2, "重新分类为自动任务", NOW.plusSeconds(1));
        var result = resumed.process(automated, EMPTY);
        assertEquals(done, result.saved().orElseThrow().task());
        assertFalse(result.changed());
        assertEquals(1, tasks.tasks.size());
        assertThrows(ConcurrentModificationException.class, () -> resumed.followUp(item, EMPTY, "过时", due));
        var next = new TaskProcessor(tasks, RULES, resumed.exportState());
        var edit = next.editFollowUp(result.saved().get(), "完成后更正", Optional.empty());
        assertEquals(Task.Status.COMPLETED, edit.task().status());
        assertEquals(List.of(A), edit.task().evidence());
        assertEquals(edit, next.process(automated, EMPTY).saved().orElseThrow());
        assertTrue(next.followUp(automated, EMPTY, "重试", due).editable());
    }

    @Test
    void simultaneousMessagesCannotTakeOverEvidenceOrAnotherAccount() {
        var first = processor.followUp(item, TEACHER, "自主跟进", due).snapshot();
        assertThrows(ConcurrentModificationException.class,
                () -> processor.process(work(B, 1, "其他来源", NOW), TEACHER));
        var foreign = new ItemKey(new SourceKey("offline", "other", FIRST.scope()), A.localId());
        var another = new RawItem(foreign, 1, item.kind(), item.title(), item.body(), NOW,
                item.dueAt(), item.progress());
        var second = processor.followUp(another, EMPTY, "自主跟进", due).snapshot();
        assertNotEquals(first.task().id(), second.task().id());
        assertEquals(List.of(foreign), second.task().evidence());
        var plain = new LocalTaskEditor(tasks).create(UUID.randomUUID(), "手工", due);
        assertThrows(IllegalArgumentException.class, () -> processor.editFollowUp(plain, "改写", due));
        var forged = new Task(first.task().id(), "自主跟进", due, Task.Status.OPEN,
                Task.Urgency.BRIEFING, Task.Handler.HUMAN, List.of(foreign));
        assertFalse(processor.isFollowUp(forged));
        assertThrows(ConcurrentModificationException.class,
                () -> processor.editFollowUp(new TaskStore.Snapshot(forged, 1), "改写", due));
    }

    @Test
    void missingStateAndIdCollisionDoNotGrantRights() {
        var created = processor.followUp(item, EMPTY, "原任务", due);
        var empty = new TaskProcessor(tasks, RULES);
        assertFalse(empty.followUp(item, EMPTY, "原任务", due).editable());
        assertThrows(IllegalArgumentException.class, () -> empty.editFollowUp(created.snapshot(), "覆盖", due));
        var collision = new LocalTaskEditor(tasks).create(TaskFacts.key(B), "手工", due);
        assertThrows(ConcurrentModificationException.class,
                () -> processor.followUp(work(B, 1, "other", NOW), EMPTY, "接管", due));
        assertEquals(collision, tasks.find(collision.task().id()).orElseThrow());
    }

    @Test
    void failuresOrCompetingWritesDoNotChangeOwnerStateAndEditAckCanBeRetried() {
        var initial = processor.exportState();
        tasks.beforeSave = () -> { throw new IllegalStateException("offline"); };
        assertThrows(IllegalStateException.class, () -> processor.followUp(item, EMPTY, "记录", due));
        assertEquals(initial, processor.exportState());
        tasks.beforeSave = () -> {};
        var saved = processor.followUp(item, EMPTY, "记录", due).snapshot();
        tasks.afterSave = () -> { throw new IllegalStateException("ack lost"); };
        assertThrows(IllegalStateException.class, () -> processor.editFollowUp(saved, "调整", due));
        tasks.afterSave = () -> {};
        var recovered = processor.editFollowUp(saved, "调整", due);
        assertEquals(2, recovered.version());
        tasks.beforeSave = () -> {
            tasks.beforeSave = () -> {};
            new LocalTaskActions(tasks).setStatus(recovered.task(), Task.Status.COMPLETED);
        };
        assertThrows(ConcurrentModificationException.class, () -> processor.editFollowUp(recovered, "竞争", due));
        assertEquals(Task.Status.COMPLETED, tasks.find(recovered.task().id()).orElseThrow().task().status());
    }
}
