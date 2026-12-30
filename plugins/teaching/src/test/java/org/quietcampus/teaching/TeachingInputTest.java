package org.quietcampus.teaching;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.teaching.TeachingReader.Row;
import org.quietcampus.teaching.TeachingReader.View;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class TeachingInputTest {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-31T18:00:00Z"), ZoneOffset.UTC);
    static final CourseBinding MOOC = binding("mooc");
    static final CourseBinding RAIN = binding("yuketang");
    static final Row FIRST = new Row("单元测验", "2027/01/01 00:00", "提交阶段");
    static final Row OTHER = new Row("第二次作业", "2027/01/02 08:15", "未提交");

    static CourseBinding binding(String plugin) {
        return new CourseBinding(new SourceKey(plugin, "demo-test", "term-a"), "示例用户", "合成力学", "甲班");
    }

    static PullInput.Page read(Optional<String> cursor, Row... rows) throws Exception {
        var plugin = new MoocInput(MOOC, b -> new View(b, List.of(rows)), CLOCK);
        assertEquals(CampusPlugin.Origin.LIVE, plugin.origin());
        assertEquals(1, plugin.apiMajor());
        return plugin.pull(MOOC.source(), cursor);
    }

    @Test
    void deadlinesAndEvidence() throws Exception {
        var page = read(Optional.empty(), FIRST, OTHER, FIRST);
        assertEquals(2, page.items().size());
        assertFalse(page.hasMore());
        var quiz = page.items().getFirst();
        assertEquals(RawItem.Kind.QUIZ, quiz.kind());
        assertEquals(Instant.parse("2026-12-31T16:00:00Z"), quiz.dueAt().orElseThrow());
        assertEquals(RawItem.Progress.UNKNOWN, quiz.progress());
        assertEquals(RawItem.Progress.OPEN, page.items().getLast().progress());
        assertEquals(RawItem.Kind.ASSIGNMENT, page.items().getLast().kind());
        for (var value : List.of(MOOC.toString(), FIRST.toString(), page.nextCursor().orElseThrow(),
                quiz.key().localId(), page.toString())) {
            assertFalse(value.contains(FIRST.title()) || value.contains(MOOC.course()) || value.contains(MOOC.accountLabel()));
        }
    }

    @Test
    void stableAcrossRestartReorderRetryAndReappearance() throws Exception {
        var start = read(Optional.empty(), FIRST, OTHER);
        var replay = read(start.nextCursor(), OTHER, FIRST);
        assertEquals(start.items().getFirst(), replay.items().getLast());
        var status = new Row(FIRST.title(), FIRST.time(), "已提交");
        var change = read(replay.nextCursor(), status, OTHER);
        assertEquals(change, read(replay.nextCursor(), status, OTHER));
        assertEquals(start.items().getFirst().key(), change.items().getFirst().key());
        assertEquals(RawItem.Progress.DONE, change.items().getFirst().progress());
        assertTrue(change.items().getFirst().revision() > start.items().getFirst().revision());
        assertEquals(start.items().getLast(), change.items().getLast());
        var gap = read(change.nextCursor(), OTHER);
        var again = read(gap.nextCursor(), FIRST);
        assertTrue(again.items().getFirst().revision() > change.items().getFirst().revision());
        var moved = read(again.nextCursor(), new Row(FIRST.title(), OTHER.time(), "已提交"));
        assertNotEquals(again.items().getFirst().key(), moved.items().getFirst().key());
    }

    @Test
    void courseAndAccountGuardBeforeAndAfterRead() throws Exception {
        var cursor = read(Optional.empty(), FIRST).nextCursor();
        var other = new CourseBinding(MOOC.source(), MOOC.accountLabel(), MOOC.course(), "乙班");
        var plugin = new MoocInput(other, b -> fail("Unexpected page access"), CLOCK);
        invalid(() -> plugin.pull(RAIN.source(), Optional.empty()));
        invalid(() -> plugin.pull(MOOC.source(), cursor));
        invalid(() -> plugin.pull(MOOC.source(), Optional.of(cursor.orElseThrow() + "a")));
        var wrong = new MoocInput(MOOC, b -> new View(other, List.of(FIRST)), CLOCK);
        invalid(() -> wrong.pull(MOOC.source(), Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> new MoocInput(RAIN, b -> null, CLOCK));
    }

    @Test
    void rejectEmptyAmbiguousAndMalformed() {
        invalid(() -> read(Optional.empty()));
        invalid(() -> read(Optional.empty(), FIRST, new Row(FIRST.title(), FIRST.time(), "已完成")));
        invalid(() -> read(Optional.empty(), new Row("作业", "2027/02/29 00:00", "")));
        invalid(() -> read(Optional.empty(), new Row("未知", OTHER.time(), "")));
        invalid(() -> read(Optional.of("broken"), OTHER));
    }

    @Test
    void loginInterruptionAndMaskedFailure() {
        var login = new MoocInput(MOOC, b -> { throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED); }, CLOCK);
        assertEquals(InputFailure.Reason.LOGIN_REQUIRED, assertThrows(InputFailure.class,
                () -> login.pull(MOOC.source(), Optional.empty())).reason());
        var unavailable = new MoocInput(MOOC, b -> { throw new IllegalStateException("private"); }, CLOCK);
        var failure = assertThrows(InputFailure.class, () -> unavailable.pull(MOOC.source(), Optional.empty()));
        assertNull(failure.getCause());
        assertEquals("UNAVAILABLE", failure.getMessage());
        var cancelled = new MoocInput(MOOC, b -> { throw new InterruptedException(); }, CLOCK);
        assertThrows(InterruptedException.class, () -> cancelled.pull(MOOC.source(), Optional.empty()));
    }

    @Test
    void lessonStartIsNotDeadlineOrSubmission() throws Exception {
        var row = new Row("虚构课堂", "12-30 周三 07:54", "已签到");
        var plugin = new YuketangInput(RAIN, b -> new View(b, List.of(row, row)), CLOCK);
        var page = plugin.pull(RAIN.source(), Optional.empty());
        assertEquals(1, page.items().size());
        var item = page.items().getFirst();
        assertTrue(item.body().contains("2026-12-30 07:54"));
        assertTrue(item.body().contains("已签到"));
        assertTrue(item.dueAt().isEmpty());
        assertEquals(RawItem.Kind.LESSON, item.kind());
        assertEquals(RawItem.Progress.UNKNOWN, item.progress());
        var invalid = new YuketangInput(RAIN,
                b -> new View(b, List.of(new Row("虚构课堂", "12-30 周五 07:54", ""))), CLOCK);
        invalid(() -> invalid.pull(RAIN.source(), Optional.empty()));
    }

    @Test
    void rejectsUntrustedSitesAndClassroomActions() {
        for (String url : List.of("http://www.yuketang.cn/web", "https://www.yuketang.cn.evil.invalid/web",
                "https://www.yuketang.cn@other.invalid/web", "https://www.yuketang.cn:443/web",
                "https://www.yuketang.cn/web#/lesson/1", "https://www.yuketang.cn/web?url=other",
                "https://www.yuketang.cn/web/log/%2e%2e", "https://www.yuketang.cn/web/checkin",
                "javascript:void(0)", "data:text/plain,login", ChromeTeachingReader.MOOC)) {
            assertFalse(ChromeTeachingReader.allowed(url, false, true));
        }
        for (String path : List.of("learn/a#/learn/exam", "learn/a?tid=1&submit=1", "lesson/1",
                "learn/a#/learn/quizlist/answer", "learn/a#chat", "learn/a#live")) {
            assertFalse(ChromeTeachingReader.allowed(ChromeTeachingReader.MOOC + path, true, true));
        }
        assertTrue(ChromeTeachingReader.allowed(ChromeTeachingReader.RAIN, false, true));
        assertTrue(ChromeTeachingReader.allowed(ChromeTeachingReader.MOOC + "learn/demo?tid=1#/learn/quizlist", true, true));
    }

    private static void invalid(org.junit.jupiter.api.function.Executable call) {
        assertEquals(InputFailure.Reason.INVALID_DATA, assertThrows(InputFailure.class, call).reason());
    }
}
