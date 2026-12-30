package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.domain.Task;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.core.ReminderPlan.Group.*;
import static org.quietcampus.domain.Task.Status.*;

class ReminderPlannerTest extends RuleFixture {
    private final ReminderPlanner planner = new ReminderPlanner(CLOCK);
    private final MemoryTasks store = new MemoryTasks();

    @Test
    void committedConflictCrossesLeadAndDeadlineWithoutNewInputAndCanBeCompleted() {
        var processor = new TaskProcessor(store, RULES);
        var due = NOW.plusSeconds(7201);
        processor.process(work(A, 1, "作业", due), TEACHER);
        var pending = processor.process(work(B, 1, "报告", due.plusSeconds(3600)), TEACHER).saved().orElseThrow();
        var initial = planner.plan(store, true);
        assertEquals(List.of(pending), initial.deferred());
        assertEquals(List.of(pending), initial.briefing().get(TODAY));
        assertEquals(Optional.of(NOW.plusSeconds(1)), initial.nextEvaluation());
        var soon = at(NOW.plusSeconds(1)).plan(store, true);
        assertEquals(List.of(pending), soon.urgent());
        assertTrue(soon.deferred().isEmpty());
        assertEquals(Optional.of(due), soon.nextEvaluation());
        var overdue = at(due).plan(store, false);
        assertEquals(List.of(pending), overdue.briefing().get(OVERDUE));
        assertTrue(overdue.urgent().isEmpty());
        assertTrue(overdue.nextEvaluation().isEmpty());
        var resolved = processor.resolve(pending, Optional.of(due.plusSeconds(3600)));
        new LocalTaskActions(store).setStatus(resolved.task(), COMPLETED);
        assertTrue(at(due).plan(store, true).urgent().isEmpty());
        assertTrue(at(due).plan(store, true).deferred().isEmpty());
    }

    @Test
    void focusOnlyAllowsTimeCriticalTasksAndGroupsAreImmutableAndSorted() {
        var past = add(1, NOW.minusSeconds(2), OPEN);
        var soon = add(2, NOW.plusSeconds(1), OPEN);
        var today = add(3, NOW.plusSeconds(10800), OPEN);
        var tomorrow = add(4, NOW.plusSeconds(86400), OPEN);
        var later = add(5, NOW.plusSeconds(172800), OPEN);
        var undated = add(6, null, OPEN);
        add(7, NOW.plusSeconds(1200), CANCELLED);
        add(8, null, COMPLETED);
        var result = planner.plan(store, true);
        assertEquals(List.of(soon), result.urgent());
        assertEquals(List.of(past, today, tomorrow, later, undated), result.deferred());
        assertEquals(List.of(tomorrow), result.briefing().get(TOMORROW));
        assertEquals(List.of(later), result.briefing().get(LATER));
        assertEquals(List.of(undated), result.briefing().get(UNDATED));
        assertThrows(UnsupportedOperationException.class, () -> result.briefing().get(UNDATED).clear());
        assertThrows(UnsupportedOperationException.class, () -> result.briefing().clear());
        assertTrue(planner.plan(store, false).deferred().isEmpty());
        assertEquals(result.briefing(), planner.plan(store, false).briefing());
    }

    @Test
    void nextDayFollowsClockZoneAcrossShortDay() {
        var ny = ZoneId.of("America/New_York");
        var midnight = Instant.parse("2026-03-08T05:00:00Z");
        var nextMidnight = Instant.parse("2026-03-09T04:00:00Z");
        var row = add(1, nextMidnight.plusSeconds(36000), OPEN);
        var plan = new ReminderPlanner(Clock.fixed(midnight, ny)).plan(store, false);
        assertEquals(Optional.of(nextMidnight), plan.nextEvaluation());
        assertEquals(List.of(row), plan.briefing().get(TOMORROW));
        assertThrows(IllegalArgumentException.class, () -> new ReminderPlanner(CLOCK, Duration.ZERO));
    }

    @Test
    void currentVersionOverridesOldTasksEvenWhenAlreadyCompleted() {
        var row = add(1, NOW.plusSeconds(900), OPEN);
        var completed = new LocalTaskActions(store).setStatus(row.task(), COMPLETED);
        var newer = store.find(completed.id()).orElseThrow();
        assertTrue(planner.plan(List.of(newer, row, row), true).urgent().isEmpty());
        assertEquals(List.of(row), planner.plan(List.of(row, row), true).urgent());
        assertThrows(ConcurrentModificationException.class,
                () -> planner.plan(List.of(row, new TaskStore.Snapshot(completed, 1)), true));
    }

    @Test
    void pagedLoadAndInterveningWritesCannotPublishPartialBriefings() {
        for (int i = 1; i <= 210; i++) add(i, null, OPEN);
        assertEquals(210, planner.plan(store, false).briefing().get(UNDATED).size());
        assertEquals(3, store.pages);
        store.afterPage = () -> add(211, null, OPEN);
        assertThrows(ConcurrentModificationException.class, () -> planner.plan(store, false));
        store.afterPage = () -> { throw new IllegalStateException("offline"); };
        assertThrows(IllegalStateException.class, () -> planner.plan(store, false));
    }

    @Test
    void failedSaveIsNeverVisibleToThePlanner() {
        store.beforeSave = () -> { throw new IllegalStateException("full"); };
        var processor = new TaskProcessor(store, RULES);
        assertThrows(IllegalStateException.class,
                () -> processor.process(work(A, 1, "作业", NOW.plusSeconds(1800)), TEACHER));
        var plan = planner.plan(store, true);
        assertTrue(plan.urgent().isEmpty());
        assertTrue(plan.deferred().isEmpty());
    }

    private ReminderPlanner at(Instant time) {
        return new ReminderPlanner(Clock.fixed(time, ZONE));
    }

    private TaskStore.Snapshot add(int id, Instant due, Task.Status status) {
        return store.save(new Task(new UUID(0, id), "合成任务", Optional.ofNullable(due), status,
                Task.Urgency.URGENT, Task.Handler.HUMAN, List.of()), 0);
    }
}
