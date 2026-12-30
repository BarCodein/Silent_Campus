package org.quietcampus.teaching;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.teaching.TeachingInputTest.*;
import static org.quietcampus.teaching.TeachingReview.Timing;

class VisibleTaskImportTest {
    private static final CourseBinding LIST = binding(VisibleTaskImport.YUKETANG);
    private static final String HEADER = "雨课堂\t示例用户\t合成力学\t甲班\n";
    private static final String WORK = "作业\t运动规律报告\t2027/1/1 09:15\t未提交";
    private static final String QUIZ = "小测\t运动规律自测\t2026-12-31 23:59:45\t提交阶段";
    private static final String FINISHED = "课后试卷\t实验一\t2026年12月30日 11:20\t已交卷";

    private static VisibleTaskImport importer() {
        return new VisibleTaskImport(LIST, CLOCK);
    }

    @Test
    void explicitSelectionProducesOrderedTasksWithoutClaimingPersonalCompletion() throws Exception {
        String table = HEADER + String.join("\n", WORK, FINISHED, QUIZ,
                "课后作业\t小组报告\t2027-01-03\t?", "测验\t第二单元\t?\t前往作答", WORK);
        var review = importer().review(table.replace("\n", "\r\n") + "\r\n", Optional.empty());
        assertEquals(new TeachingReview.Counts(2, 3, 0, 1, 1, 3, 1, 1, 2), review.counts());
        assertEquals(List.of(Timing.OVERDUE, Timing.TODAY, Timing.UNDATED, Timing.UNDATED, Timing.FINISHED),
                review.tasks().stream().map(TeachingReview.TaskInfo::timing).toList());
        assertThrows(UnsupportedOperationException.class, () -> review.tasks().clear());
        assertTrue(review.currentLesson().isEmpty());
        var items = review.page().items();
        assertFalse(review.page().hasMore());
        assertEquals(LIST.source(), items.getFirst().key().source());
        assertEquals(Instant.parse("2027-01-01T01:15:00Z"), items.getFirst().dueAt().orElseThrow());
        assertEquals(RawItem.Kind.ASSIGNMENT, items.getFirst().kind());
        assertEquals(RawItem.Progress.OPEN, items.getFirst().progress());
        assertEquals(RawItem.Kind.QUIZ, items.get(1).kind());
        assertEquals(RawItem.Progress.DONE, items.get(1).progress());
        assertEquals(Instant.parse("2026-12-31T15:59:45Z"), items.get(2).dueAt().orElseThrow());
        assertEquals(RawItem.Progress.UNKNOWN, items.get(2).progress());
        assertTrue(items.get(3).body().contains("2027-01-03"));
        assertTrue(items.get(3).dueAt().isEmpty() && items.get(4).dueAt().isEmpty());
        assertEquals(RawItem.Progress.UNKNOWN, items.get(4).progress());
        for (String publicOutput : List.of(review.toString(), review.tasks().toString(), review.page().toString(),
                review.page().nextCursor().orElseThrow())) {
            for (String label : List.of("示例用户", "甲班", "合成力学", "运动规律", "小组报告")) {
                assertFalse(publicOutput.contains(label));
            }
        }
    }

    @Test
    void reorderingChangeFailureAndRestartUseTheLastSavedCursor() throws Exception {
        var initial = importer().review(HEADER + WORK + "\n" + QUIZ, Optional.empty());
        var replay = importer().review(HEADER + QUIZ + "\n" + WORK.replace("2027/1/1", "2027-01-01"),
                initial.page().nextCursor());
        assertEquals(new TeachingReview.Comparison(0, 0, 2, 0), replay.compareWith(initial));
        assertEquals(initial.page().items().getFirst(), replay.page().items().getLast());
        var cursor = replay.page().nextCursor();
        String changed = WORK.replace("未提交", "已提交");
        invalid(HEADER + WORK + "\n" + changed, cursor);
        var next = importer().review(HEADER + changed, cursor);
        assertEquals(new TeachingReview.Comparison(0, 1, 0, 1), next.compareWith(replay));
        assertEquals(next.page(), importer().parse(HEADER + changed, cursor));
        var item = next.page().items().getFirst();
        assertEquals(initial.page().items().getFirst().key(), item.key());
        assertEquals(RawItem.Progress.DONE, item.progress());
        assertEquals(3, item.revision());
        var moved = importer().review(HEADER + WORK.replace("09:15", "11:24"), next.page().nextCursor());
        assertEquals(new TeachingReview.Comparison(1, 0, 0, 1), moved.compareWith(next));
    }

    @Test
    void peerReviewAndSubmissionNeverShareAnIdentityOrAProgressField() throws Exception {
        for (var id : List.of(VisibleTaskImport.MOOC, VisibleTaskImport.SPOC)) {
            var parser = new VisibleTaskImport(binding(id), CLOCK);
            String header = HEADER.replace("雨课堂", id.equals(VisibleTaskImport.MOOC) ? "MOOC" : "SPOC");
            var table = header + WORK + "\n" + WORK.replace("作业", "互评").replace("未提交", "已互评");
            var result = parser.parse(table, Optional.empty()).items();
            assertEquals(2, result.size());
            assertNotEquals(result.getFirst().key(), result.getLast().key());
            assertEquals(RawItem.Progress.OPEN, result.getFirst().progress());
            assertEquals(RawItem.Progress.DONE, result.getLast().progress());
            assertTrue(result.getLast().title().contains("互评"));
            assertThrows(InputFailure.class, () -> parser.parse(table.replace("已互评", "已提交"), Optional.empty()));
        }
        invalid(HEADER + WORK.replace("作业", "互评"), Optional.empty());
    }

    @Test
    void noRealReaderCanAccidentallyConsumeManualDataOrReuseItsCursor() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new VisibleTaskImport(RAIN, CLOCK));
        assertThrows(IllegalArgumentException.class, () -> new VisibleTaskImport(MOOC, CLOCK));
        assertThrows(IllegalArgumentException.class, () -> new YuketangInput(LIST, b -> fail(), CLOCK));
        var page = importer().parse(HEADER + WORK, Optional.empty());
        var input = new YuketangInput(RAIN, b -> fail("Cursor mismatch must precede reading"), CLOCK);
        assertThrows(InputFailure.class, () -> input.pull(RAIN.source(), page.nextCursor()));
        invalid(HEADER + WORK, read(Optional.empty(), FIRST).nextCursor());
    }

    @Test
    void identicalTitlesStaySeparateAcrossTermsCoursesAndAccounts() throws Exception {
        var first = importer().review(HEADER + WORK, Optional.empty());
        for (CourseBinding other : List.of(
                new CourseBinding(LIST.source(), LIST.accountLabel(), LIST.course(), "上学期甲班"),
                new CourseBinding(LIST.source(), LIST.accountLabel(), "合成光学", LIST.group()),
                new CourseBinding(LIST.source(), "示例用户乙", LIST.course(), LIST.group()),
                new CourseBinding(new SourceKey(VisibleTaskImport.YUKETANG, "demo-test-b", "term-a"),
                        LIST.accountLabel(), LIST.course(), LIST.group()))) {
            String table = "雨课堂\t" + other.accountLabel() + "\t" + other.course() + "\t" + other.group() + "\n" + WORK;
            var parser = new VisibleTaskImport(other, CLOCK);
            assertThrows(InputFailure.class, () -> parser.parse(table, first.page().nextCursor()));
            var review = parser.review(table, Optional.empty());
            assertNotEquals(first.page().items().getFirst().key(), review.page().items().getFirst().key());
            assertThrows(IllegalArgumentException.class, () -> review.compareWith(first));
        }
    }

    @Test
    void incompleteOrMixedEvidenceRejectsTheEntireSelectionWithNoDataInTheError() {
        for (String broken : List.of("", HEADER, HEADER + "\n", HEADER + WORK + "\t额外字段",
                HEADER.replace("雨课堂", "MOOC") + WORK, HEADER.replace("甲班", "乙班") + WORK,
                HEADER.replace("示例用户", "错误用户") + WORK, HEADER.replace("力学", "电学") + WORK,
                HEADER + WORK + "\n课堂\t讨论课\t?\t正在上课", HEADER + WORK.replace("未提交", "正在上课"),
                HEADER + WORK.replace("运动规律报告", "正在上课"), HEADER + WORK.replace("未提交", "已交卷"),
                HEADER + WORK.replace("未提交", "已提交、未提交"), HEADER + WORK.replace("运动规律", "\u202e"),
                HEADER + WORK.replace("2027/1/1", "2027/2/29"), HEADER + QUIZ.replace("23:59:45", "24:60"),
                HEADER + QUIZ.replace("23:59:45", "23:59 UTC"), HEADER + QUIZ.replace("23:59:45", "下午"),
                HEADER + QUIZ.replace("2026-12-31", "12-31"), HEADER + QUIZ.replace("2026-12-31", "2026-12/31"))) {
            invalid(broken, Optional.empty());
        }
    }

    @Test
    void boundedSelectionAndInterruptionDoNotPartiallyAdvance() throws Exception {
        var rows = IntStream.range(0, TeachingInput.MAX_ROWS).mapToObj(i -> WORK.replace("报告", "报告" + i))
                .collect(Collectors.joining("\n"));
        var page = importer().parse(HEADER + rows, Optional.empty());
        assertEquals(TeachingInput.MAX_ROWS, page.items().size());
        invalid(HEADER + rows + "\n" + QUIZ, page.nextCursor());
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> importer().parse(HEADER + rows, page.nextCursor()));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        assertEquals(page.items(), importer().parse(HEADER + rows, page.nextCursor()).items());
    }

    private static void invalid(String table, Optional<String> cursor) {
        var error = assertThrows(InputFailure.class, () -> importer().parse(table, cursor));
        assertEquals(InputFailure.Reason.INVALID_DATA, error.reason());
        assertEquals("INVALID_DATA", error.getMessage());
        assertNull(error.getCause());
    }
}
