package org.quietcampus.dingtalk;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic verified envelopes, no network, attachment access, or actual profile. */
class DwsContentTest {
    private static final SourceKey SOURCE = new SourceKey("dingtalk", "local", "group");
    private static final DwsBinding GROUP = new DwsBinding("org", "user", DwsBinding.Kind.GROUP, "cid", "cid");
    private static final Instant NOW = Instant.parse("2026-11-04T09:10:00Z");
    private static final Instant SENT = NOW.minusSeconds(90);
    private static final Instant EDIT = NOW.minusSeconds(15);
    private static final String PATH = "https://example.invalid/attendance/";
    private static final String BOTH = PATH + "chatDistribution " + PATH + "chatCheckin";
    private static final String LIKE = PATH + "chatLike";
    private final List<HistoryReader.Metadata> staged = new ArrayList<>();

    private static String row(String id, String type, String fields) {
        return """
                {"messageId":"%s","messageType":"%s","conversationId":"cid","createTime":"%s"%s}
                """.formatted(id, type, SENT, fields.isEmpty() ? "" : "," + fields);
    }

    private List<RawItem> read(String... rows) throws Exception {
        HistoryReader reader = query -> {
            var page = """
                    {"paginationKnown":true,"complete":true,"hasMore":false,"count":%d,
                     "queryRange":{"order":"desc","startTime":"%s","endTime":"%s"},
                     "messages":[%s]}
                    """.formatted(rows.length, query.fromInclusive(), query.untilExclusive(), String.join(",", rows));
            return DwsHistoryDecoder.decodeVerified(new DwsHistoryReader.Reply(0, page), GROUP, query, 50);
        };
        var input = new DingTalkInput(reader, Set.of(SOURCE), Clock.fixed(NOW, ZoneOffset.UTC),
                CampusPlugin.Origin.DEMO, NOW.minusSeconds(300), (key, rev, data) -> staged.add(data));
        return input.pull(SOURCE, Optional.empty()).items();
    }

    @Test void imagesAndFilesRetainTheirOwnIdentityWithoutReadingOrCopyingResources() throws Exception {
        var reference = "\"resourceRefs\":[{\"synthetic\":\"not-for-the-inbox\"}]";
        var rows = read(row("m1", "image", reference), row("m2", "file", reference),
                row("m3", "picture", "\"text\":null"),
                row("m4", "other", reference + ",\"text\":\"[图片] 后续正文\""));
        assertEquals(List.of("钉钉图片", "钉钉文件", "钉钉图片", "其他钉钉消息"),
                rows.stream().map(RawItem::title).toList());
        assertEquals(List.of("", "", "", "[图片] 后续正文"), rows.stream().map(RawItem::body).toList());
        assertEquals(4, rows.stream().map(RawItem::key).distinct().count());
        assertTrue(rows.stream().allMatch(item -> item.kind() == RawItem.Kind.MESSAGE
                && item.dueAt().isEmpty() && item.progress() == RawItem.Progress.UNKNOWN));
        assertTrue(staged.stream().allMatch(HistoryReader.Metadata.unknown(SENT)::equals));
    }

    @Test void missingTextOrFailedResourceCannotSilentlyAdvanceTheWholePage() {
        for (var bad : List.of(row("bad", "text", ""), row("bad", "interactiveCard", ""),
                row("bad", "file", "\"resourceRefs\":[{\"decryptionFailed\":true}]"),
                row("bad", "image", "\"resourceRefs\":[{\"error\":\"private\"}]"),
                row("bad", "file", "\"resourceRefs\":{\"partial\":true}"))) {
            var failure = assertThrows(InputFailure.class, () -> read(row("first", "file", ""), bad));
            assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
            assertFalse(failure.toString().contains("private"));
            assertTrue(staged.isEmpty());
        }
    }

    @Test void resourceMetadataCannotSetTheLoginStateOrProvideAnAccountIdentity() throws Exception {
        var opaque = row("file", "file", "\"resourceRefs\":[{\"code\":\"opaque\",\"authenticated\":false}]");
        assertEquals("钉钉文件", read(opaque).getFirst().title());
        var failed = row("file", "file", "\"resourceRefs\":[{\"error\":{\"code\":\"login_required\"}}]");
        assertEquals(InputFailure.Reason.INVALID_DATA, assertThrows(InputFailure.class, () -> read(failed)).reason());
        assertEquals(List.of(HistoryReader.Metadata.unknown(SENT)), staged);
    }

    @Test void trustedUpdateRevisesOneCardWithoutChangingCreationTimeOrClaimingCompletion() throws Exception {
        var first = row("card", "interactiveCard", "\"text\":\"已签 2 未签 5\"");
        var changed = row("card", "interactiveCard", "\"text\":\"已签 7 未签 0\",\"updateTime\":\"" + EDIT + "\"");
        var rows = read(changed, first, changed);
        assertEquals(2, rows.size());
        assertEquals(List.of(EDIT.toEpochMilli(), SENT.toEpochMilli()), rows.stream().map(RawItem::revision).toList());
        assertEquals(1, rows.stream().map(RawItem::key).distinct().count());
        assertEquals(List.of(HistoryReader.Metadata.unknown(SENT), HistoryReader.Metadata.unknown(SENT)), staged);
        assertTrue(rows.stream().allMatch(item -> item.kind() == RawItem.Kind.MESSAGE
                && item.progress() == RawItem.Progress.UNKNOWN && item.dueAt().isEmpty()));
    }

    @Test void twoCreationTimesOrConflictingSnapshotsCannotInventANewRevision() {
        var first = row("card", "interactiveCard", "\"text\":\"已签 2 未签 5\"");
        var changed = first.replace("已签 2 未签 5", "已签 7 未签 0");
        for (var bad : List.of(changed, changed.replace(SENT.toString(), EDIT.toString()))) {
            assertEquals(InputFailure.Reason.INVALID_DATA, assertThrows(InputFailure.class,
                    () -> read(first, bad)).reason());
            assertTrue(staged.isEmpty());
        }
    }

    private RawItem card(String body) throws Exception {
        return read(row("card", "interactiveCard", "\"text\":\"" + body + "\"")).getFirst();
    }

    @Test void twoRoutesAndBothVisibleCountsSuggestOnlyAGroupSummary() throws Exception {
        for (String labels : List.of("已签到：5人，未签到：3人", "10人已签 0人未签", "Checked in: 7 Not checked in: 2")) {
            String body = labels + " " + BOTH;
            var item = card(body);
            assertEquals(AttendanceCard.GROUP_SUMMARY_CANDIDATE, AttendanceCard.classify(item, GROUP.kind()));
            assertEquals(AttendanceCard.UNCLASSIFIED, AttendanceCard.classify(item, DwsBinding.Kind.DIRECT));
            assertEquals("钉钉互动卡片", item.title());
            assertEquals(body, item.body());
            assertEquals(RawItem.Kind.MESSAGE, item.kind());
            assertEquals(RawItem.Progress.UNKNOWN, item.progress());
            assertTrue(item.dueAt().isEmpty());
        }
    }

    @Test void personalReceiptLabelsInThreeLanguagesCannotIdentifyTheViewer() throws Exception {
        for (String labels : List.of("签到时间 08:00 签到地点 示例", "Check-in time 08:00 Location sample",
                "체크인 시간 08:00")) {
            var item = card(labels + " " + LIKE);
            assertEquals(AttendanceCard.MEMBER_RECEIPT_CANDIDATE, AttendanceCard.classify(item, GROUP.kind()));
            assertEquals(AttendanceCard.UNCLASSIFIED, AttendanceCard.classify(item, DwsBinding.Kind.DIRECT));
            assertEquals(RawItem.Progress.UNKNOWN, item.progress());
            assertEquals(HistoryReader.Metadata.unknown(SENT), staged.getLast());
        }
    }

    @Test void routeWordsHiddenLabelsAndConflictingEvidenceRemainUnclassified() throws Exception {
        for (String body : List.of(
                "已签 7 未签 3 attendance chatCheckin chatDistribution",
                "已签 7 未签 3 " + PATH + "chatCheckin",
                "已签 7 未签 3 " + BOTH + " " + LIKE,
                "已签 7 未签 3 " + PATH + "chatCheckin?note=chatDistribution",
                "已签 7 未签 3 " + BOTH.replace("/attendance/", "/another/"),
                "未签 7 " + BOTH, "已签 08:22 未签 09:00 " + BOTH, "Not checked in: 7 " + BOTH,
                "签到时间 签到地点 " + PATH + "chatLikeSomething", "签到时间 " + LIKE,
                "签到时间 签到地点 " + PATH + "chatDistribution", LIKE + "?text=签到时间&place=签到地点")) {
            assertEquals(AttendanceCard.UNCLASSIFIED, AttendanceCard.classify(card(body), GROUP.kind()));
        }
        var text = read(row("text", "text", "\"text\":\"已签 7 未签 3 " + BOTH + "\"")).getFirst();
        assertEquals(AttendanceCard.UNCLASSIFIED, AttendanceCard.classify(text, GROUP.kind()));
    }
}
