package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.core.MessageDecision.Delivery.URGENT;
import static org.quietcampus.domain.Task.Status.*;

class HistoryReplayTest extends RuleFixture {
    private final MemoryTasks tasks = new MemoryTasks();
    private final TaskProcessor processor = new TaskProcessor(tasks, RULES);

    @Test
    void historyReclassificationDoesNotEnqueueOldMessagesEvenAfterRestart() {
        var old = message("领取资料");
        assertTrue(processor.process(old, EMPTY).saved().isEmpty());
        processor.suppressHistory(List.of(old));
        var configured = new TaskProcessor(tasks, newRules(), processor.exportState());
        var result = configured.process(old, EMPTY);
        assertEquals(URGENT, result.decision().delivery());
        assertTrue(result.changed());
        assertFalse(configured.allowsImmediate(old));
        var restarted = new TaskProcessor(tasks, newRules(), configured.exportState());
        assertFalse(restarted.process(old, EMPTY).changed());
        assertFalse(restarted.allowsImmediate(old));
        var update = item(2, "领取资料");
        restarted.process(update, EMPTY);
        assertTrue(restarted.allowsImmediate(update));
        restarted.suppressHistory(List.of(update, old));
        assertFalse(restarted.allowsImmediate(update));
        assertTrue(restarted.allowsImmediate(work(B, 1, "领取资料", null)));
    }

    @Test
    void suppressedHistoryStillProducesIndependentDuePlanAndLocalCompletionStaysComplete() {
        var item = work(A, 1, "作业", NOW.plusSeconds(30));
        processor.suppressHistory(List.of(item));
        var first = processor.process(item, EMPTY).saved().orElseThrow();
        assertFalse(processor.allowsImmediate(item));
        var planner = new ReminderPlanner(CLOCK);
        assertEquals(List.of(first), planner.plan(tasks, true).urgent());
        var completed = new LocalTaskActions(tasks).setStatus(first.task(), COMPLETED);
        var reopened = new TaskProcessor(tasks, newRules(), processor.exportState());
        var result = reopened.process(item, EMPTY);
        assertFalse(result.changed());
        assertEquals(completed, result.saved().orElseThrow().task());
        assertTrue(planner.plan(tasks, true).urgent().isEmpty());
        assertEquals(2, tasks.saves);
        var update = reopened.process(work(A, 2, "作业时间变更", NOW.plusSeconds(60)), EMPTY);
        assertEquals(COMPLETED, update.saved().orElseThrow().task().status());
        assertTrue(planner.plan(tasks, true).urgent().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"该消息已被撤回", "撤回了一条消息", "作业已取消", "本次作业无需提交"})
    void withdrawalInvalidatesOldRevisionAndNeverReappearsByReplay(String body) {
        var active = work(A, 1, "作业一", NOW.plusSeconds(120));
        processor.process(active, TEACHER);
        var withdrawn = item(2, body);
        var result = processor.process(withdrawn, TEACHER);
        assertEquals(CANCELLED, result.saved().orElseThrow().task().status());
        assertFalse(processor.allowsImmediate(withdrawn));
        assertFalse(processor.allowsImmediate(active));
        var recovered = new TaskProcessor(tasks, RULES, processor.exportState());
        assertFalse(recovered.process(active, TEACHER).changed());
        assertFalse(recovered.allowsImmediate(active));
        assertTrue(new ReminderPlanner(CLOCK).plan(tasks, false).urgent().isEmpty());
        assertEquals(2, tasks.saves);
    }

    @Test
    void correctionWithNoClockTimeKeepsEvidenceButAsksForConfirmation() {
        processor.process(work(A, 1, "作业", NOW.plusSeconds(120)), TEACHER);
        var updated = processor.process(item(2, "截止改到周五，此前周三作废"), TEACHER);
        var task = updated.saved().orElseThrow().task();
        assertEquals(NEEDS_CONFIRMATION, task.status());
        assertEquals(List.of(A), task.evidence());
        assertTrue(task.dueAt().isEmpty());
    }

    @Test
    void readsStateWrittenBeforeHistorySuppressionWasAdded() {
        var item = work(A, 0, "作业", NOW.plusSeconds(30));
        processor.process(item, EMPTY);
        var bytes = Base64.getUrlDecoder().decode(processor.exportState());
        // 第一版没有水位映射，重现当时的结尾及校验和。
        var previous = java.util.Arrays.copyOf(bytes, bytes.length - 4);
        previous[3] = 1;
        var crc = new CRC32();
        crc.update(previous, 0, previous.length - 4);
        ByteBuffer.wrap(previous).putInt(previous.length - 4, (int) crc.getValue());
        var recovered = new TaskProcessor(tasks, RULES, Base64.getUrlEncoder().encodeToString(previous));
        assertTrue(recovered.allowsImmediate(item));
        assertFalse(recovered.process(item, EMPTY).changed());
        recovered.suppressHistory(List.of(item));
        assertFalse(recovered.allowsImmediate(item));
    }

    private static CampusRules newRules() {
        var base = RuleSettings.defaults();
        return new CampusRules(CLOCK, new RuleSettings(base.urgentWindow(), base.checkInLifetime(),
                true, true, true, Set.of("领取资料"), Set.of("领取资料"), Set.of(), Set.of()));
    }

    private static RawItem item(int revision, String body) {
        return new RawItem(A, revision, RawItem.Kind.MESSAGE, "群消息", body, NOW,
                Optional.empty(), RawItem.Progress.UNKNOWN);
    }
}
