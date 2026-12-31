import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Round-eight D synthetic event replay.
 *
 * <p>Strict UTF-8 JSONL, closed field set, no body/account/path/control-tree/URL
 * fields. Only reads local synthetic files named on the command line and writes
 * only the paths supplied by the lane entry script under target-round8/D.
 */
public final class ImReplay {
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

    private ImReplay() {}

    private static final class ReplayException extends Exception {
        private final String code;

        ReplayException(String code) {
            super(code);
            this.code = code;
        }
    }

    private record NumberValue(BigInteger value) {}

    private record EventObj(
            String platform, String channel, long session, long seq,
            String event, String id, String kind, long delayMs) {}

    private record StreamKey(String platform, String channel, long session) {
        String display() {
            return platform + "/" + channel + "/" + session;
        }
    }

    static final class Metrics {
        long events;
        long reminders;
        long baselines;
        long arrivals;
        long updates;
        long removes;
        long gaps;
        long revokes;
        long closes;
        long duplicates;
        long outOfOrder;
        long suppressed;
        long identityGaps;
        long unknownMutations;

        void add(Metrics other) {
            events += other.events;
            reminders += other.reminders;
            baselines += other.baselines;
            arrivals += other.arrivals;
            updates += other.updates;
            removes += other.removes;
            gaps += other.gaps;
            revokes += other.revokes;
            closes += other.closes;
            duplicates += other.duplicates;
            outOfOrder += other.outOfOrder;
            suppressed += other.suppressed;
            identityGaps += other.identityGaps;
            unknownMutations += other.unknownMutations;
        }
    }

    private static final class StreamState {
        boolean started;
        boolean closed;
        boolean revoked;
        long maxSeq;
        final Set<String> seen = new HashSet<>();
        final Metrics metrics = new Metrics();
    }

    /** Minimal strict JSON parser for one flat event object. */
    private static final class Parser {
        private final String text;
        private int position;

        Parser(String text) {
            this.text = text;
        }

        private void whitespace() {
            while (position < text.length()) {
                char c = text.charAt(position);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                    position++;
                } else {
                    return;
                }
            }
        }

        Object value() throws ReplayException {
            whitespace();
            if (position >= text.length()) throw new ReplayException("BAD_JSON");
            char c = text.charAt(position);
            if (c == '"') return string();
            if (c == '{') return object();
            if (c == '[') return array();
            if (c == '-' || (c >= '0' && c <= '9')) return number();
            if (text.startsWith("true", position)) {
                position += 4;
                return Boolean.TRUE;
            }
            if (text.startsWith("false", position)) {
                position += 5;
                return Boolean.FALSE;
            }
            if (text.startsWith("null", position)) {
                position += 4;
                return null;
            }
            throw new ReplayException("BAD_JSON");
        }

        private Map<String, Object> object() throws ReplayException {
            position++;
            LinkedHashMap<String, Object> result = new LinkedHashMap<>();
            whitespace();
            if (position < text.length() && text.charAt(position) == '}') {
                position++;
                return result;
            }
            while (true) {
                whitespace();
                if (position >= text.length() || text.charAt(position) != '"') {
                    throw new ReplayException("BAD_JSON");
                }
                String key = string();
                if (result.containsKey(key)) throw new ReplayException("DUPLICATE_FIELD");
                whitespace();
                if (position >= text.length() || text.charAt(position) != ':') {
                    throw new ReplayException("BAD_JSON");
                }
                position++;
                result.put(key, value());
                whitespace();
                if (position >= text.length()) throw new ReplayException("BAD_JSON");
                char c = text.charAt(position);
                if (c == ',') {
                    position++;
                    continue;
                }
                if (c == '}') {
                    position++;
                    return result;
                }
                throw new ReplayException("BAD_JSON");
            }
        }

        private List<Object> array() throws ReplayException {
            position++;
            ArrayList<Object> result = new ArrayList<>();
            whitespace();
            if (position < text.length() && text.charAt(position) == ']') {
                position++;
                return result;
            }
            while (true) {
                result.add(value());
                whitespace();
                if (position >= text.length()) throw new ReplayException("BAD_JSON");
                char c = text.charAt(position);
                if (c == ',') {
                    position++;
                    continue;
                }
                if (c == ']') {
                    position++;
                    return result;
                }
                throw new ReplayException("BAD_JSON");
            }
        }

        private String string() throws ReplayException {
            position++;
            StringBuilder result = new StringBuilder();
            while (position < text.length()) {
                char c = text.charAt(position++);
                if (c == '"') return result.toString();
                if (c < 0x20) throw new ReplayException("BAD_JSON");
                if (c != '\\') {
                    result.append(c);
                    continue;
                }
                if (position >= text.length()) throw new ReplayException("BAD_JSON");
                char escape = text.charAt(position++);
                switch (escape) {
                    case '"' -> result.append('"');
                    case '\\' -> result.append('\\');
                    case '/' -> result.append('/');
                    case 'b' -> result.append('\b');
                    case 'f' -> result.append('\f');
                    case 'n' -> result.append('\n');
                    case 'r' -> result.append('\r');
                    case 't' -> result.append('\t');
                    case 'u' -> {
                        if (position + 4 > text.length()) throw new ReplayException("BAD_JSON");
                        String hex = text.substring(position, position + 4);
                        position += 4;
                        try {
                            result.append((char) Integer.parseInt(hex, 16));
                        } catch (NumberFormatException bad) {
                            throw new ReplayException("BAD_JSON");
                        }
                    }
                    default -> throw new ReplayException("BAD_JSON");
                }
            }
            throw new ReplayException("BAD_JSON");
        }

        private NumberValue number() throws ReplayException {
            int start = position;
            if (text.charAt(position) == '-') position++;
            if (position >= text.length()) throw new ReplayException("BAD_JSON");
            char first = text.charAt(position);
            if (first == '0') {
                position++;
            } else if (first >= '1' && first <= '9') {
                while (position < text.length()
                        && text.charAt(position) >= '0' && text.charAt(position) <= '9') {
                    position++;
                }
            } else {
                throw new ReplayException("BAD_JSON");
            }
            if (position < text.length()) {
                char next = text.charAt(position);
                if (next == '.' || next == 'e' || next == 'E') throw new ReplayException("NON_INTEGER");
                if (next >= '0' && next <= '9') throw new ReplayException("BAD_JSON");
            }
            try {
                return new NumberValue(new BigInteger(text.substring(start, position)));
            } catch (NumberFormatException bad) {
                throw new ReplayException("BAD_JSON");
            }
        }

        void finish() throws ReplayException {
            whitespace();
            if (position != text.length()) throw new ReplayException("BAD_JSON");
        }
    }

    private static EventObj parseEventLine(String line) throws ReplayException {
        if (line.trim().isEmpty()) throw new ReplayException("BLANK_LINE");
        Parser parser = new Parser(line);
        Object root = parser.value();
        parser.finish();
        if (!(root instanceof Map<?, ?> map)) throw new ReplayException("NOT_OBJECT");
        for (Object key : map.keySet()) {
            if (!(key instanceof String name) || !FIELD_SET.contains(name)) {
                throw new ReplayException("UNKNOWN_FIELD");
            }
        }
        for (String field : FIELDS) {
            if (!map.containsKey(field)) throw new ReplayException("MISSING_FIELD");
        }
        long version = integer(map.get("v"));
        if (version != 1) throw new ReplayException("BAD_VERSION");
        String platform = string(map.get("platform"));
        if (!PLATFORMS.contains(platform)) throw new ReplayException("BAD_PLATFORM");
        String channel = string(map.get("channel"));
        if (!CHANNELS.contains(channel)) throw new ReplayException("BAD_CHANNEL");
        long session = positive(map.get("session"));
        long seq = positive(map.get("seq"));
        String event = string(map.get("event"));
        if (!EVENTS.contains(event)) throw new ReplayException("BAD_EVENT");
        String id = string(map.get("id"));
        String kind = string(map.get("kind"));
        long delay = integer(map.get("delayMs"));
        if (delay < 0) throw new ReplayException("OUT_OF_RANGE");
        if (MESSAGE_EVENTS.contains(event)) {
            if (!ID.matcher(id).matches()) throw new ReplayException("BAD_ID");
            if (!KINDS.contains(kind)) throw new ReplayException("BAD_KIND");
        } else {
            if (!id.isEmpty() || !"UNKNOWN".equals(kind)) {
                throw new ReplayException("BAD_CONTROL_FIELDS");
            }
        }
        return new EventObj(platform, channel, session, seq, event, id, kind, delay);
    }

    private static long integer(Object value) throws ReplayException {
        if (!(value instanceof NumberValue number)) throw new ReplayException("WRONG_TYPE");
        BigInteger raw = number.value();
        if (raw.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0
                || raw.compareTo(BigInteger.valueOf(Long.MIN_VALUE)) < 0) {
            throw new ReplayException("OUT_OF_RANGE");
        }
        return raw.longValue();
    }

    private static long positive(Object value) throws ReplayException {
        long parsed = integer(value);
        if (parsed <= 0) throw new ReplayException("OUT_OF_RANGE");
        return parsed;
    }

    private static String string(Object value) throws ReplayException {
        if (!(value instanceof String text)) throw new ReplayException("WRONG_TYPE");
        return text;
    }

    private static List<String> readLines(Path file) throws IOException, ReplayException {
        byte[] bytes = Files.readAllBytes(file);
        if (bytes.length == 0) throw new ReplayException("EMPTY_FILE");
        var decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        String text;
        try {
            text = decoder.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException bad) {
            throw new ReplayException("BAD_UTF8");
        }
        if (text.startsWith("\uFEFF")) throw new ReplayException("BAD_JSON");
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        if (text.endsWith("\n")) text = text.substring(0, text.length() - 1);
        if (text.isEmpty()) throw new ReplayException("EMPTY_FILE");
        String[] raw = text.split("\n", -1);
        List<String> lines = new ArrayList<>(raw.length);
        for (String line : raw) {
            if (line.trim().isEmpty()) throw new ReplayException("BLANK_LINE");
            lines.add(line);
        }
        return lines;
    }

    private static Map<StreamKey, Metrics> replayLines(List<String> lines) throws ReplayException {
        LinkedHashMap<StreamKey, StreamState> states = new LinkedHashMap<>();
        Map<String, String> channelByPlatformSession = new LinkedHashMap<>();
        for (String line : lines) {
            EventObj event = parseEventLine(line);
            String platformSession = event.platform() + "\u0000" + event.session();
            String known = channelByPlatformSession.putIfAbsent(platformSession, event.channel());
            if (known != null && !known.equals(event.channel())) {
                throw new ReplayException("CHANNEL_MIX");
            }
            StreamKey key = new StreamKey(event.platform(), event.channel(), event.session());
            StreamState state = states.computeIfAbsent(key, unused -> new StreamState());
            Metrics metrics = state.metrics;
            metrics.events++;
            if (event.seq() < state.maxSeq) metrics.outOfOrder++;
            if (event.seq() > state.maxSeq) state.maxSeq = event.seq();

            if ("BASELINE".equals(event.event())) {
                metrics.baselines++;
                state.started = true;
                state.closed = false;
                state.revoked = false;
                continue;
            }
            if (!state.started) throw new ReplayException("MISSING_BASELINE");
            if (state.closed) throw new ReplayException("EVENT_AFTER_CLOSE");
            switch (event.event()) {
                case "GAP" -> metrics.gaps++;
                case "REVOKE" -> {
                    metrics.revokes++;
                    state.revoked = true;
                }
                case "CLOSE" -> {
                    metrics.closes++;
                    state.closed = true;
                    state.revoked = false;
                }
                case "ARRIVE" -> {
                    metrics.arrivals++;
                    if (state.revoked) {
                        metrics.suppressed++;
                        state.seen.add(event.id());
                    } else if ("UNKNOWN".equals(event.kind())) {
                        metrics.identityGaps++;
                        state.seen.add(event.id());
                    } else if (state.seen.contains(event.id())) {
                        metrics.duplicates++;
                    } else {
                        state.seen.add(event.id());
                        metrics.reminders++;
                    }
                }
                case "UPDATE", "REMOVE" -> {
                    if ("UPDATE".equals(event.event())) metrics.updates++;
                    else metrics.removes++;
                    if (state.revoked) {
                        metrics.suppressed++;
                    } else if ("UNKNOWN".equals(event.kind())) {
                        metrics.identityGaps++;
                    } else if (!state.seen.contains(event.id())) {
                        metrics.unknownMutations++;
                        state.seen.add(event.id());
                    }
                }
                default -> throw new ReplayException("BAD_EVENT");
            }
        }
        LinkedHashMap<StreamKey, Metrics> result = new LinkedHashMap<>();
        for (Map.Entry<StreamKey, StreamState> entry : states.entrySet()) {
            result.put(entry.getKey(), entry.getValue().metrics);
        }
        return result;
    }

    private static Map<StreamKey, Metrics> replayFile(Path file) throws IOException, ReplayException {
        return replayLines(readLines(file));
    }

    private static String canonical(EventObj event) {
        return "{\"v\":1,\"platform\":\"" + event.platform()
                + "\",\"channel\":\"" + event.channel()
                + "\",\"session\":" + event.session()
                + ",\"seq\":" + event.seq()
                + ",\"event\":\"" + event.event()
                + "\",\"id\":\"" + event.id()
                + "\",\"kind\":\"" + event.kind()
                + "\",\"delayMs\":" + event.delayMs() + "}";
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

    private record ManifestRow(
            String file, String scenario, long expectedEvents, long expectedReminders) {}

    private static Map<String, ManifestRow> readManifest(Path manifest) throws IOException {
        List<String> lines = Files.readAllLines(manifest, StandardCharsets.UTF_8);
        if (lines.isEmpty()) throw new IllegalStateException("empty expected manifest");
        String header = lines.get(0);
        if (!header.equals("file\tscenario\texpectedEvents\texpectedReminders")) {
            throw new IllegalStateException("unexpected expected manifest header");
        }
        LinkedHashMap<String, ManifestRow> result = new LinkedHashMap<>();
        for (int index = 1; index < lines.size(); index++) {
            String line = lines.get(index);
            if (line.isEmpty()) continue;
            String[] parts = line.split("\t", -1);
            if (parts.length != 4) throw new IllegalStateException("bad expected manifest row");
            ManifestRow row = new ManifestRow(parts[0], parts[1],
                    Long.parseLong(parts[2]), Long.parseLong(parts[3]));
            if (result.put(row.file(), row) != null) {
                throw new IllegalStateException("duplicate expected manifest file");
            }
        }
        return result;
    }

    private static String metricsRow(String sequence, String source, StreamKey key, Metrics m) {
        return sequence + "\t" + source + "\t" + key.platform() + "\t" + key.channel()
                + "\t" + key.session() + "\t" + m.events + "\t" + m.reminders
                + "\t" + m.baselines + "\t" + m.arrivals + "\t" + m.updates
                + "\t" + m.removes + "\t" + m.gaps + "\t" + m.revokes
                + "\t" + m.closes + "\t" + m.duplicates + "\t" + m.outOfOrder
                + "\t" + m.suppressed + "\t" + m.identityGaps + "\t" + m.unknownMutations;
    }

    private static final String OUT_HEADER =
            "sequence\tsource\tplatform\tchannel\tsession\tevents\treminders\tbaselines\tarrivals"
            + "\tupdates\tremoves\tgaps\trevokes\tcloses\tduplicates\toutOfOrder\tsuppressed"
            + "\tidentityGaps\tunknownMutations";

    private static void generate(Path samples, Path eventsOut, Path expectedOut) throws Exception {
        Map<String, ManifestRow> manifest = readManifest(samples.resolve("expected.tsv"));
        List<Path> files = listJsonl(samples);
        Set<String> names = new LinkedHashSet<>();
        for (Path file : files) names.add(file.getFileName().toString());
        if (!names.equals(manifest.keySet())) {
            throw new IllegalStateException("sample files and expected manifest differ");
        }
        StringBuilder eventsText = new StringBuilder();
        StringBuilder table = new StringBuilder(OUT_HEADER).append('\n');
        int sequences = 0;
        long totalEvents = 0;
        long totalReminders = 0;
        long totalGaps = 0;
        for (Path file : files) {
            String name = file.getFileName().toString();
            ManifestRow expected = manifest.get(name);
            List<String> lines = readLines(file);
            Map<StreamKey, Metrics> replayed = replayLines(lines);
            if (replayed.size() != 1) {
                throw new IllegalStateException("sample file must contain exactly one sequence: " + name);
            }
            Map.Entry<StreamKey, Metrics> entry = replayed.entrySet().iterator().next();
            Metrics metrics = entry.getValue();
            if (metrics.events != expected.expectedEvents()
                    || metrics.reminders != expected.expectedReminders()) {
                throw new IllegalStateException("sample expected count mismatch: " + name);
            }
            for (String line : lines) {
                eventsText.append(canonical(parseEventLine(line))).append('\n');
            }
            table.append(metricsRow(expected.scenario(), name, entry.getKey(), metrics)).append('\n');
            sequences++;
            totalEvents += metrics.events;
            totalReminders += metrics.reminders;
            totalGaps += metrics.gaps;
        }
        Files.createDirectories(eventsOut.toAbsolutePath().getParent());
        Files.writeString(eventsOut, eventsText.toString(), StandardCharsets.UTF_8);
        Files.writeString(expectedOut, table.toString(), StandardCharsets.UTF_8);
        verify(eventsOut, expectedOut);
        System.out.println("REPLAY_GENERATE_OK sequences=" + sequences + " events=" + totalEvents
                + " reminders=" + totalReminders + " gaps=" + totalGaps);
    }

    private static Map<String, String[]> readOutputTable(Path expected) throws IOException {
        List<String> lines = Files.readAllLines(expected, StandardCharsets.UTF_8);
        if (lines.isEmpty() || !lines.get(0).equals(OUT_HEADER)) {
            throw new IllegalStateException("unexpected expected-reminders header");
        }
        LinkedHashMap<String, String[]> rows = new LinkedHashMap<>();
        for (int index = 1; index < lines.size(); index++) {
            if (lines.get(index).isEmpty()) continue;
            String[] parts = lines.get(index).split("\t", -1);
            if (parts.length != 19) throw new IllegalStateException("bad expected-reminders row");
            String key = parts[2] + "/" + parts[3] + "/" + parts[4];
            if (rows.put(key, parts) != null) {
                throw new IllegalStateException("duplicate expected-reminders key");
            }
        }
        return rows;
    }

    private static void verify(Path events, Path expected) throws Exception {
        Map<StreamKey, Metrics> replayed = replayFile(events);
        Map<String, String[]> table = readOutputTable(expected);
        if (replayed.size() != table.size()) {
            throw new IllegalStateException("replay sequence count does not match expected table");
        }
        long totalEvents = 0;
        long totalReminders = 0;
        for (Map.Entry<StreamKey, Metrics> entry : replayed.entrySet()) {
            String[] row = table.get(entry.getKey().display());
            if (row == null) throw new IllegalStateException("missing expected sequence");
            Metrics m = entry.getValue();
            String[] values = {
                Long.toString(m.events), Long.toString(m.reminders),
                Long.toString(m.baselines), Long.toString(m.arrivals),
                Long.toString(m.updates), Long.toString(m.removes),
                Long.toString(m.gaps), Long.toString(m.revokes),
                Long.toString(m.closes), Long.toString(m.duplicates),
                Long.toString(m.outOfOrder), Long.toString(m.suppressed),
                Long.toString(m.identityGaps), Long.toString(m.unknownMutations)
            };
            for (int index = 0; index < values.length; index++) {
                if (!values[index].equals(row[5 + index])) {
                    throw new IllegalStateException("replay metric differs from expected table");
                }
            }
            totalEvents += m.events;
            totalReminders += m.reminders;
        }
        System.out.println("REPLAY_VERIFY_OK sequences=" + replayed.size()
                + " events=" + totalEvents + " reminders=" + totalReminders);
    }

    private static void negative(Path directory, Path resultsOut) throws Exception {
        List<Path> files = listJsonl(directory);
        List<String> expectationLines = Files.readAllLines(
                directory.resolve("expected.tsv"), StandardCharsets.UTF_8);
        if (expectationLines.isEmpty()
                || !expectationLines.get(0).equals("file\tcategory")) {
            throw new IllegalStateException("unexpected negative expected header");
        }
        LinkedHashMap<String, String> expected = new LinkedHashMap<>();
        for (int index = 1; index < expectationLines.size(); index++) {
            String line = expectationLines.get(index);
            if (line.isEmpty()) continue;
            String[] parts = line.split("\t", -1);
            if (parts.length != 2) throw new IllegalStateException("bad negative expected row");
            if (expected.put(parts[0], parts[1]) != null) {
                throw new IllegalStateException("duplicate negative expectation");
            }
        }
        Set<String> names = new LinkedHashSet<>();
        for (Path file : files) names.add(file.getFileName().toString());
        if (!names.equals(expected.keySet())) {
            throw new IllegalStateException("negative files and expected manifest differ");
        }
        StringBuilder results = new StringBuilder("file\tcategory\texpected\tmatch\n");
        int matched = 0;
        for (Path file : files) {
            String name = file.getFileName().toString();
            String category;
            try {
                replayFile(file);
                category = "ACCEPTED";
            } catch (ReplayException rejected) {
                category = rejected.code;
            }
            boolean match = category.equals(expected.get(name));
            if (match) matched++;
            results.append(name).append('\t').append(category).append('\t')
                    .append(expected.get(name)).append('\t').append(match).append('\n');
        }
        Files.createDirectories(resultsOut.toAbsolutePath().getParent());
        Files.writeString(resultsOut, results.toString(), StandardCharsets.UTF_8);
        if (matched != files.size()) {
            throw new IllegalStateException("negative case rejected with unexpected category");
        }
        System.out.println("REPLAY_NEGATIVE_OK files=" + files.size()
                + " rejected=" + files.size() + " matched=" + matched);
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 4 && "generate".equals(args[0])) {
            generate(Path.of(args[1]), Path.of(args[2]), Path.of(args[3]));
            return;
        }
        if (args.length == 3 && "verify".equals(args[0])) {
            verify(Path.of(args[1]), Path.of(args[2]));
            return;
        }
        if (args.length == 3 && "negative".equals(args[0])) {
            negative(Path.of(args[1]), Path.of(args[2]));
            return;
        }
        throw new IllegalArgumentException("usage: generate|verify|negative ...");
    }
}
