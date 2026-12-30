package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.core.Deadline.Issue.*;

class DeadlineParserTest extends RuleFixture {
    private final DeadlineParser parser = new DeadlineParser(ZONE);

    @ParameterizedTest
    @CsvSource({
            "请在2026年12月31日晚上八点半前提交,2026-12-31T12:30:00Z",
            "截止：２０２７／０１／０１ ０９：３５,2027-01-01T01:35:00Z",
            "最迟2026-12-31 24:00,2026-12-31T16:00:00Z",
            "DDL 2027-01-01T05:06:07Z,2027-01-01T05:06:07Z",
            "截止2027-01-01T11:20:00+09:00,2027-01-01T02:20:00Z",
            "请于今晚八点前上交,2026-12-30T12:00:00Z",
            "明天下午3点15分前反馈,2026-12-31T07:15:00Z",
            "后天中午十二点之前提交,2027-01-01T04:00:00Z",
            "本周五18:00截止,2027-01-01T10:00:00Z",
            "下周一上午九点一刻前,2027-01-04T01:15:00Z",
            "截止时间改到周五18:00，原截止周三11:30作废,2027-01-01T10:00:00Z",
            "原截止周三11:30，现改到周五18:00,2027-01-01T10:00:00Z",
            "十分钟内签到,2026-12-30T02:10:00Z",
            "2小时之内提交,2026-12-30T04:00:00Z",
            "今天9:30上课，明天18:00前交作业,2026-12-31T10:00:00Z"
    })
    void selectsDeadlineAndUsesLocalCalendarOfActualSendTime(String text, Instant expected) {
        var result = parser.parse(text, Optional.of(NOW));
        assertEquals(List.of(expected), result.candidates());
        assertFalse(result.requiresConfirmation());
    }

    @Test
    void missingAnchorDoesNotUseObservationTimeOrInventPrecision() {
        assertTrue(parser.parse(message("明天18:00截止"), EMPTY).issues().contains(MISSING_SENT_AT));
        assertTrue(parser.parse(message("10分钟内签到"), EMPTY).issues().contains(MISSING_SENT_AT));
        assertTrue(parser.parse(message("12月31日18:00前上交"), TEACHER).issues().contains(MISSING_YEAR));
        assertTrue(parser.parse(message("今天截止"), TEACHER).issues().contains(MISSING_TIME));
        assertTrue(parser.parse(message("截止18:00"), TEACHER).issues().contains(MISSING_DATE));
        assertTrue(parser.parse(message("2027年2月29日18:00前"), TEACHER).issues().contains(INVALID_DATE_TIME));
        assertTrue(parser.parse(message("2027年2月28日24:01前"), TEACHER).issues().contains(INVALID_DATE_TIME));
        assertTrue(parser.parse(message("上课时间明天八点，签到另行通知"), TEACHER).dueAt().isEmpty());
    }

    @Test
    void daylightGapAndOverlapAreNotResolvedByGuessing() {
        var eastern = new DeadlineParser(ZoneId.of("America/New_York"));
        for (var text : List.of("截止2026-03-08 02:30", "截止2026-11-01 01:30")) {
            var result = eastern.parse(text, Optional.empty());
            assertTrue(result.dueAt().isEmpty());
            assertTrue(result.issues().contains(AMBIGUOUS_ZONE));
        }
    }

    @Test
    void structuredAndTextCandidatesAreDeduplicatedWithoutDroppingConflicts() {
        var result = parser.parse(work(A, 1, "明天12:00前提交，今天11:00前提交", NOW.plusSeconds(3600)), TEACHER);
        assertEquals(List.of(NOW.plusSeconds(3600), NOW.plusSeconds(26 * 3600)), result.candidates());
        assertTrue(result.requiresConfirmation());
        assertEquals(Optional.of(NOW.plusSeconds(3600)), result.dueAt());
    }
}
