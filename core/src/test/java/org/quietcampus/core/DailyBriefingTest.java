package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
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
import static org.quietcampus.core.InboxMarks.Action.*;
import static org.quietcampus.domain.Task.Status.*;

class DailyBriefingTest extends RuleFixture {
    final InboxMarksTest.Metadata db = new InboxMarksTest.Metadata();
    final InboxMarks marks = db.open();
    final MemoryTasks tasks = new MemoryTasks();
    final DailyBriefing briefing = new DailyBriefing(CLOCK);

    @Test
    void independentAccountsWithSameLocalIdAreNeverMergedOrHiddenByAnothersArchive() {
        var one = message("第一份合成内容");
        var foreign = new ItemKey(new SourceKey("offline", "other", FIRST.scope()), A.localId());
        var two = work(foreign, 1, "第二份合成内容", NOW.plusSeconds(60));
        var flags = marks.observe(List.of(one, two));
        var a = new DailyBriefing.Message(one, flags.get(A), true);
        var b = new DailyBriefing.Message(two, flags.get(foreign), true);
        var t1 = task(1, OPEN, NOW, A);
        var t2 = task(2, OPEN, NOW, foreign);
        var report = briefing.build(List.of(a, b, a), List.of(t1, t2, t1));
        assertEquals(new DailyBriefing.Counts(2, 2, 0, 0), report.counts());
        var archived = new DailyBriefing.Message(one, marks.change(a.mark(), ARCHIVE), true);
        var revised = briefing.build(List.of(archived, b, a), List.of(t1, t2));
        assertEquals(List.of(t2), revised.today());
        assertEquals(foreign, revised.important().getFirst().key());
        assertEquals(1, revised.important().size());
        assertThrows(UnsupportedOperationException.class, () -> revised.important().clear());
        assertEquals(List.of(t2), briefing.build(List.of(b), List.of(t1, t2)).today());
    }

    @Test
    void endToEndFollowUpCanBeReadArchivedRestoredAndResurfacedByANewRevision() {
        var item = message("请查阅补充资料");
        var processor = new TaskProcessor(tasks, RULES);
        var decision = processor.project(item, TEACHER);
        var manual = processor.followUp(item, TEACHER, "阅读", Optional.of(NOW.plusSeconds(300))).snapshot();
        var mark = marks.observe(List.of(item)).get(A);
        var first = new DailyBriefing.Message(item, mark, TEACHER, decision);
        assertEquals(2, briefing.build(List.of(first), List.of(manual.task())).counts().total());
        var read = marks.change(mark, READ);
        var message = new DailyBriefing.Message(item, read, true);
        assertEquals(1, briefing.build(List.of(message), List.of(manual.task())).counts().total());
        var archived = marks.change(read, ARCHIVE);
        var hidden = new DailyBriefing.Message(item, archived, true);
        assertEquals(0, briefing.build(List.of(hidden), List.of(manual.task())).counts().total());
        var restored = marks.change(archived, RESTORE);
        assertEquals(1, briefing.build(List.of(new DailyBriefing.Message(item, restored, true)),
                List.of(manual.task())).counts().total());
        marks.change(restored, ARCHIVE);
        var update = work(A, 2, "更新内容", NOW);
        var updated = db.open().observe(List.of(update)).get(A);
        var fresh = new DailyBriefing.Message(update, updated, true);
        var result = briefing.build(List.of(fresh, hidden), List.of(manual.task()));
        assertEquals(new DailyBriefing.Counts(1, 1, 0, 0), result.counts());
        assertEquals(2, result.important().getFirst().revision());
    }

    @Test
    void deadlinesAreDistinctByCalendarDayHorizonAndConfirmationHasPriority() {
        var elapsedToday = task(1, OPEN, NOW.minusSeconds(600));
        var today = task(2, OPEN, NOW.plusSeconds(10));
        var next = task(3, OPEN, NOW.plus(Duration.ofHours(24)));
        var confirmation = task(4, NEEDS_CONFIRMATION, NOW);
        var undated = task(5, NEEDS_CONFIRMATION, null);
        var report = briefing.build(List.of(), List.of(today, elapsedToday, next, confirmation, undated,
                task(6, OPEN, NOW.plusSeconds(86401)), task(7, OPEN, NOW.minusSeconds(86400)),
                task(8, COMPLETED, NOW), task(9, CANCELLED, NOW), task(10, OPEN, null)));
        assertEquals(List.of(elapsedToday, today), report.today());
        assertEquals(List.of(next), report.soon());
        assertEquals(List.of(confirmation, undated), report.confirmation());
        assertEquals(5, report.counts().total());
        assertTrue(report.summary().contains("待确认 2 项"));
        assertFalse(report.toString().contains("合成任务"));
        assertThrows(IllegalArgumentException.class, () -> new DailyBriefing(CLOCK, Duration.ZERO));
    }

    @Test
    void sameInstantHasDifferentCalendarDayAcrossTimeZones() {
        var due = task(1, OPEN, Instant.parse("2026-12-30T16:00:00Z"));
        assertEquals(List.of(due), briefing.build(List.of(), List.of(due)).soon());
        var utc = new DailyBriefing(Clock.fixed(NOW, ZoneId.of("UTC")));
        assertEquals(List.of(due), utc.build(List.of(), List.of(due)).today());
    }

    @Test
    void mixedEvidenceRemainsVisibleOnlyWhenAnUnarchivedSourceIsAvailable() {
        var a = message("普通消息");
        var b = work(B, 1, "证据", null);
        var states = marks.observe(List.of(a, b));
        var rows = List.of(new DailyBriefing.Message(a, marks.change(states.get(A), ARCHIVE), true),
                new DailyBriefing.Message(b, states.get(B), false));
        var task = task(1, NEEDS_CONFIRMATION, null, A, B);
        var report = briefing.build(rows, List.of(task));
        assertEquals(List.of(task), report.confirmation());
        assertTrue(report.important().isEmpty());
    }

    @Test
    void protectedUiGetsShortSingleLineTextAndDiagnosticsContainNoPrivateContent() {
        var item = message("合成私密\n\t内容 " + "🌷".repeat(140));
        var mark = marks.observe(List.of(item)).get(A);
        var message = new DailyBriefing.Message(item, mark, true);
        var report = briefing.build(List.of(message), List.of());
        var headline = report.important().getFirst();
        assertTrue(headline.summary().startsWith("合成私密 内容 "));
        assertTrue(headline.summary().endsWith("…"));
        assertEquals(101, headline.summary().codePointCount(0, headline.summary().length()));
        for (Object value : List.of(message, headline, report, report.summary())) {
            assertFalse(value.toString().contains("合成私密"));
        }
        var receipt = message("签到成功");
        var filtered = new DailyBriefing.Message(receipt, mark, TEACHER, RULES.evaluate(receipt, TEACHER));
        assertFalse(filtered.important());
    }

    @Test
    void inconsistentViewIsNeverSilentlyCombined() {
        var one = message("测试");
        var mark = marks.observe(List.of(one)).get(A);
        assertThrows(ConcurrentModificationException.class,
                () -> new DailyBriefing.Message(work(A, 2, "新消息", NOW), mark, true));
        var first = new DailyBriefing.Message(one, mark, true);
        var mismatch = new DailyBriefing.Message(message("内容冲突"), mark, true);
        assertThrows(RevisionConflictException.class, () -> briefing.build(List.of(first, mismatch), List.of()));
        assertThrows(ConcurrentModificationException.class,
                () -> briefing.build(List.of(), List.of(task(1, OPEN, NOW), task(1, COMPLETED, NOW))));
    }

    private static Task task(long id, Task.Status status, Instant due, ItemKey... evidence) {
        return new Task(new UUID(0, id), "合成任务", Optional.ofNullable(due), status,
                Task.Urgency.BRIEFING, Task.Handler.HUMAN, List.of(evidence));
    }
}
