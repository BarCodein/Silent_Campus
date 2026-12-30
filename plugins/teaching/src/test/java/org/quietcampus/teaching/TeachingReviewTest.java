package org.quietcampus.teaching;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.teaching.TeachingReader.Row;
import org.quietcampus.teaching.TeachingReader.View;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.teaching.TeachingInputTest.*;

class TeachingReviewTest {
    private static final Row LIVE = new Row("讨论课", "12-30 周三 07:54", "正在上课");
    private static final Instant OBSERVED = Instant.parse("2026-12-29T23:56:19Z");

    @Test
    void currentLessonRequiresFreshUniqueEvidenceAndExpiresWithoutAnotherRead() throws Exception {
        var clock = new TestClock(OBSERVED);
        var old = new Row("正在上课提示说明", "12-28 周一 12:00", "已签到");
        var result = logs(clock, LIVE, old, LIVE);
        assertEquals(new TeachingReview.Counts(0, 0, 2, 0, 0, 0, 0, 0, 0), result.counts());
        assertTrue(result.tasks().isEmpty());
        var hint = result.currentLesson().orElseThrow();
        assertEquals("讨论课", hint.item().title());
        assertTrue(hint.item().dueAt().isEmpty());
        assertEquals(RawItem.Progress.UNKNOWN, hint.item().progress());
        assertEquals(Instant.parse("2026-12-29T23:54:00Z"), hint.startedAt());
        assertEquals(OBSERVED.plusSeconds(120), hint.validUntil());
        assertFalse(hint.toString().contains("讨论课"));
        Thread.currentThread().interrupt();
        try {
            assertTrue(result.currentLesson().isEmpty());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        clock.now = OBSERVED.plusSeconds(119);
        assertTrue(result.currentLesson().isPresent());
        clock.now = OBSERVED.plusSeconds(120);
        assertTrue(result.currentLesson().isEmpty());
        clock.now = OBSERVED.minusSeconds(1);
        assertTrue(result.currentLesson().isEmpty());
        clock.now = OBSERVED;
        assertTrue(logs(clock, LIVE, new Row("讨论课乙", LIVE.time(), LIVE.status())).currentLesson().isEmpty());
        assertTrue(logs(clock, old).currentLesson().isEmpty());
    }

    @Test
    void signalCannotCrossMidnightOrTheThreeHourWindow() throws Exception {
        var clock = new TestClock(Instant.parse("2026-12-30T15:59:12Z"));
        var evening = logs(clock, new Row("讨论课", "12-30 周三 23:20", "正在上课"));
        assertEquals(Instant.parse("2026-12-30T16:00:00Z"), evening.currentLesson().orElseThrow().validUntil());
        clock.now = Instant.parse("2026-12-30T16:00:00Z");
        assertTrue(evening.currentLesson().isEmpty());
        clock.now = Instant.parse("2026-12-30T02:53:59Z");
        var morning = logs(clock, LIVE);
        assertEquals(clock.now.plusSeconds(1), morning.currentLesson().orElseThrow().validUntil());
        clock.now = clock.now.plusSeconds(1);
        assertTrue(morning.currentLesson().isEmpty());
    }

    @Test
    void restartKeepsUnchangedRevisionsAndReportsOnlyVisibleDifferences() throws Exception {
        var first = TeachingReview.read(MOOC, b -> new View(b, List.of(FIRST, OTHER)), CLOCK, Optional.empty());
        var later = Clock.fixed(CLOCK.instant().plusSeconds(60), CLOCK.getZone());
        var same = TeachingReview.read(MOOC, b -> new View(b, List.of(OTHER, FIRST)), later, first.page().nextCursor());
        assertEquals(new TeachingReview.Comparison(0, 0, 2, 0), same.compareWith(first));
        assertEquals(first.page().items().getFirst().revision(), same.page().items().getLast().revision());
        assertNotEquals(first.page().items().getFirst().observedAt(), same.page().items().getLast().observedAt());
        var moved = new Row(OTHER.title(), "2027/01/02 16:00", OTHER.status());
        var changed = new Row(FIRST.title(), FIRST.time(), "已交卷");
        var next = TeachingReview.read(MOOC, b -> new View(b, List.of(moved, changed)), later, same.page().nextCursor());
        assertEquals(new TeachingReview.Comparison(1, 1, 0, 1), next.compareWith(same));
        assertEquals(new TeachingReview.Counts(1, 1, 0, 1, 1, 0, 0, 0, 0), next.counts());
        assertEquals(TeachingReview.Timing.FINISHED, next.tasks().getLast().timing());
        assertThrows(IllegalArgumentException.class, () -> next.compareWith(logs(new TestClock(OBSERVED), LIVE)));
    }

    @Test
    void differentKindsAndDeadlineFormatsPreserveTheExactInstantAndNeverInferCompletion() throws Exception {
        var standard = new Row("实验小测", "2027/01/01 10:00", "提交阶段");
        var start = read(Optional.empty(), standard);
        assertEquals(RawItem.Kind.QUIZ, start.items().getFirst().kind());
        for (var time : List.of("2027年1月1日 10:00:00", "2027-1-1 10:00（北京时间）", "2027/1/1 10:00")) {
            var row = new Row(standard.title(), time, "前往作答");
            var repeated = read(start.nextCursor(), row);
            assertEquals(start.items(), repeated.items());
            assertEquals(RawItem.Progress.UNKNOWN, repeated.items().getFirst().progress());
        }
        var second = new Row(standard.title(), "2027/01/01 10:00:01", "未交卷");
        var changed = read(start.nextCursor(), second).items().getFirst();
        assertEquals(Instant.parse("2027-01-01T02:00:01Z"), changed.dueAt().orElseThrow());
        assertEquals(RawItem.Progress.OPEN, changed.progress());
        assertNotEquals(start.items().getFirst().key(), changed.key());
        assertThrows(InputFailure.class, () -> read(Optional.empty(), new Row(OTHER.title(), OTHER.time(), "已交卷")));
    }

    @Test
    void pairedCourseEntrancesKeepBothPiecesOfEvidenceWithoutCopyingSubmission() throws Exception {
        var scope = new SourceKey(MoocInput.ID, MOOC.source().account(), "term-a-spoc");
        var spoc = new CourseBinding(scope, MOOC.accountLabel(), MOOC.course(), MOOC.group());
        var first = TeachingReview.read(MOOC, b -> new View(b, List.of(OTHER)), CLOCK, Optional.empty());
        var submitted = new Row(OTHER.title(), OTHER.time(), "已提交");
        var second = TeachingReview.read(spoc, b -> new View(b, List.of(submitted)), CLOCK, Optional.empty());
        assertEquals(1, first.counts().open());
        assertEquals(1, second.counts().done());
        assertNotEquals(first.page().items().getFirst().key(), second.page().items().getFirst().key());
        assertThrows(IllegalArgumentException.class, () -> second.compareWith(first));
        assertThrows(InputFailure.class, () -> TeachingReview.read(spoc, b -> fail(), CLOCK, first.page().nextCursor()));
    }

    @Test
    void closureIsDisplayedButOnlyPersonalEvidenceCountsAsDone() throws Exception {
        String name = "第一周小测";
        var row = TeachingDom.taskRow(name, List.of(name, "截止时间：2026/12/30 21:00", "测验已截止"));
        var closed = read(Optional.empty(), row).items().getFirst();
        assertEquals(RawItem.Progress.UNKNOWN, closed.progress());
        assertTrue(closed.body().contains("已截止"));
        var personal = TeachingDom.taskRow(name, List.of(name, "截止时间：2026/12/30 21:00", "测验已截止", "已交卷"));
        var completed = read(Optional.empty(), personal).items().getFirst();
        assertEquals(RawItem.Progress.DONE, completed.progress());
    }

    @Test
    void splitDeadlineAndPeerReviewStayInTheirOwnStages() {
        String name = "第一周作业";
        var row = TeachingDom.taskRow(name, List.of(name, "作业提交阶段", "提交截止时间（北京时间）：",
                "2027年1月3日", "9:00", "未提交", "学生互评阶段", "截止时间：2027/1/07 21:00", "已完成"));
        assertEquals(new Row(name, "2027/01/03 09:00", "未提交"), row);
        assertEquals(row, TeachingDom.taskRow(name, List.of(name, "学生互评截止时间：2027-01-07 21:00",
                "提交", "截止时间：2027-01-03 9:00", "未提交")));
        for (var body : List.of(List.of(name, "互评阶段", "截止时间：2027/01/07 21:00", "已完成"),
                List.of(name, "学生互评阶段", "提交截止时间：2027/01/07 21:00", "已完成"),
                List.of(name, "截止时间：2027-1-1", "未提交"),
                List.of(name, "截止时间：2027-1-1 09:00", "已提交", "未提交"),
                List.of(name, "截止时间：2027-1-1 09:00", "正在上课"),
                List.of(name, "提交截止时间：2027-1-1 09:00", "截止时间：2027-1-1 10:00"))) {
            assertThrows(IllegalArgumentException.class, () -> TeachingDom.taskRow(name, body));
        }
    }

    @Test
    void emptyExpiredInterruptedOrDifferentCourseNeverProduceAPreview() {
        assertThrows(InputFailure.class, () -> TeachingReview.read(MOOC,
                b -> new View(b, List.of()), CLOCK, Optional.empty()));
        var wrongCourse = new CourseBinding(MOOC.source(), MOOC.accountLabel(), "另一门合成课", MOOC.group());
        assertThrows(InputFailure.class, () -> TeachingReview.read(MOOC,
                b -> new View(wrongCourse, List.of(FIRST)), CLOCK, Optional.empty()));
        var failure = assertThrows(InputFailure.class, () -> TeachingReview.read(MOOC, b -> {
            throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        }, CLOCK, Optional.empty()));
        assertEquals(InputFailure.Reason.LOGIN_REQUIRED, failure.reason());
        assertThrows(InterruptedException.class, () -> TeachingReview.read(MOOC, b -> {
            throw new InterruptedException();
        }, CLOCK, Optional.empty()));
    }

    private static TeachingReview logs(Clock clock, Row... rows) throws Exception {
        return TeachingReview.read(RAIN, b -> new View(b, List.of(rows)), clock, Optional.empty());
    }

    private static final class TestClock extends Clock {
        private Instant now;

        private TestClock(Instant initial) {
            now = initial;
        }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}
