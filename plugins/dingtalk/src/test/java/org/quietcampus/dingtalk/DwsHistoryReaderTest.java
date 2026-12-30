package org.quietcampus.dingtalk;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.dingtalk.HistoryReader.*;

class DwsHistoryReaderTest {
    private static final SourceKey SOURCE = new SourceKey("dingtalk", "demo", "course");
    private static final DwsBinding GROUP = new DwsBinding("org", "sample-user",
            DwsBinding.Kind.GROUP, "cid-demo", "cid-demo");
    private static final Instant NOW = Instant.parse("2026-02-14T00:00:00Z");
    private static final String SAMPLE = """
            {"conversationId":"cid-demo","corpId":"org","accountUserId":"sample-user",
             "hasMore":false,"complete":true,"warnings":[],"failedCount":0,
             "messages":[{"messageId":"sample-1","messageType":"text","text":"示例📘",
             "createTime":"2026-02-13T22:00:00Z","updateTime":"2026-02-13T23:00:00Z"}]}
            """;

    private static DwsHistoryReader source(DwsHistoryReader.Runner runner) {
        return new DwsHistoryReader(Map.of(SOURCE, GROUP), runner);
    }

    private static Query query() {
        return new Query(SOURCE, NOW.minusSeconds(86400), NOW, Optional.empty());
    }

    private static Batch decode(String json, int code) throws Exception {
        return source(cmd -> new DwsHistoryReader.Reply(code, json)).read(query());
    }

    @Test
    void exactProfileAndSelectorSurvivePageSwitch() throws Exception {
        var commands = new ArrayList<DwsHistoryCommand>();
        var reader = source(cmd -> {
            commands.add(cmd);
            String body = commands.size() == 1 ? """
                    {"conversationId":"cid-demo","corpId":"org","accountUserId":"sample-user",
                     "messages":[],"hasMore":true,"complete":false,
                     "nextPageToken":"token:example+abc="}
                    """ : SAMPLE;
            return new DwsHistoryReader.Reply(0, body);
        });
        var plugin = new DingTalkInput(reader, Set.of(SOURCE), Clock.fixed(NOW, ZoneOffset.UTC),
                CampusPlugin.Origin.DEMO);
        var first = plugin.pull(SOURCE, Optional.empty());
        var last = plugin.pull(SOURCE, first.nextCursor());
        assertEquals("示例📘", last.items().getFirst().body());
        assertEquals(NOW.minusSeconds(3600).toEpochMilli(), last.items().getFirst().revision());
        var firstArgs = commands.getFirst().arguments();
        assertEquals(List.of("chat", "+chat-messages", "--profile", "org:sample-user",
                "--group", "cid-demo", "--start", "2026-02-13T00:00:00Z", "--end", NOW.toString(),
                "--order", "desc", "--limit", "50", "--no-reactions", "--format", "json",
                "--timeout", "15"), firstArgs);
        var next = commands.getLast().arguments();
        assertEquals(firstArgs, next.subList(0, next.size() - 1));
        assertEquals("--page-token=token:example+abc=", next.getLast());
        assertFalse(commands.getLast().toString().contains("token"));
        assertFalse(GROUP.toString().contains("sample-user"));
    }

    @Test
    void directPeerIsNotTheConversationId() throws Exception {
        var peer = new DwsBinding("org", "sample-user", DwsBinding.Kind.DIRECT, "peer", "cid-demo");
        var reader = new DwsHistoryReader(Map.of(SOURCE, peer), cmd -> {
            List<String> args = cmd.arguments();
            assertFalse(args.contains("--group"));
            assertEquals("peer", args.get(args.indexOf("--open-dingtalk-id") + 1));
            return new DwsHistoryReader.Reply(0, "\uFEFF{\"ok\":true,\"data\":" + SAMPLE + "}");
        });
        assertEquals(Coverage.COMPLETE, reader.read(query()).coverage());
    }

    @Test
    void manualConversationPollCannotInheritAPeerTokenOrRequestALargerPage() throws Exception {
        var direct = new DwsBinding("org", "sample-user", DwsBinding.Kind.DIRECT, "peer", "cid-demo");
        var path = Path.of("missing", "dws.exe").toAbsolutePath();
        var manual = DwsHistoryReader.oneDirectByConversation(path, SOURCE, direct);
        var normal = new DwsHistoryReader(path, Map.of(SOURCE, direct), 1);
        var window = HistoryWindow.resume(SOURCE, normal.bindingTag(SOURCE), Optional.empty(), NOW.toEpochMilli());
        var more = window.advance(new Batch(SOURCE, List.of(), Coverage.MORE, Optional.of("peer-next")));
        assertThrows(InputFailure.class, () -> HistoryWindow.resume(SOURCE, manual.bindingTag(SOURCE),
                Optional.of(more.cursor()), NOW.toEpochMilli()));
        assertThrows(InputFailure.class, () -> new DwsHistoryCommand(direct, query(), 2, true));
        var args = new DwsHistoryCommand(direct, query(), 1, true).arguments();
        assertEquals("1", args.get(args.indexOf("--limit") + 1));
        assertEquals("cid-demo", args.get(args.indexOf("--open-conversation-id") + 1));
        assertFalse(args.contains("--open-dingtalk-id"));
        assertFalse(args.contains("--group"));
    }

    @Test
    void productionExecutableCannotAccidentallyRunThroughTheDemoCatalog() {
        var real = new DwsHistoryReader(Path.of("missing", "dws.exe").toAbsolutePath(), Map.of(SOURCE, GROUP));
        assertTrue(real.requiresLiveAccount());
        assertThrows(IllegalArgumentException.class, () -> new DingTalkInput(real, Set.of(SOURCE),
                Clock.fixed(NOW, ZoneOffset.UTC), CampusPlugin.Origin.DEMO));
        assertEquals(CampusPlugin.Origin.LIVE, new DingTalkInput(real, Set.of(SOURCE),
                Clock.fixed(NOW, ZoneOffset.UTC), CampusPlugin.Origin.LIVE).origin());
    }

    @Test
    void sameAliasCannotResumeAfterChangingTheRemoteIdentity() throws Exception {
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        String recent = SAMPLE.replace("22:00:00", "23:55:00").replace("23:00:00", "23:59:00");
        var valid = source(cmd -> new DwsHistoryReader.Reply(0, recent));
        var adapter = new DingTalkInput(valid, Set.of(SOURCE), clock, CampusPlugin.Origin.DEMO);
        var saved = adapter.pull(SOURCE, Optional.empty()).nextCursor();
        assertTrue(saved.orElseThrow().startsWith("dt2-"));
        assertFalse(saved.orElseThrow().contains(GROUP.userId()));
        assertFalse(adapter.pull(SOURCE, saved).hasMore());
        var outsideOverlap = new DingTalkInput(source(cmd -> new DwsHistoryReader.Reply(0, SAMPLE)),
                Set.of(SOURCE), clock, CampusPlugin.Origin.DEMO);
        assertThrows(InputFailure.class, () -> outsideOverlap.pull(SOURCE, saved));

        for (var replacement : List.of(
                new DwsBinding("org2", "sample-user", DwsBinding.Kind.GROUP, "cid-demo", "cid-demo"),
                new DwsBinding("org", "new-user", DwsBinding.Kind.GROUP, "cid-demo", "cid-demo"),
                new DwsBinding("org", "sample-user", DwsBinding.Kind.GROUP, "new-id", "new-id"),
                new DwsBinding("org", "sample-user", DwsBinding.Kind.DIRECT, "peer", "cid-demo"))) {
            var reader = new DwsHistoryReader(Map.of(SOURCE, replacement), ignored -> {
                throw new AssertionError("Misrouted request");
            });
            var rebound = new DingTalkInput(reader, Set.of(SOURCE), clock, CampusPlugin.Origin.DEMO);
            var error = assertThrows(InputFailure.class, () -> rebound.pull(SOURCE, saved));
            assertEquals(InputFailure.Reason.INVALID_DATA, error.reason());
        }
        var old = new DingTalkInput(q -> new Batch(SOURCE, List.of(), Coverage.COMPLETE, Optional.empty()),
                Set.of(SOURCE), clock, CampusPlugin.Origin.DEMO);
        var unbound = old.pull(SOURCE, Optional.empty()).nextCursor();
        assertThrows(InputFailure.class, () -> adapter.pull(SOURCE, unbound));
        assertThrows(InputFailure.class, () -> old.pull(SOURCE, saved));
    }

    @Test void directReadsCannotBypassTheOneDayWindowOrMisreportUnreadableState() {
        var reader = source(cmd -> { throw new AssertionError("Unexpected invocation"); });
        for (var start : List.of(NOW, NOW.plusSeconds(1), NOW.minusSeconds(86400).minusNanos(1))) {
            var query = new Query(SOURCE, start, NOW, Optional.empty());
            assertThrows(InputFailure.class, () -> reader.read(query));
        }
        var unavailable = assertThrows(InputFailure.class,
                () -> decode("{\"error\":{\"code\":\"local_state_unreadable\"}}", 2));
        assertEquals(InputFailure.Reason.UNAVAILABLE, unavailable.reason());
    }

    @Test
    void absentRouteFailsBeforeProcessLaunch() {
        var unbound = new Query(new SourceKey("dingtalk", "other", "course"),
                query().fromInclusive(), NOW, Optional.empty());
        var reader = source(cmd -> { throw new AssertionError("Unexpected invocation"); });
        assertThrows(InputFailure.class, () -> reader.read(unbound));
        assertThrows(IllegalArgumentException.class,
                () -> new DwsHistoryReader(Path.of("dws.exe"), Map.of(SOURCE, GROUP)));
        assertThrows(IllegalArgumentException.class,
                () -> new DwsHistoryReader(Path.of("another.exe").toAbsolutePath(), Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new DwsHistoryReader(Path.of("").toAbsolutePath().getRoot(), Map.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "--output", "another,profile", "hidden\nargument", "x:y"})
    void rejectsInvalidProfile(String id) {
        assertThrows(IllegalArgumentException.class,
                () -> new DwsBinding(id, "a", DwsBinding.Kind.DIRECT, "peer", "conversation"));
    }

    @Test
    void rejectsTruncationWrongAccountOrInconsistentScope() {
        for (String broken : List.of(
                SAMPLE.replace("cid-demo", "cid-other"), SAMPLE.replace("sample-user", "another-user"),
                SAMPLE.replace("\"org\"", "\"other-org\""), SAMPLE.replace("\"failedCount\":0", "\"failedCount\":1"),
                SAMPLE.replace("\"warnings\":[]", "\"warnings\":[\"partial\"]"),
                SAMPLE.replace("\"warnings\":[]", "\"truncated\":true"),
                SAMPLE.replace("\"warnings\":[]", "\"decryptFailedCount\":1"),
                SAMPLE.replace("\"messageId\"", "\"conversationId\":\"cid-other\",\"messageId\""),
                SAMPLE.replace("\"complete\":true", "\"complete\":false"),
                SAMPLE.replace("\"complete\":true", "\"complete\":\"true\""),
                SAMPLE.replace("\"hasMore\":false", "\"hasMore\":true"),
                SAMPLE.replace("\"messageId\"", "\"missingId\""),
                SAMPLE.replace("2026-02-13T22:00:00Z", "bad time"),
                SAMPLE.replace("\"text\":\"示例📘\"", "\"text\":{}"),
                "[]", "{", "not-json", "{}")) {
            var failure = assertThrows(InputFailure.class, () -> decode(broken, 0));
            assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
            assertNull(failure.getCause());
        }
    }

    @Test
    void rejectsUnprovenAccountAndConflictingWrapperOrRowFailure() throws Exception {
        var noUser = SAMPLE.replace("\"accountUserId\":\"sample-user\",", "");
        var noOrg = SAMPLE.replace("\"corpId\":\"org\",", "");
        assertEquals(Coverage.COMPLETE, decode("{\"accountUserId\":\"sample-user\",\"data\":" + noUser + "}", 0)
                .coverage());
        for (var json : List.of(noUser, noOrg, "{\"complete\":false,\"data\":" + SAMPLE + "}",
                "{\"partial\":true,\"data\":" + SAMPLE + "}", "{\"code\":42,\"data\":" + SAMPLE + "}",
                SAMPLE.replace("\"messageId\"", "\"ok\":false,\"messageId\""),
                SAMPLE.replace("示例📘", "\\uD800"))) {
            assertEquals(InputFailure.Reason.INVALID_DATA, assertThrows(InputFailure.class,
                    () -> decode(json, 0)).reason());
        }
        var failure = assertThrows(InputFailure.class, () -> decode("{\"code\":\"login_required\"}", 0));
        assertEquals(InputFailure.Reason.LOGIN_REQUIRED, failure.reason());
    }

    @Test
    void repeatedIdentityOrPaginationFieldsCannotSilentlyOverrideEarlierValues() {
        for (var payload : List.of(
                SAMPLE.replace("\"accountUserId\"", "\"accountUserId\":\"other\",\"accountUserId\""),
                SAMPLE.replace("\"corpId\"", "\"corp\\u0049d\":\"other\",\"corpId\""),
                SAMPLE.replace("\"hasMore\"", "\"hasMore\":true,\"hasMore\""),
                SAMPLE.replace("\"messageId\"", "\"messageId\":\"earlier\",\"messageId\""),
                SAMPLE.replace("\"text\":\"示例📘\"", "\"text\":\"other\",\"text\":\"示例📘\""),
                SAMPLE.replace("\"warnings\":[]", "\"warnings\":[],\"extra\":" + "[".repeat(70) + "]".repeat(70)))) {
            assertThrows(InputFailure.class, () -> decode(payload, 0));
        }
    }

    @Test
    void bracesColonsEscapesAndReusedKeysOnOtherRowsAreValidMessageData() throws Exception {
        var json = SAMPLE.replace("示例📘", "示例📘:{\\\"a\\\": [1,2]}\\\\")
                .replace("\"warnings\":[]", "\"warnings\":[],\"extras\":[{\"row\":1},{\"row\":2}]");
        assertEquals("示例📘:{\"a\": [1,2]}\\", decode(json, 0).messages().getFirst().text());
    }

    @Test
    void classificationDoesNotLeakErrorText() {
        var auth = assertThrows(InputFailure.class,
                () -> decode("{\"error\":{\"code\":\"login_required\",\"message\":\"never log this\"}}", 2));
        assertEquals(InputFailure.Reason.LOGIN_REQUIRED, auth.reason());
        assertFalse(auth.toString().contains("never log"));
        var retry = assertThrows(InputFailure.class, () -> decode("{\"ok\":false,\"code\":\"request_timeout\"}", 0));
        assertEquals(InputFailure.Reason.UNAVAILABLE, retry.reason());
        assertThrows(InputFailure.class, () -> decode(SAMPLE, 1));
        assertFalse(new DwsHistoryReader.Reply(1, SAMPLE).toString().contains("示例"));
    }

    @Test
    void unknownTypesArePreservedWithoutAssumingADeadline() throws Exception {
        var json = SAMPLE.replace("\"messageType\":\"text\"", "\"messageType\":\"futureType\"")
                .replace("\"2026-02-13T22:00:00Z\"", Long.toString(NOW.minusSeconds(7200).toEpochMilli()));
        var row = decode(json, 0).messages().getFirst();
        assertEquals(Type.UNKNOWN, row.type());
        assertEquals("示例📘", row.text());
        assertEquals(NOW.minusSeconds(7200), row.createdAt());
    }
}
