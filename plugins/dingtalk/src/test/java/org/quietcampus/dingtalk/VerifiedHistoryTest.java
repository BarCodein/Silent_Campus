package org.quietcampus.dingtalk;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class VerifiedHistoryTest {
    private final DwsBinding group = new DwsBinding("org", "user", DwsBinding.Kind.GROUP, "cid", "cid");
    private final SourceKey source = new SourceKey("dingtalk", "campus", "sample");
    private final HistoryReader.Query query = new HistoryReader.Query(source, Instant.parse("2026-11-15T00:00:00Z"),
            Instant.parse("2026-11-16T00:00:00Z"), Optional.empty());

    private String page() {
        var sent = LocalDateTime.ofInstant(query.fromInclusive().plusSeconds(1200), ZoneId.systemDefault());
        return """
                {"complete":true,"hasMore":false,"count":1,"paginationKnown":true,
                "queryRange":{"order":"desc","startTime":"2026-11-15T00:00:00Z","endTime":"2026-11-16T00:00:00Z"},
                "messages":[{"messageId":"one","conversationId":"cid","messageType":"interactiveCard",
                "text":"课堂签到","createTime":"%s"}]}
                """.formatted(sent.format(java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss",
                java.util.Locale.ROOT)));
    }

    private HistoryReader.Batch decode(String json) throws InputFailure {
        return DwsHistoryDecoder.decodeVerified(new DwsHistoryReader.Reply(0, json), group, query, 1);
    }

    @Test
    void verifiesPositiveProfileAndRejectsWrongUserOrganizationOrLogin() throws Exception {
        String status = """
                {"success":true,"authenticated":true,"corp_id":"org","user_id":"user"}
                """;
        DwsHistoryDecoder.verifyProfile(new DwsHistoryReader.Reply(0, status), group);
        for (String bad : List.of(status.replace("org", "other"), status.replace("user", "other"),
                status.replace("true", "false"), "{}", status.replace("org", "org\",\"corp_id\":\"org"))) {
            assertThrows(InputFailure.class, () ->
                    DwsHistoryDecoder.verifyProfile(new DwsHistoryReader.Reply(0, bad), group));
        }
        var loggedOut = status.replace("\"authenticated\":true", "\"authenticated\":false");
        assertEquals(InputFailure.Reason.LOGIN_REQUIRED, assertThrows(InputFailure.class, () ->
                DwsHistoryDecoder.verifyProfile(new DwsHistoryReader.Reply(0, loggedOut), group)).reason());
    }

    @Test
    void localWallTimeAndInteractiveCardAreVisibleOnlyThroughVerifiedReads() throws Exception {
        var first = decode(page()).messages().getFirst();
        assertEquals(query.fromInclusive().plusSeconds(1200), first.createdAt());
        assertEquals(HistoryReader.Type.INTERACTIVE_CARD, first.type());
        assertThrows(InputFailure.class, () ->
                DwsHistoryDecoder.decode(new DwsHistoryReader.Reply(0, page()), group, source));
    }

    @Test
    void rejectsWrongConversationContradictoryScopeAndBadCoverage() {
        String page = page();
        for (String bad : List.of(page.replace("cid", "other"), page.replace("2026-11-16T", "2026-11-17T"),
                page.replace("desc", "asc"), page.replace("\"count\":1", "\"count\":0"),
                page.replace("\"paginationKnown\":true", "\"paginationKnown\":false"),
                page.replace("\"count\":1", "\"corpId\":\"other\",\"count\":1"),
                page.replace("\"createTime\":\"", "\"createTime\":\"bad"))) {
            assertThrows(InputFailure.class, () -> decode(bad));
        }
    }

    @Test void refusesContradictoryAccountAndPaginationClaimsEvenInsideVerifiedEnvelope() {
        for (var field : List.of("\"corp_id\":\"other\"", "\"account_user_id\":\"other\"",
                "\"openConversationId\":\"other\"", "\"decryptFailed\":true",
                "\"identity\":{\"corp_id\":\"org\",\"user_id\":\"other\"}")) {
            assertThrows(InputFailure.class, () -> decode(page().replace("\"messages\"", field + ",\"messages\"")));
        }
        assertThrows(InputFailure.class, () -> decode(page().replace("\"order\"", "\"conversationId\":\"other\",\"order\"")));
        assertThrows(InputFailure.class, () -> decode("{\"paginationKnown\":false,\"data\":" + page() + "}"));
        assertThrows(InputFailure.class, () -> decode(page().replace("\"messages\"", "\"nextPageToken\":\"  \",\"messages\"")));
        assertEquals(InputFailure.Reason.LOGIN_REQUIRED, assertThrows(InputFailure.class, () ->
                decode(page().replace("\"messages\"", "\"authenticated\":false,\"messages\""))).reason());
    }

    @Test void strictLeftClosedRightOpenAndNoTimeNormalizationOrReversedEdits() throws Exception {
        String start = page().replaceFirst("\"createTime\":\"[^\"]+\"", "\"createTime\":\"2026-11-15T08:00:00+08:00\"");
        assertEquals(query.fromInclusive(), decode(start).messages().getFirst().createdAt());
        for (var value : List.of("2026-11-15T00:00:00+08:00", "2026-11-16T00:00:00Z",
                "2026-11-14T24:00:00Z", "2026-11-15T23:59:60Z")) {
            assertThrows(InputFailure.class, () -> decode(start.replace("2026-11-15T08:00:00+08:00", value)));
        }
        assertThrows(InputFailure.class, () -> decode(start.replace("\"messageId\"",
                "\"updateTime\":\"2026-11-14T23:59:59Z\",\"messageId\"")));
    }

    @Test void oneRowLimitIsCheckedBeforeCollapsingDuplicatesAndNeverImpliesCompletion() throws Exception {
        var more = page().replace("\"complete\":true,\"hasMore\":false",
                "\"complete\":false,\"hasMore\":true,\"nextPageToken\":\"continue\"");
        var result = decode(more);
        assertEquals(HistoryReader.Coverage.MORE, result.coverage());
        assertEquals(Optional.of("continue"), result.nextToken());
        var message = more.substring(more.indexOf("[{") + 1, more.indexOf("}]") + 1);
        var duplicate = more.replace(message, message + "," + message).replace("\"count\":1", "\"count\":2");
        assertThrows(InputFailure.class, () -> decode(duplicate));
        var second = new HistoryReader.Query(source, query.fromInclusive(), query.untilExclusive(), result.nextToken());
        assertThrows(InputFailure.class, () -> DwsHistoryDecoder.decodeVerified(
                new DwsHistoryReader.Reply(0, more), group, second, 1));
    }

    @Test void explicitConversationTypeOrNestedIdentityContradictionRejectsTheWholePage() throws Exception {
        var direct = new DwsBinding("org", "user", DwsBinding.Kind.DIRECT, "peer", "cid");
        for (String field : List.of("\"messages\"", "\"messageId\"", "\"order\"")) {
            var single = page().replace(field, "\"singleChat\":true," + field);
            var multiple = page().replace(field, "\"singleChat\":false," + field);
            assertEquals(1, decode(multiple).messages().size());
            assertEquals(1, DwsHistoryDecoder.decodeVerified(
                    new DwsHistoryReader.Reply(0, single), direct, query, 1).messages().size());
            assertThrows(InputFailure.class, () -> decode(single));
            assertThrows(InputFailure.class, () -> DwsHistoryDecoder.decodeVerified(
                    new DwsHistoryReader.Reply(0, multiple), direct, query, 1));
        }
        assertThrows(InputFailure.class, () -> decode(page().replace("\"count\"",
                "\"identity\":{\"corp_id\":\"org\",\"user_id\":\"user\",\"accountUserId\":\"other\"},\"count\"")));
    }

    @Test
    void emptyRequiresBoundProfileAndWindowAndDeclaredCoverage() throws Exception {
        String empty = page().split("\"messages\"")[0].replace("\"count\":1", "\"count\":0") + "\"messages\":[]}";
        assertTrue(decode(empty).messages().isEmpty());
        assertThrows(InputFailure.class, () -> decode(empty.replace("queryRange", "missing")));
        assertThrows(InputFailure.class, () -> DwsHistoryDecoder.decode(
                new DwsHistoryReader.Reply(0, empty), group, source));
    }
}
