import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Round-nine D synthetic event schema, independent line expectations and
 * strict negative checks. It never reads the host's output or runs the host.
 */
public final class ImR9 {
    private static final List<String> FIELDS = List.of(
            "v", "platform", "channel", "session", "seq", "event", "id", "kind", "delayMs");
    private static final Set<String> FIELD_SET = new LinkedHashSet<>(FIELDS);
    private static final Set<String> PLATFORMS = Set.of("QQ", "WEIXIN");
    private static final Set<String> CHANNELS = Set.of("UIA", "TOAST");
    private static final Set<String> EVENTS = Set.of(
            "BASELINE", "ARRIVE", "UPDATE", "REMOVE", "GAP", "REVOKE", "CLOSE");
    private static final Set<String> MESSAGE_EVENTS = Set.of("ARRIVE", "UPDATE", "REMOVE");
    private static final Set<String> KINDS = Set.of("DIRECT", "GROUP", "UNKNOWN");
    private static final Pattern ID = Pattern.compile("e[1-9][0-9]{0,30}");
    private static final Pattern INTEGER = Pattern.compile("0|[1-9][0-9]{0,18}");
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_LINE = 1024;
    private static final int MAX_ROWS = 10000;
    private static final String EXPECTED_HEADER = "row\tplatform\tchannel\tsession\tseq\talert";
    private static final String MANUAL_HEADER = "file\tline\talert";

    private ImR9() {}

    private static final class Bad extends Exception {
        final String code;

        Bad(String code) {
            super(code);
            this.code = code;
        }
    }

    private record Event(char platform, char channel, long session, long seq,
                         String event, String id, String kind, long delayMs) {
        String toJson() {
            return "{\"v\":1,\"platform\":\"" + (platform == 'Q' ? "QQ" : "WEIXIN")
                    + "\",\"channel\":\"" + (channel == 'U' ? "UIA" : "TOAST")
                    + "\",\"session\":" + session + ",\"seq\":" + seq
                    + ",\"event\":\"" + event + "\",\"id\":\"" + id
                    + "\",\"kind\":\"" + kind + "\",\"delayMs\":" + delayMs + "}";
        }
    }

    private static final class Token {
        final String type; // string, number, bool, null, object, array
        final String text;

        Token(String type, String text) {
            this.type = type;
            this.text = text;
        }
    }

    /** Flat JSON parser; nested objects/arrays are kept only as type tokens. */
    private static final class Parser {
        final String text;
        int pos;

        Parser(String text) {
            this.text = text;
        }

        private void ws() {
            while (pos < text.length()) {
                char c = text.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') pos++;
                else return;
            }
        }

        Token value() throws Bad {
            ws();
            if (pos >= text.length()) throw new Bad("BAD_JSON");
            char c = text.charAt(pos);
            if (c == '"') return new Token("string", string());
            if (c == '{') { skipObject(); return new Token("object", ""); }
            if (c == '[') { skipArray(); return new Token("array", ""); }
            if (c == '-' || (c >= '0' && c <= '9')) return new Token("number", number());
            if (text.startsWith("true", pos)) { pos += 4; return new Token("bool", "true"); }
            if (text.startsWith("false", pos)) { pos += 5; return new Token("bool", "false"); }
            if (text.startsWith("null", pos)) { pos += 4; return new Token("null", "null"); }
            throw new Bad("BAD_JSON");
        }

        Map<String, Token> rootObject() throws Bad {
            ws();
            if (pos >= text.length() || text.charAt(pos) != '{') throw new Bad("BAD_JSON");
            Map<String, Token> result = objectFields();
            ws();
            if (pos != text.length()) throw new Bad("BAD_JSON");
            return result;
        }

        private Map<String, Token> objectFields() throws Bad {
            pos++; // {
            LinkedHashMap<String, Token> result = new LinkedHashMap<>();
            ws();
            if (pos < text.length() && text.charAt(pos) == '}') {
                pos++;
                return result;
            }
            while (true) {
                ws();
                if (pos >= text.length() || text.charAt(pos) != '"') throw new Bad("BAD_JSON");
                String key = string();
                if (result.containsKey(key)) throw new Bad("DUPLICATE_FIELD");
                ws();
                if (pos >= text.length() || text.charAt(pos) != ':') throw new Bad("BAD_JSON");
                pos++;
                result.put(key, value());
                ws();
                if (pos >= text.length()) throw new Bad("BAD_JSON");
                char c = text.charAt(pos);
                if (c == ',') { pos++; continue; }
                if (c == '}') { pos++; return result; }
                throw new Bad("BAD_JSON");
            }
        }

        private void skipObject() throws Bad {
            pos++;
            ws();
            if (pos < text.length() && text.charAt(pos) == '}') { pos++; return; }
            while (true) {
                ws();
                if (pos >= text.length() || text.charAt(pos) != '"') throw new Bad("BAD_JSON");
                string();
                ws();
                if (pos >= text.length() || text.charAt(pos) != ':') throw new Bad("BAD_JSON");
                pos++;
                value();
                ws();
                if (pos >= text.length()) throw new Bad("BAD_JSON");
                char c = text.charAt(pos);
                if (c == ',') { pos++; continue; }
                if (c == '}') { pos++; return; }
                throw new Bad("BAD_JSON");
            }
        }

        private void skipArray() throws Bad {
            pos++;
            ws();
            if (pos < text.length() && text.charAt(pos) == ']') { pos++; return; }
            while (true) {
                value();
                ws();
                if (pos >= text.length()) throw new Bad("BAD_JSON");
                char c = text.charAt(pos);
                if (c == ',') { pos++; continue; }
                if (c == ']') { pos++; return; }
                throw new Bad("BAD_JSON");
            }
        }

        private String string() throws Bad {
            pos++;
            StringBuilder result = new StringBuilder();
            while (pos < text.length()) {
                char c = text.charAt(pos++);
                if (c == '"') return result.toString();
                if (c < 0x20) throw new Bad("BAD_JSON");
                if (c != '\\') { result.append(c); continue; }
                if (pos >= text.length()) throw new Bad("BAD_JSON");
                char e = text.charAt(pos++);
                switch (e) {
                    case '"' -> result.append('"');
                    case '\\' -> result.append('\\');
                    case '/' -> result.append('/');
                    case 'b' -> result.append('\b');
                    case 'f' -> result.append('\f');
                    case 'n' -> result.append('\n');
                    case 'r' -> result.append('\r');
                    case 't' -> result.append('\t');
                    case 'u' -> {
                        if (pos + 4 > text.length()) throw new Bad("BAD_JSON");
                        String hex = text.substring(pos, pos + 4);
                        pos += 4;
                        try { result.append((char) Integer.parseInt(hex, 16)); }
                        catch (NumberFormatException bad) { throw new Bad("BAD_JSON"); }
                    }
                    default -> throw new Bad("BAD_JSON");
                }
            }
            throw new Bad("BAD_JSON");
        }

        private String number() throws Bad {
            int start = pos;
            if (text.charAt(pos) == '-') pos++;
            if (pos >= text.length()) throw new Bad("BAD_JSON");
            char first = text.charAt(pos);
            if (first == '0') pos++;
            else if (first >= '1' && first <= '9') {
                while (pos < text.length() && text.charAt(pos) >= '0' && text.charAt(pos) <= '9') pos++;
            } else throw new Bad("BAD_JSON");
            if (pos < text.length()) {
                char next = text.charAt(pos);
                if (next == '.' || next == 'e' || next == 'E') throw new Bad("BAD_NUMBER");
                if (next >= '0' && next <= '9') throw new Bad("BAD_JSON");
            }
            return text.substring(start, pos);
        }
    }

    private static Event parseLine(String line) throws Bad {
        if (line.length() > MAX_LINE) throw new Bad("TOO_LARGE");
        if (line.trim().isEmpty()) throw new Bad("BAD_JSON");
        Parser parser = new Parser(line);
        Map<String, Token> map = parser.rootObject();
        for (String key : map.keySet()) {
            if (!FIELD_SET.contains(key)) throw new Bad("UNKNOWN_FIELD");
        }
        for (String field : FIELDS) {
            if (!map.containsKey(field)) throw new Bad("MISSING_FIELD");
        }
        long version = number(map.get("v"));
        if (version != 1) throw new Bad("BAD_VALUE");
        String platform = string(map.get("platform"));
        if (!PLATFORMS.contains(platform)) throw new Bad("BAD_VALUE");
        String channel = string(map.get("channel"));
        if (!CHANNELS.contains(channel)) throw new Bad("BAD_VALUE");
        long session = number(map.get("session"));
        long seq = number(map.get("seq"));
        if (session < 1 || seq < 1) throw new Bad("OUT_OF_RANGE");
        String event = string(map.get("event"));
        if (!EVENTS.contains(event)) throw new Bad("BAD_VALUE");
        String id = string(map.get("id"));
        String kind = string(map.get("kind"));
        long delay = number(map.get("delayMs"));
        if (delay < 0) throw new Bad("OUT_OF_RANGE");
        if (MESSAGE_EVENTS.contains(event)) {
            if (!ID.matcher(id).matches()) throw new Bad("BAD_ID");
            if (!KINDS.contains(kind)) throw new Bad("BAD_VALUE");
        } else if (!id.isEmpty() || !"UNKNOWN".equals(kind)) {
            throw new Bad("BAD_CONTROL_FIELDS");
        }
        return new Event(platform.equals("QQ") ? 'Q' : 'W',
                channel.equals("UIA") ? 'U' : 'T', session, seq, event, id, kind, delay);
    }

    private static String string(Token token) throws Bad {
        if (!"string".equals(token.type)) throw new Bad("WRONG_TYPE");
        return token.text;
    }

    private static long number(Token token) throws Bad {
        if (!"number".equals(token.type)) throw new Bad("WRONG_TYPE");
        if (!INTEGER.matcher(token.text).matches()) throw new Bad("BAD_NUMBER");
        try {
            BigInteger value = new BigInteger(token.text);
            if (value.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0) throw new Bad("OUT_OF_RANGE");
            return value.longValue();
        } catch (NumberFormatException bad) {
            throw new Bad("BAD_NUMBER");
        }
    }

    private static List<String> readLines(Path file) throws IOException, Bad {
        if (!Files.isRegularFile(file)) throw new Bad("BAD_JSON");
        byte[] bytes = Files.readAllBytes(file);
        if (bytes.length > MAX_BYTES) throw new Bad("TOO_LARGE");
        if (bytes.length == 0) throw new Bad("BAD_JSON");
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException bad) {
            throw new Bad("BAD_JSON");
        }
        if (text.startsWith("\uFEFF")) throw new Bad("BAD_JSON");
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        if (text.endsWith("\n")) text = text.substring(0, text.length() - 1);
        if (text.isEmpty()) throw new Bad("BAD_JSON");
        String[] raw = text.split("\n", -1);
        if (raw.length > MAX_ROWS) throw new Bad("TOO_LARGE");
        List<String> lines = new ArrayList<>(raw.length);
        for (String line : raw) {
            if (line.trim().isEmpty()) throw new Bad("BAD_JSON");
            lines.add(line);
        }
        return lines;
    }

    private static List<Event> parseBatch(Path file) throws IOException, Bad {
        List<String> lines = readLines(file);
        List<Event> events = new ArrayList<>();
        for (String line : lines) events.add(parseLine(line));
        validateEvents(events);
        if (events.isEmpty()) throw new Bad("BAD_JSON");
        return events;
    }

    private static void validateEvents(List<Event> events) throws Bad {
        Map<String, Character> channels = new HashMap<>();
        Set<String> closed = new HashSet<>();
        for (Event e : events) {
            String key = e.platform + ":" + e.session;
            Character previous = channels.putIfAbsent(key, e.channel);
            if (previous != null && previous != e.channel) throw new Bad("BAD_STREAM");
            if ("BASELINE".equals(e.event)) {
                closed.remove(key);
            } else {
                if (previous == null || closed.contains(key)) throw new Bad("BAD_STREAM");
                if ("CLOSE".equals(e.event)) closed.add(key);
            }
        }
    }

    private record PlatformState(
            long session, long highest, boolean missing, boolean stopped,
            Set<String> observed) {
        static PlatformState initial() {
            return new PlatformState(0, 0, false, false, new HashSet<>());
        }
    }

    private static int[] evaluate(List<Event> events) {
        Map<Character, PlatformState> states = new HashMap<>();
        int[] alerts = new int[events.size()];
        for (int index = 0; index < events.size(); index++) {
            Event e = events.get(index);
            PlatformState s = states.computeIfAbsent(e.platform, ignored -> PlatformState.initial());
            if (s.stopped) { alerts[index] = 0; continue; }
            if (e.session < s.session) { alerts[index] = 0; continue; }
            if (e.session > s.session) {
                s = new PlatformState(e.session, 0, true, false, new HashSet<>());
                states.put(e.platform, s);
            }
            if ("BASELINE".equals(e.event) && s.missing && e.seq <= s.highest) {
                alerts[index] = 0;
                continue;
            }
            long highest = Math.max(s.highest, e.seq);
            s = new PlatformState(s.session, highest, s.missing, s.stopped, s.observed);
            states.put(e.platform, s);
            switch (e.event) {
                case "REVOKE", "CLOSE" -> {
                    s.observed.clear();
                    states.put(e.platform, new PlatformState(s.session, s.highest, s.missing, true, s.observed));
                }
                case "GAP" -> states.put(e.platform,
                        new PlatformState(s.session, s.highest, true, s.stopped, s.observed));
                case "BASELINE" -> states.put(e.platform,
                        new PlatformState(s.session, s.highest, false, s.stopped, s.observed));
                default -> {
                    boolean fresh = s.observed.add(e.id);
                    int alert = 0;
                    if (!s.missing && !"UNKNOWN".equals(e.kind) && fresh && "ARRIVE".equals(e.event)) {
                        alert = 1;
                    }
                    alerts[index] = alert;
                }
            }
        }
        return alerts;
    }

    private static List<Path> listJsonl(Path directory) throws IOException {
        try (Stream<Path> stream = Files.list(directory)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".jsonl"))
                    .sorted((left, right) -> left.getFileName().toString()
                            .compareTo(right.getFileName().toString()))
                    .toList();
        }
    }

    private static Map<String, Map<Integer, Integer>> readManualExpected(Path path)
            throws IOException, Bad {
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        if (lines.isEmpty() || !lines.get(0).equals(MANUAL_HEADER)) throw new Bad("BAD_EXPECTED");
        Map<String, Map<Integer, Integer>> result = new LinkedHashMap<>();
        for (int i = 1; i < lines.size(); i++) {
            if (lines.get(i).isEmpty()) continue;
            String[] parts = lines.get(i).split("\t", -1);
            if (parts.length != 3) throw new Bad("BAD_EXPECTED");
            int line;
            int alert;
            try {
                line = Integer.parseInt(parts[1]);
                alert = Integer.parseInt(parts[2]);
            } catch (NumberFormatException bad) {
                throw new Bad("BAD_EXPECTED");
            }
            if (alert != 0 && alert != 1) throw new Bad("BAD_EXPECTED");
            Map<Integer, Integer> byLine = result.computeIfAbsent(parts[0], ignored -> new HashMap<>());
            if (byLine.put(line, alert) != null) throw new Bad("BAD_EXPECTED");
        }
        return result;
    }

    private static void generate(Path samples, Path eventsOut, Path expectedOut)
            throws Exception {
        Map<String, Map<Integer, Integer>> manual = readManualExpected(samples.resolve("expected.tsv"));
        List<Path> files = listJsonl(samples);
        Set<String> names = new LinkedHashSet<>();
        for (Path file : files) names.add(file.getFileName().toString());
        if (!names.equals(manual.keySet())) throw new Bad("BAD_EXPECTED");
        var eventsText = new StringBuilder();
        var expectedText = new StringBuilder(EXPECTED_HEADER).append('\n');
        // The independent manifest is per sample file/line; stream semantics are
        // evaluated across the full concatenation, never fed by host output.
        List<Event> allEvents = new ArrayList<>();
        List<String> allFiles = new ArrayList<>();
        List<Integer> allLines = new ArrayList<>();
        List<Integer> allManual = new ArrayList<>();
        for (Path file : files) {
            String name = file.getFileName().toString();
            List<String> rawLines = readLines(file);
            Map<Integer, Integer> expected = manual.get(name);
            if (expected.size() != rawLines.size()) throw new Bad("BAD_EXPECTED");
            for (int i = 0; i < rawLines.size(); i++) {
                Event e = parseLine(rawLines.get(i));
                Integer alert = expected.get(i + 1);
                if (alert == null) throw new Bad("BAD_EXPECTED");
                allEvents.add(e);
                allFiles.add(name);
                allLines.add(i + 1);
                allManual.add(alert);
            }
        }
        validateEvents(allEvents);
        int[] computed = evaluate(allEvents);
        Map<Character, Character> platformChannels = new HashMap<>();
        int row = 0;
        int totalAlerts = 0;
        for (int i = 0; i < allEvents.size(); i++) {
                Event e = allEvents.get(i);
                Character prior = platformChannels.putIfAbsent(e.platform, e.channel);
                if (prior != null && prior != e.channel) throw new Bad("PLATFORM_CHANNEL_CHANGED");
                if (allManual.get(i) != computed[i]) throw new Bad("EXPECTED_MISMATCH");
                row++;
                eventsText.append(e.toJson()).append('\n');
                String platform = e.platform == 'Q' ? "QQ" : "WEIXIN";
                String channel = e.channel == 'U' ? "UIA" : "TOAST";
                expectedText.append(row).append('\t').append(platform).append('\t')
                        .append(channel).append('\t').append(e.session).append('\t')
                        .append(e.seq).append('\t').append(computed[i]).append('\n');
                totalAlerts += computed[i];
        }
        Files.createDirectories(eventsOut.toAbsolutePath().getParent());
        Files.writeString(eventsOut, eventsText.toString(), StandardCharsets.UTF_8);
        Files.writeString(expectedOut, expectedText.toString(), StandardCharsets.UTF_8);
        System.out.println("R9_EVENTS_OK files=" + files.size() + " rows=" + row
                + " alerts=" + totalAlerts);
    }

    private static void verify(Path eventsFile, Path expectedFile) throws Exception {
        List<Event> events = parseBatch(eventsFile);
        Map<Character, Character> platformChannels = new HashMap<>();
        for (Event e : events) {
            Character prior = platformChannels.putIfAbsent(e.platform, e.channel);
            if (prior != null && prior != e.channel) throw new Bad("PLATFORM_CHANNEL_CHANGED");
        }
        List<String> expected = Files.readAllLines(expectedFile, StandardCharsets.UTF_8);
        if (expected.isEmpty() || !expected.get(0).equals(EXPECTED_HEADER)) {
            throw new Bad("BAD_EXPECTED");
        }
        if (expected.size() - 1 != events.size()) throw new Bad("BAD_EXPECTED");
        int[] alerts = evaluate(events);
        int total = 0;
        for (int i = 0; i < events.size(); i++) {
            Event e = events.get(i);
            String[] cells = expected.get(i + 1).split("\t", -1);
            if (cells.length != 6) throw new Bad("BAD_EXPECTED");
            String platform = e.platform == 'Q' ? "QQ" : "WEIXIN";
            String channel = e.channel == 'U' ? "UIA" : "TOAST";
            if (!cells[0].equals(Integer.toString(i + 1)) || !cells[1].equals(platform)
                    || !cells[2].equals(channel) || !cells[3].equals(Long.toString(e.session))
                    || !cells[4].equals(Long.toString(e.seq))
                    || !cells[5].equals(Integer.toString(alerts[i]))) {
                throw new Bad("EXPECTED_MISMATCH");
            }
            total += alerts[i];
        }
        System.out.println("R9_VERIFY_OK rows=" + events.size() + " alerts=" + total);
    }

    private record NegativeRow(String file, String expectedCode, String actualCode) {}

    private static void negative(Path dir, Path resultsOut) throws Exception {
        List<Path> files = listJsonl(dir);
        List<String> manifest = Files.readAllLines(dir.resolve("expected.tsv"), StandardCharsets.UTF_8);
        if (manifest.isEmpty() || !manifest.get(0).equals("file\tcategory")) {
            throw new Bad("BAD_EXPECTED");
        }
        LinkedHashMap<String, String> expected = new LinkedHashMap<>();
        for (int i = 1; i < manifest.size(); i++) {
            if (manifest.get(i).isEmpty()) continue;
            String[] parts = manifest.get(i).split("\t", -1);
            if (parts.length != 2) throw new Bad("BAD_EXPECTED");
            if (expected.put(parts[0], parts[1]) != null) throw new Bad("BAD_EXPECTED");
        }
        Set<String> names = new LinkedHashSet<>();
        for (Path f : files) names.add(f.getFileName().toString());
        if (!names.equals(expected.keySet())) throw new Bad("BAD_EXPECTED");
        List<NegativeRow> rows = new ArrayList<>();
        int matched = 0;
        for (Path file : files) {
            String name = file.getFileName().toString();
            String actual;
            try {
                parseBatch(file);
                actual = "ACCEPTED";
            } catch (Bad bad) {
                actual = bad.code;
            }
            boolean ok = actual.equals(expected.get(name));
            if (ok) matched++;
            rows.add(new NegativeRow(name, expected.get(name), actual));
        }
        var text = new StringBuilder("file\tcategory\texpected\tmatch\n");
        for (NegativeRow row : rows) {
            text.append(row.file).append('\t').append(row.actualCode).append('\t')
                    .append(row.expectedCode).append('\t').append(row.expectedCode.equals(row.actualCode))
                    .append('\n');
        }
        Files.createDirectories(resultsOut.toAbsolutePath().getParent());
        Files.writeString(resultsOut, text.toString(), StandardCharsets.UTF_8);
        if (matched != files.size()) throw new Bad("NEGATIVE_MISMATCH");
        System.out.println("R9_NEGATIVE_OK files=" + files.size()
                + " rejected=" + files.size() + " matched=" + matched);
    }

    public static void main(String[] args) throws Exception {
        try {
            if (args.length == 4 && args[0].equals("generate")) {
                generate(Path.of(args[1]), Path.of(args[2]), Path.of(args[3]));
            } else if (args.length == 3 && args[0].equals("verify")) {
                verify(Path.of(args[1]), Path.of(args[2]));
            } else if (args.length == 3 && args[0].equals("negative")) {
                negative(Path.of(args[1]), Path.of(args[2]));
            } else {
                throw new IllegalArgumentException("usage");
            }
        } catch (Bad bad) {
            System.err.println("R9_FAILED reason=" + bad.code);
            System.exit(1);
        } catch (Exception error) {
            System.err.println("R9_FAILED reason=" + error.getClass().getSimpleName());
            System.exit(1);
        }
    }
}
