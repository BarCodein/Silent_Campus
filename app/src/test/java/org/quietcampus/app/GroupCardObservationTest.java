package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.quietcampus.dingtalk.AttendanceCard;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.app.GroupCardObservation.Change.*;

class GroupCardObservationTest {
    private static final Instant AT = Instant.parse("2026-01-01T00:00:00Z");
    private static final SourceKey SOURCE = new SourceKey("dingtalk", "school", "sample");
    private static final String CARD = "https://example.org/attendance/chatCheckin "
            + "https://example.org/attendance/chatDistribution 已签到 3 未签到 1";
    private final GroupCardObservation ledger = new GroupCardObservation(SOURCE, AT, AT.plusSeconds(60));

    @Test void inclusiveStartExclusiveStopAndSingleGroup() {
        assertFalse(ledger.active(AT.minusMillis(1)));
        assertTrue(ledger.active(AT));
        assertFalse(ledger.active(AT.plusSeconds(60)));
        assertThrows(IllegalArgumentException.class, () -> ledger.observe(card(SOURCE, 1, CARD), AT.minusSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> ledger.observe(
                card(new SourceKey("dingtalk", "school", "other"), 1, CARD), AT));
        assertEquals(0, ledger.count());
    }

    @Test void editsAreNotNewActivitiesAndSameVersionCannotOverwrite() {
        var original = card(SOURCE, 1, CARD);
        var seen = ledger.observe(original, AT);
        assertEquals(NEW, seen.change());
        assertEquals(AttendanceCard.GROUP_SUMMARY_CANDIDATE, seen.hint());
        assertEquals(DUPLICATE, ledger.observe(original, AT).change());
        assertEquals(CONFLICT, ledger.observe(card(SOURCE, 1, CARD + "!"), AT).change());
        assertEquals(DUPLICATE, ledger.observe(original, AT).change());
        assertEquals(UPDATED, ledger.observe(card(SOURCE, 2, CARD + "!"), AT).change());
        assertEquals(OLD, ledger.observe(original, AT).change());
        assertEquals(1, ledger.count());
    }

    @Test void separateMemberReceiptAndUnverifiedCard() {
        var first = card(SOURCE, 1, "https://example.org/attendance/chatLike 签到时间 签到地点");
        assertEquals(AttendanceCard.MEMBER_RECEIPT_CANDIDATE, ledger.observe(first, AT).hint());
        assertEquals(AttendanceCard.UNCLASSIFIED, ledger.observe(card(SOURCE, 2, "签到"), AT).hint());
    }

    private RawItem card(SourceKey source, long revision, String body) {
        return new RawItem(new ItemKey(source, "message"), revision, RawItem.Kind.MESSAGE,
                "钉钉互动卡片", body, AT.plusSeconds(4), Optional.empty(), RawItem.Progress.UNKNOWN);
    }
}
