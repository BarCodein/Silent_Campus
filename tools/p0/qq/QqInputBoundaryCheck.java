import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Offline, synthetic QQ observations only. Never opens the clipboard, network, or local files.
 * No real QQ export format, application ID or toast wording is assumed here.
 */
public final class QqInputBoundaryCheck {
    enum Route { WINDOWS_PREVIEW, USER_TEXT, BOT_GROUP, BOT_DIRECT }
    enum Outcome { NEW, UPDATED, REPLAY, CHECK_ORIGINAL, REJECTED }

    // One key identifies an observation within its source, not an underlying school task.
    record Key(Route route, String account, String context, String id) {}
    record Observation(Key key, String text) {}

    static final class Replay {
        private final Map<Key, String> seen = new HashMap<>();

        Outcome accept(Observation observation) {
            String previous = seen.put(observation.key(), observation.text());
            if (previous == null) return Outcome.NEW;
            return previous.equals(observation.text()) ? Outcome.REPLAY : Outcome.UPDATED;
        }
    }

    // Example heuristics for this fixture, not an exhaustive QQ notification classifier.
    private static final Pattern SUMMARY = Pattern.compile(
            "(?:你有|收到)?\\s*\\d+\\s*条(?:新)?消息|\\[消息已隐藏\\]|\\[图片\\]");

    // Consume the ordered list of WinRT text elements after the app allowlist check.
    // Never treat the display title as an authenticated teacher identity.
    static Outcome preview(Replay replay, String account, String app, int osId,
                           long created, List<String> elements) {
        if (elements.size() < 2) return Outcome.CHECK_ORIGINAL;
        String body = String.join("\n", elements.subList(1, elements.size())).strip();
        if (body.isBlank() || SUMMARY.matcher(body).matches()
                || body.endsWith("…") || body.endsWith("...")) return Outcome.CHECK_ORIGINAL;
        Key key = new Key(Route.WINDOWS_PREVIEW, account, app, osId + "/" + created);
        return replay.accept(new Observation(key, String.join("\n", elements)));
    }

    // A user-supplied, explicitly selected plain-text excerpt. Never infer message IDs,
    // senders, timestamps, group membership or completeness from its textual layout.
    static String decode(byte[] bytes) throws CharacterCodingException {
        boolean utf16 = bytes.length >= 2 && ((bytes[0] == -1 && bytes[1] == -2)
                || (bytes[0] == -2 && bytes[1] == -1));
        String text = (utf16 ? StandardCharsets.UTF_16 : StandardCharsets.UTF_8)
                .newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        if (text.indexOf('\0') >= 0 || text.isBlank()) throw new IllegalArgumentException();
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    static Outcome excerpt(Replay replay, String account, String selectionId, byte[] bytes) {
        try {
            return replay.accept(new Observation(new Key(Route.USER_TEXT, account,
                    "explicit-selection", selectionId), decode(bytes)));
        } catch (CharacterCodingException | IllegalArgumentException badInput) {
            return Outcome.REJECTED;
        }
    }

    private static int passed;
    static void verify(String scenario, Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError(scenario);
        System.out.println("PASS " + scenario);
        passed++;
    }

    public static void main(String[] args) throws CharacterCodingException {
        Replay replay = new Replay();
        String account = "fixture-A";
        String app = "synthetic.qq";
        String title = "课程群";
        String text = "课程群\n周五交报告\n请核对截止时间 📚";
        List<String> lines = text.lines().toList();
        verify("visible-preview", Outcome.NEW, preview(replay, account, app, 8, 100, lines));
        verify("exact-repeat", Outcome.REPLAY, preview(replay, account, app, 8, 100, lines));
        verify("changed-text-same-toast", Outcome.UPDATED,
                preview(replay, account, app, 8, 100, List.of(title, "改为周六")));
        verify("reused-os-id", Outcome.NEW, preview(replay, account, app, 8, 101, lines));
        verify("other-account", Outcome.NEW, preview(replay, "fixture-B", app, 8, 101, lines));
        for (String hidden : List.of("", "你有 3 条新消息", "[图片]", "[消息已隐藏]", "周五…", "周五...")) {
            verify("require-original", Outcome.CHECK_ORIGINAL,
                    preview(replay, account, app, 9, 102, List.of(title, hidden)));
        }
        verify("only-title", Outcome.CHECK_ORIGINAL, preview(replay, account, app, 9, 102, List.of(title)));
        verify("later-visible", Outcome.NEW, preview(replay, account, app, 9, 102, lines));

        byte[] selected = ("\uFEFF" + text.replace("\n", "\r\n")).getBytes(StandardCharsets.UTF_8);
        verify("utf8-bom-lines-and-emoji", text, decode(selected));
        verify("manual-copy-not-toast", Outcome.NEW, excerpt(replay, account, "8/100", selected));
        verify("same-selection-utf16-bom", Outcome.REPLAY,
                excerpt(replay, account, "8/100", text.getBytes(StandardCharsets.UTF_16)));
        verify("bad-encoding", Outcome.REJECTED, excerpt(replay, account, "bad", new byte[]{(byte) 0xff}));
        verify("nul-byte", Outcome.REJECTED, excerpt(replay, account, "bad", new byte[]{65, 0, 66}));
        verify("empty", Outcome.REJECTED, excerpt(replay, account, "bad", new byte[0]));

        // Deliberately reuse the identifier and text. These must remain separate pieces of evidence.
        Key group = new Key(Route.BOT_GROUP, account, app, "8/101");
        Key direct = new Key(Route.BOT_DIRECT, account, app, "8/101");
        verify("bot-group-not-toast", Outcome.NEW, replay.accept(new Observation(group, text)));
        verify("bot-direct-not-group", Outcome.NEW, replay.accept(new Observation(direct, text)));
        verify("bot-redelivery", Outcome.REPLAY, replay.accept(new Observation(direct, text)));
        System.out.println("Synthetic cases passed: " + passed);
    }
}
