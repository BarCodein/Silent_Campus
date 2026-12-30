package org.quietcampus.teaching;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.InputFailure;
import org.quietcampus.core.DailyBriefing;
import org.quietcampus.core.InboxMarks;
import org.quietcampus.core.LocalTaskActions;
import org.quietcampus.core.MessageContext;
import org.quietcampus.core.ReminderPlan.Group;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;
import org.quietcampus.teaching.TeachingReader.Row;
import org.quietcampus.teaching.TeachingReader.View;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.core.SourceState.Status.*;
import static org.quietcampus.domain.Task.Status.*;
import static org.quietcampus.teaching.TeachingInputTest.MOOC;
import static org.quietcampus.teaching.TeachingInputTest.RAIN;
import static org.quietcampus.teaching.TeachingInputTest.binding;

class TeachingWorkflowTest {
    private static final Clock MORNING = Clock.fixed(Instant.parse("2027-01-01T00:00:00Z"), TeachingInput.BEIJING);
    private static final SourceKey SOURCE = MOOC.source();
    private static final CourseBinding VISIBLE = binding(VisibleTaskImport.YUKETANG);
    private static final String HEADER = "雨课堂\t示例用户\t合成力学\t甲班\n";
    private static final Row QUIZ = new Row("模拟单元小测", "2027/01/01 08:30", "未交卷");
    private static final Row WORK = new Row("模拟实验作业", "2027/01/01 14:00", "提交阶段");
    @TempDir Path directory;

    private static TeachingReader list(Row... rows) {
        return binding -> new View(binding, List.of(rows));
    }

    @Test
    void committedMoocTasksFeedTheBriefingAndFocusThenReplayWithoutRewriting() throws Exception {
        var done = new Row("模拟第一周作业", "2027/01/01 13:00", "已提交");
        var past = new Row("模拟第二周作业", "2027/01/01 07:59", "未提交");
        var nextDay = new Row("模拟第三周作业", "2027/01/02 07:59", "未知");
        try (var flow = new TeachingFlow(directory, MORNING)) {
            var state = flow.pull(MOOC, list(WORK, done, QUIZ, past, nextDay, QUIZ));
            assertEquals(CURRENT, state.status());
            assertEquals(5, flow.rows(SOURCE).size());
            assertTrue(flow.tasks().isEmpty());
            var first = flow.project(SOURCE, true);
            assertEquals(4, first.changed());
            assertEquals(new DailyBriefing.Counts(1, 3, 1, 0), first.daily().counts());
            var saved = flow.tasks();
            assertEquals(4, saved.size());
            assertTrue(saved.stream().allMatch(row -> row.version() == 1 && row.task().handler() == Task.Handler.HUMAN
                    && row.task().status() == OPEN && row.task().evidence().size() == 1));
            assertEquals(1, first.plan().urgent().size());
            assertEquals(QUIZ.title(), first.plan().urgent().getFirst().task().title());
            assertEquals(Instant.parse("2027-01-01T00:30:00Z"), first.plan().nextEvaluation().orElseThrow());
            assertEquals(3, first.plan().deferred().size());
            for (var group : List.of(Group.OVERDUE, Group.TODAY, Group.TOMORROW)) {
                assertEquals(1, first.plan().briefing().get(group).size());
            }
            assertEquals(4, flow.db.health().evidence());
            assertFalse(new String(Files.readAllBytes(flow.file), StandardCharsets.UTF_8).contains(QUIZ.title()));
            var encoded = flow.db.processorState().orElseThrow();
            flow.reopen();
            assertEquals(encoded, flow.processor.exportState());
            assertEquals(state, flow.db.inbox().state(SOURCE));
            assertEquals(0, flow.project(SOURCE, true).changed());
            assertEquals(CURRENT, flow.pull(MOOC, list(nextDay, QUIZ, done, past, WORK)).status());
            var replay = flow.project(SOURCE, false);
            assertEquals(0, replay.changed());
            assertEquals(first.daily(), replay.daily());
            assertEquals(first.plan().urgent(), replay.plan().urgent());
            assertTrue(replay.plan().deferred().isEmpty());
            assertEquals(saved, flow.tasks());
            assertEquals(encoded, flow.db.processorState().orElseThrow());
        }
    }

    @Test
    void rainDateOnlyNeedsARealChoiceAndTheChoiceSurvivesAnotherImport() throws Exception {
        var source = VISIBLE.source();
        String table = HEADER + "作业\t纸桥报告\t2027-01-01\t未知\n小测\t模拟复习\t2027/1/1 08:00:01\t未交卷\n"
                + "课后作业\t课堂笔记\t?\t?\n课后试卷\t模拟已交\t2027年1月1日 08:20\t已交卷";
        try (var flow = new TeachingFlow(directory, MORNING)) {
            flow.importList(VISIBLE, table);
            var projection = flow.project(source, true);
            assertEquals(3, projection.changed());
            assertEquals(new DailyBriefing.Counts(1, 1, 0, 1), projection.daily().counts());
            var pending = projection.daily().confirmation().getFirst();
            assertEquals(NEEDS_CONFIRMATION, pending.status());
            assertTrue(pending.dueAt().isEmpty());
            assertTrue(flow.processor.deadlineCandidates(pending.id()).isEmpty());
            assertEquals(2, projection.plan().briefing().get(Group.UNDATED).size());
            assertEquals(2, projection.plan().deferred().size());
            assertEquals(Instant.parse("2027-01-01T00:00:01Z"),
                    projection.plan().urgent().getFirst().task().dueAt().orElseThrow());
            assertThrows(IllegalArgumentException.class,
                    () -> new LocalTaskActions(flow.db.tasks()).setStatus(pending, COMPLETED));
            flow.reopen();
            var displayed = flow.db.tasks().find(pending.id()).orElseThrow();
            assertEquals(NEEDS_CONFIRMATION, displayed.task().status());
            var picked = flow.processor.resolve(displayed, Optional.of(Instant.parse("2027-01-01T09:00:00Z")));
            flow.db.putProcessorState(flow.processor.exportState());
            flow.reopen();
            flow.importList(VISIBLE, table);
            var replay = flow.project(source, false);
            assertEquals(0, replay.changed());
            assertEquals(picked, flow.db.tasks().find(pending.id()).orElseThrow());
            assertEquals(new DailyBriefing.Counts(1, 2, 0, 0), replay.daily().counts());
        }
    }

    @Test
    void changedDeadlineKeepsBothEvidenceRecordsButNeverInventsASecondTaskOrAnUrgentReminder() throws Exception {
        try (var flow = new TeachingFlow(directory, MORNING)) {
            flow.pull(MOOC, list(QUIZ));
            flow.project(SOURCE, false);
            var original = flow.tasks().getFirst();
            flow.reopen();
            var moved = new Row(QUIZ.title(), "2027/01/01 09:45", "未交卷");
            flow.pull(MOOC, list(moved));
            var view = flow.project(SOURCE, true);
            assertEquals(2, flow.rows(SOURCE).size());
            assertEquals(1, view.selection().conflicts().size());
            assertEquals(2, view.selection().conflicts().getFirst().size());
            assertTrue(view.selection().ready().isEmpty());
            assertEquals(List.of(original), flow.tasks());
            assertTrue(view.plan().urgent().isEmpty());
            assertEquals(0, view.daily().counts().total());
            flow.reopen();
            assertEquals(CURRENT, flow.pull(MOOC, list(moved)).status());
            assertEquals(1, flow.project(SOURCE, false).selection().conflicts().size());
            assertEquals(List.of(original), flow.tasks());
        }
    }

    @Test
    void lessonsWithActionWordsAreNeverProjectedAsCourseworkOrCheckIns() throws Exception {
        var clock = Clock.fixed(Instant.parse("2026-12-29T23:56:19Z"), TeachingInput.BEIJING);
        try (var flow = new TeachingFlow(directory, clock)) {
            var signal = new Row("请完成本次作业", "12-30 周三 07:54", "正在上课");
            var past = new Row("请立即签到", "12-28 周一 07:54", "已签到");
            var source = RAIN.source();
            assertEquals(CURRENT, flow.pull(RAIN, list(signal, past)).status());
            var view = flow.project(source, true);
            assertEquals(2, flow.rows(source).size());
            assertEquals(2, view.selection().lessons().size());
            assertTrue(view.selection().readyKeys().isEmpty());
            assertTrue(flow.tasks().isEmpty());
            assertTrue(view.plan().urgent().isEmpty());
            assertEquals(0, view.daily().counts().total());
        }
    }

    @Test
    void missingRowsDoNotDeleteTasksAndAConfirmedSubmissionDoesNotReopenOnItsOwn() throws Exception {
        try (var flow = new TeachingFlow(directory, MORNING)) {
            flow.pull(MOOC, list(QUIZ, WORK));
            var initial = flow.project(SOURCE, false);
            var quiz = initial.plan().urgent().getFirst();
            var evidence = quiz.task().evidence().getFirst();
            var read = flow.marks.change(flow.marks.observe(flow.rows(SOURCE)).get(evidence), InboxMarks.Action.READ);
            var archived = flow.marks.change(read, InboxMarks.Action.ARCHIVE);
            assertEquals(1, flow.project(SOURCE, false).daily().counts().today());
            flow.reopen();
            flow.pull(MOOC, list(WORK));
            var missing = flow.project(SOURCE, false);
            assertEquals(0, missing.changed());
            assertEquals(2, flow.rows(SOURCE).size());
            assertEquals(2, flow.tasks().size());
            assertEquals(archived, flow.marks.observe(flow.rows(SOURCE)).get(evidence));
            assertEquals(List.of(quiz), missing.plan().urgent());

            var submitted = new Row(QUIZ.title(), QUIZ.time(), "已交卷");
            flow.pull(MOOC, list(submitted, WORK));
            var done = flow.project(SOURCE, true);
            assertEquals(1, done.changed());
            assertTrue(done.plan().urgent().isEmpty());
            var updated = flow.db.tasks().find(quiz.task().id()).orElseThrow();
            assertEquals(quiz.version() + 1, updated.version());
            assertEquals(COMPLETED, updated.task().status());
            assertEquals(List.of(evidence), updated.task().evidence());
            var fresh = flow.marks.observe(flow.rows(SOURCE)).get(evidence);
            assertFalse(fresh.archived() || fresh.read());
            assertTrue(fresh.revision() > archived.revision());
            assertThrows(ConcurrentModificationException.class,
                    () -> flow.marks.change(archived, InboxMarks.Action.RESTORE));
            flow.reopen();
            flow.pull(MOOC, list(WORK, QUIZ));
            assertTrue(flow.project(SOURCE, true).plan().urgent().isEmpty());
            var stillDone = flow.db.tasks().find(quiz.task().id()).orElseThrow();
            assertEquals(COMPLETED, stillDone.task().status());
            assertEquals(quiz.task().dueAt(), stillDone.task().dueAt());
            new LocalTaskActions(flow.db.tasks()).setStatus(stillDone.task(), OPEN);
            flow.reopen();
            assertEquals(1, flow.project(SOURCE, true).plan().urgent().size());
            assertEquals(2, flow.db.health().tasks());
        }
    }

    @Test
    void deadlineAloneIsOverdueAndAnExplicitlyClosedListRetiresTheTaskWithoutInferringSubmission() throws Exception {
        var atCutoff = new Row(QUIZ.title(), "2027/01/01 08:00", "未交卷");
        var closed = new Row(QUIZ.title(), atCutoff.time(), "已截止");
        try (var flow = new TeachingFlow(directory, MORNING)) {
            flow.pull(MOOC, list(atCutoff));
            var atTime = flow.project(SOURCE, true);
            var late = atTime.plan().briefing().get(Group.OVERDUE).getFirst();
            assertEquals(OPEN, late.task().status());
            assertEquals(MORNING.instant(), late.task().dueAt().orElseThrow());
            assertTrue(atTime.plan().urgent().isEmpty());
            assertEquals(List.of(late), atTime.plan().deferred());

            flow.reopen();
            flow.pull(MOOC, list(closed));
            var ended = flow.project(SOURCE, true);
            assertEquals(RawItem.Progress.UNKNOWN, flow.rows(SOURCE).getFirst().progress());
            var retired = flow.db.tasks().find(late.task().id()).orElseThrow();
            assertEquals(CANCELLED, retired.task().status());
            assertEquals(late.task().evidence(), retired.task().evidence());
            assertTrue(ended.plan().urgent().isEmpty());
            assertTrue(ended.plan().deferred().isEmpty());
            assertEquals(0, ended.daily().counts().total());
            flow.reopen();
            assertEquals(0, flow.project(SOURCE, false).changed());
            assertEquals(List.of(retired), flow.tasks());
        }
    }

    @Test
    void failureAndInterruptionLeaveTheCommittedCourseIntactUntilValidRecovery() throws Exception {
        try (var flow = new TeachingFlow(directory, MORNING)) {
            var first = flow.pull(MOOC, list(QUIZ));
            flow.project(SOURCE, false);
            var initialItems = flow.rows(SOURCE);
            var initialTasks = flow.tasks();
            var restored = flow.db.processorState().orElseThrow();
            var wrong = new CourseBinding(SOURCE, MOOC.accountLabel(), MOOC.course(), "乙班");
            var badDate = new Row("损坏作业", "2027/02/29 12:00", "未提交");
            var badStatus = new Row(QUIZ.title(), QUIZ.time(), "已交卷");
            List<TeachingReader> failures = List.of(
                    b -> { throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED); },
                    b -> { throw new IllegalStateException("synthetic unavailable"); },
                    list(), b -> new View(wrong, List.of(WORK)), list(WORK, badDate), list(WORK, QUIZ, badStatus));
            for (int i = 0; i < failures.size(); i++) {
                var after = flow.pull(MOOC, failures.get(i));
                assertEquals(i == 0 ? LOGIN_REQUIRED : i == 1 ? UNAVAILABLE : INVALID_DATA, after.status());
                assertEquals(first.generation() + i + 1, after.generation());
                assertEquals(first.cursor(), after.cursor());
                assertEquals(first.lastSuccess(), after.lastSuccess());
                flow.reopen();
                assertEquals(after, flow.db.inbox().state(SOURCE));
                assertEquals(initialItems, flow.rows(SOURCE));
                assertEquals(initialTasks, flow.tasks());
                assertEquals(restored, flow.processor.exportState());
            }
            var before = flow.db.inbox().state(SOURCE);
            assertThrows(InterruptedException.class, () -> flow.pull(MOOC, b -> { throw new InterruptedException(); }));
            flow.reopen();
            assertEquals(before, flow.db.inbox().state(SOURCE));
            assertEquals(CURRENT, flow.pull(MOOC, list(QUIZ, WORK)).status());
            assertEquals(1, flow.project(SOURCE, false).changed());
            assertEquals(2, flow.tasks().size());
            assertTrue(flow.tasks().containsAll(initialTasks));
        }
    }

    @Test
    void restartAfterInboxCommitAndAfterTaskSaveCanRecoverBeforeTheStateIsExported() throws Exception {
        try (var flow = new TeachingFlow(directory, MORNING)) {
            var state = flow.pull(MOOC, list(QUIZ, WORK));
            flow.reopen();
            assertEquals(state, flow.db.inbox().state(SOURCE));
            assertTrue(flow.db.processorState().isEmpty());
            var first = flow.processor.process(flow.rows(SOURCE).getFirst(), MessageContext.empty());
            assertTrue(first.changed());
            var written = first.saved().orElseThrow();
            assertTrue(flow.db.processorState().isEmpty());
            flow.reopen();
            assertEquals(1, flow.project(SOURCE, false).changed());
            assertTrue(flow.tasks().contains(written));
            assertEquals(2, flow.tasks().size());
            assertEquals(2, flow.db.health().evidence());
            var updated = new Row(QUIZ.title(), QUIZ.time(), "已交卷");
            flow.pull(MOOC, list(updated, WORK));
            var saved = flow.processor.process(flow.rows(SOURCE).stream()
                    .filter(item -> item.title().equals(QUIZ.title())).findFirst().orElseThrow(), MessageContext.empty());
            assertTrue(saved.changed());
            flow.reopen();
            assertEquals(0, flow.project(SOURCE, false).changed());
            assertTrue(flow.tasks().contains(saved.saved().orElseThrow()));
            assertEquals(2, flow.db.health().evidence());
        }
    }

    @Test
    void peerReviewIsNotCompletedWhenTheAssignmentIsSubmitted() throws Exception {
        var manual = binding(VisibleTaskImport.MOOC);
        var source = manual.source();
        var table = HEADER.replace("雨课堂", "MOOC")
                + "作业\t模拟实验\t2027/1/1 09:00\t未提交\n互评\t模拟实验\t2027/1/1 09:00\t未互评";
        try (var flow = new TeachingFlow(directory, MORNING)) {
            flow.importList(manual, table);
            var initial = flow.project(source, true);
            assertEquals(2, initial.plan().urgent().size());
            assertTrue(initial.selection().conflicts().isEmpty());
            var review = flow.tasks().stream().filter(row -> row.task().title().contains("互评")).findFirst().orElseThrow();
            flow.reopen();
            flow.importList(manual, table.replace("未提交", "已提交"));
            var after = flow.project(source, true);
            assertEquals(1, after.changed());
            assertEquals(List.of(review), after.plan().urgent());
            assertEquals(List.of(review.task()), after.daily().today());
            assertEquals(2, flow.db.health().evidence());
            flow.reopen();
            assertEquals(0, flow.project(source, true).changed());
        }
    }

    @Test
    void aRejectedOrStaleManualSelectionCannotPartiallyUpdateTheWorkspace() throws Exception {
        try (var flow = new TeachingFlow(directory, MORNING)) {
            var input = new VisibleTaskImport(VISIBLE, MORNING);
            var source = VISIBLE.source();
            var table = HEADER + "作业\t模拟报告\t2027-1-2 08:00\t未提交";
            var before = flow.db.inbox().state(source);
            var pending = input.parse(table, before.cursor());
            flow.importList(VISIBLE, table);
            flow.project(source, false);
            var state = flow.db.inbox().state(source);
            var tasks = flow.tasks();
            assertThrows(ConcurrentModificationException.class, () -> flow.commit(source, before, pending));
            assertThrows(InputFailure.class, () -> flow.importList(VISIBLE, table.replace("未提交", "已提交")
                    + "\n小测\t异常时刻\t2027-01-02 25:45\t未知"));
            flow.reopen();
            assertEquals(state, flow.db.inbox().state(source));
            assertEquals(tasks, flow.tasks());
            assertEquals(RawItem.Progress.OPEN, flow.rows(source).getFirst().progress());
            assertEquals(0, flow.project(source, false).changed());
        }
    }

    @Test
    void identicalNamesAreIsolatedAcrossSourcesAndDuplicateOrMixedInputsAreRejected() throws Exception {
        var other = new CourseBinding(new SourceKey(MoocInput.ID, SOURCE.account(), "term-b"),
                MOOC.accountLabel(), "另一门模拟课", "乙班");
        try (var flow = new TeachingFlow(directory, MORNING)) {
            flow.pull(MOOC, list(WORK));
            flow.pull(other, list(WORK));
            assertEquals(1, flow.project(SOURCE, false).changed());
            assertEquals(1, flow.project(other.source(), false).changed());
            assertEquals(2, flow.tasks().size());
            assertNotEquals(flow.tasks().getFirst().task().id(), flow.tasks().getLast().task().id());
            var first = flow.rows(SOURCE).getFirst();
            var second = flow.rows(other.source()).getFirst();
            assertThrows(IllegalArgumentException.class, () -> TeachingProjection.select(SOURCE, List.of(first, second)));
            assertThrows(IllegalArgumentException.class, () -> TeachingProjection.select(SOURCE, List.of(first, first)));
            flow.reopen();
            var firstBriefing = flow.project(SOURCE, true);
            assertEquals(1, firstBriefing.plan().deferred().size());
            assertEquals(List.of(first.key()), firstBriefing.daily().today().getFirst().evidence());
        }
    }

    @Test
    void sameTitleOffersNoAutomaticMappingEvenWhenOneTimeBecomesPrecise() throws Exception {
        var source = VISIBLE.source();
        var table = HEADER + "作业\t模拟实验\t2027/1/1\t未提交\n作业\t模拟实验\t2027/1/1 09:00\t未提交";
        try (var flow = new TeachingFlow(directory, MORNING)) {
            flow.importList(VISIBLE, table);
            var view = flow.project(source, true);
            assertTrue(flow.tasks().isEmpty());
            assertTrue(view.plan().urgent().isEmpty());
            var candidates = view.selection().conflicts().getFirst();
            assertEquals(2, candidates.size());
            assertThrows(UnsupportedOperationException.class, candidates::clear);
            assertThrows(UnsupportedOperationException.class, view.selection().conflicts()::clear);
            // 额外构造已经核实的映射，绝不按标题或时间推导该标识。
            var authorized = new MessageContext(false, false, false, false,
                    Optional.of("verified-offering"), Optional.empty(), Optional.of("verified-work"));
            for (var candidate : candidates) flow.processor.process(candidate, authorized);
            var pending = flow.tasks().getFirst();
            assertEquals(1, flow.tasks().size());
            assertEquals(NEEDS_CONFIRMATION, pending.task().status());
            assertEquals(2, pending.task().evidence().size());
            assertEquals(List.of(Instant.parse("2027-01-01T01:00:00Z")),
                    flow.processor.deadlineCandidates(pending.task().id()));
            flow.db.putProcessorState(flow.processor.exportState());
            flow.reopen();
            for (var candidate : candidates) assertFalse(flow.processor.process(candidate, authorized).changed());
            assertEquals(List.of(pending), flow.tasks());
        }
    }
}
