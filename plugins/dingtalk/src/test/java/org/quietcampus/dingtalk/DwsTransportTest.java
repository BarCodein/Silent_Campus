package org.quietcampus.dingtalk;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** An actual JVM child verifies command arguments, fragments output, and simulates a login interruption. */
class DwsTransportTest {
    private static final SourceKey GROUP = new SourceKey("dingtalk", "offline", "group");
    private static final SourceKey DIRECT = new SourceKey("dingtalk", "offline", "direct");
    private static final String TOKEN = "页二 abc+/= & --file";

    public static final class Fixture {
        public static void main(String[] args) throws Exception {
            var input = List.of(args);
            List<String> common = List.of("chat", "+chat-messages", "--profile", "org:user");
            if (!input.subList(1, 5).equals(common) || !input.contains("--no-reactions")
                    || !input.contains("--format") || !input.contains("json") || System.in.read() != -1) {
                System.exit(7);
            }
            boolean group = input.get(5).equals("--group") && input.get(6).equals("cid-g");
            boolean direct = input.get(5).equals("--open-dingtalk-id") && input.get(6).equals("peer");
            if (group == direct) System.exit(7);
            boolean next = input.getLast().equals("--page-token=" + TOKEN);
            if (input.size() != (next ? 21 : 20)) System.exit(7);
            if ("expired".equals(args[0])) {
                System.out.print("{\"error\":{\"code\":\"login_required\"}}");
                System.exit(2);
            }
            boolean more = group && !next;
            var body = """
                    {"corpId":"org","accountUserId":"user","data":{
                      "conversationId":"%s","complete":%s,"hasMore":%s,"nextPageToken":"%s",
                      "messages":[{"messageId":"same","createTime":"2026-03-01T23:59:59Z",
                                    "messageType":"text","text":"%s"}]}}
                    """.formatted(group ? "cid-g" : "cid-d", !more, more, more ? TOKEN : "",
                            group ? "群聊📘" : "私聊🦆");
            var bytes = body.getBytes(StandardCharsets.UTF_8);
            System.err.println("synthetic diagnostic must not be decoded");
            for (int i = 0; i < bytes.length; i += 3) {
                System.out.write(bytes, i, Math.min(3, bytes.length - i));
                System.out.flush();
            }
        }
    }

    private static DingTalkInput transport(String mode) throws Exception {
        var java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
        String executable = (Files.exists(java) ? java : java.resolveSibling("java")).toString();
        String classes = Path.of(Fixture.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        var reader = new DwsHistoryReader(Map.of(
                GROUP, new DwsBinding("org", "user", DwsBinding.Kind.GROUP, "cid-g", "cid-g"),
                DIRECT, new DwsBinding("org", "user", DwsBinding.Kind.DIRECT, "peer", "cid-d")), command -> {
            var parts = new ArrayList<>(List.of(executable, "-cp", classes, Fixture.class.getName(), mode));
            parts.addAll(command.arguments());
            return DwsProcess.capture(new ProcessBuilder(parts), Duration.ofSeconds(10), 4096);
        });
        var clock = Clock.fixed(Instant.parse("2026-03-02T00:00:00Z"), ZoneOffset.UTC);
        return new DingTalkInput(reader, Set.of(GROUP, DIRECT), clock, CampusPlugin.Origin.DEMO);
    }

    @Test
    void processAndDecoderKeepConversationAliasesDistinctAcrossReauthentication() throws Exception {
        var original = transport("valid");
        var page = original.pull(GROUP, Optional.empty());
        assertTrue(page.hasMore());
        assertEquals("群聊📘", page.items().getFirst().body());
        var interrupted = transport("expired");
        var failure = assertThrows(InputFailure.class, () -> interrupted.pull(GROUP, page.nextCursor()));
        assertEquals(InputFailure.Reason.LOGIN_REQUIRED, failure.reason());
        var resumed = transport("valid");
        var last = resumed.pull(GROUP, page.nextCursor());
        assertEquals(page.items(), last.items());
        assertFalse(last.hasMore());
        assertThrows(InputFailure.class, () -> resumed.pull(DIRECT, page.nextCursor()));
        var direct = resumed.pull(DIRECT, Optional.empty()).items().getFirst();
        assertEquals("私聊🦆", direct.body());
        assertNotEquals(last.items().getFirst().key(), direct.key());
    }
}
