package org.quietcampus.app;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** 合成回放边界。先校验整批，坏行绝不部分投递，也不将输入拼入异常。 */
record ImEvent(App platform, Channel channel, long session, long seq, Event event, String id, Kind kind, long delayMs) {
    enum App { QQ, WEIXIN }
    enum Channel { UIA, TOAST }
    enum Event { BASELINE, ARRIVE, UPDATE, REMOVE, GAP, REVOKE, CLOSE }
    enum Kind { DIRECT, GROUP, UNKNOWN }

    private static final Set<String> STRINGS = Set.of("platform", "channel", "event", "id", "kind");
    private static final Set<String> NUMBERS = Set.of("v", "session", "seq", "delayMs");
    private static final Pattern INTEGER = Pattern.compile("0|[1-9][0-9]{0,18}");
    private static final Pattern ID = Pattern.compile("e[1-9][0-9]{0,30}");
    private static final int MAX_BYTES = 2 * 1024 * 1024;

    ImEvent {
        boolean control = switch (event) {
            case BASELINE, GAP, REVOKE, CLOSE -> true;
            default -> false;
        };
        if (platform == null || channel == null || kind == null || session < 1 || seq < 1 || delayMs < 0
                || (control ? !id.isEmpty() || kind != Kind.UNKNOWN : !ID.matcher(id).matches())) {
            throw invalid();
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid synthetic event");
    }

    static List<ImEvent> batch(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw invalid();
        try (var in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = in.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw invalid();
            String data = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            if (data.startsWith("\uFEFF")) throw invalid();
            var rows = new ArrayList<ImEvent>();
            try (var lines = data.lines()) {
                lines.forEachOrdered(line -> {
                    if (rows.size() >= 10000) throw invalid();
                    rows.add(parse(line));
                });
            }
            if (rows.isEmpty()) throw invalid();
            validateStreams(rows);
            return List.copyOf(rows);
        }
    }

    private static void validateStreams(List<ImEvent> rows) {
        record Key(App app, long session) {}
        var channels = new HashMap<Key, Channel>();
        var closed = new java.util.HashSet<Key>();
        for (var row : rows) {
            var key = new Key(row.platform, row.session);
            Channel previous = channels.putIfAbsent(key, row.channel);
            if (previous != null && previous != row.channel) throw invalid();
            if (row.event == Event.BASELINE) {
                closed.remove(key);
            } else {
                if (previous == null || closed.contains(key)) throw invalid();
                if (row.event == Event.CLOSE) closed.add(key);
            }
        }
    }

    static ImEvent parse(String line) {
        if (line.length() > 1024) throw invalid();
        try (var json = new JsonReader(new StringReader(line))) {
            json.setStrictness(Strictness.STRICT);
            json.beginObject();
            var fields = new HashMap<String, String>();
            while (json.hasNext()) {
                String name = json.nextName();
                if (fields.containsKey(name)) throw invalid();
                if (STRINGS.contains(name) && json.peek() == JsonToken.STRING) {
                    fields.put(name, json.nextString());
                } else if (NUMBERS.contains(name) && json.peek() == JsonToken.NUMBER) {
                    String value = json.nextString();
                    if (!INTEGER.matcher(value).matches()) throw invalid();
                    fields.put(name, value);
                } else {
                    throw invalid();
                }
            }
            json.endObject();
            if (json.peek() != JsonToken.END_DOCUMENT || fields.size() != STRINGS.size() + NUMBERS.size()
                    || !"1".equals(fields.get("v"))) throw invalid();
            return new ImEvent(App.valueOf(fields.get("platform")), Channel.valueOf(fields.get("channel")),
                    Long.parseLong(fields.get("session")), Long.parseLong(fields.get("seq")),
                    Event.valueOf(fields.get("event")), fields.get("id"), Kind.valueOf(fields.get("kind")),
                    Long.parseLong(fields.get("delayMs")));
        } catch (IOException | IllegalStateException | IllegalArgumentException badInput) {
            throw invalid();
        }
    }
}
