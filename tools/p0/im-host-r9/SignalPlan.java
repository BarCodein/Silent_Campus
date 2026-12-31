package org.quietcampus.app;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;

import static org.quietcampus.app.ImEvent.*;

/** An expectation is tied to its position, not just to a total or a sequence number. */
record SignalPlan(ImEvent event, boolean alert) {
    static int checkNegatives(Path directory) throws IOException {
        if (Files.isSymbolicLink(directory)) throw new IOException("Linked input");
        Path manifest = directory.resolve("expected.tsv");
        if (!Files.isRegularFile(manifest, LinkOption.NOFOLLOW_LINKS) || Files.size(manifest) > 64 * 1024)
            throw new IOException("Missing negative manifest");
        var lines = Files.readAllLines(manifest);
        if (lines.size() < 2 || !lines.getFirst().equals("file\tcategory"))
            throw new IllegalArgumentException("Invalid manifest");
        var files = new HashSet<String>();
        for (String line : lines.subList(1, lines.size())) {
            if (!line.matches("[a-zA-Z0-9_-]+[.]jsonl\t[A-Z0-9_]+")) throw new IllegalArgumentException("Invalid entry");
            String name = line.substring(0, line.indexOf('\t'));
            if (!files.add(name)) throw new IllegalArgumentException("Duplicate entry");
            Path input = directory.resolve(name);
            if (!Files.isRegularFile(input, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing case");
            try {
                ImEvent.batch(input);
            } catch (IllegalArgumentException rejected) {
                continue;
            }
            throw new AssertionError("Bad event accepted at case " + files.size());
        }
        try (var stream = Files.list(directory)) {
            if (stream.filter(p -> p.toString().endsWith(".jsonl")).count() != files.size())
                throw new IllegalArgumentException("Unlisted case");
        }
        return files.size();
    }

    static List<SignalPlan> load(Path directory) throws IOException {
        if (Files.isSymbolicLink(directory)) throw new IOException("Linked input");
        var events = ImEvent.batch(directory.resolve("events.jsonl"));
        Path file = directory.resolve("expected.tsv");
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing plan");
        try (InputStream stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = stream.readNBytes(1024 * 1024 + 1);
            if (bytes.length > 1024 * 1024) throw new IOException("Oversize plan");
            return pair(events, new String(bytes, StandardCharsets.UTF_8).lines().toList());
        }
    }

    static List<SignalPlan> pair(List<ImEvent> events, List<String> lines) {
        if (events.isEmpty() || lines.size() != events.size() + 1 ||
                !"row\tplatform\tchannel\tsession\tseq\talert".equals(lines.getFirst())) {
            throw new IllegalArgumentException("Unexpected plan");
        }
        var result = new ArrayList<SignalPlan>();
        var routes = new EnumMap<App, Channel>(App.class);
        for (int i = 0; i < events.size(); i++) {
            var e = events.get(i);
            Channel previous = routes.putIfAbsent(e.platform(), e.channel());
            if (previous != null && previous != e.channel()) {
                throw new IllegalArgumentException("Multiple channels for one platform");
            }
            var prefix = (i + 1) + "\t" + e.platform() + "\t" + e.channel() + "\t" + e.session() + "\t" + e.seq() + "\t";
            String line = lines.get(i + 1);
            if (!line.equals(prefix + "0") && !line.equals(prefix + "1")) {
                throw new IllegalArgumentException("Invalid plan at row " + (i + 1));
            }
            result.add(new SignalPlan(e, line.endsWith("1")));
        }
        return List.copyOf(result);
    }

    static List<SignalPlan> synthetic() {
        var result = new ArrayList<SignalPlan>();
        for (App app : App.values()) {
            var kind = app == App.QQ ? Kind.GROUP : Kind.DIRECT;
            add(result, app, 1, 1, Event.BASELINE, "", Kind.UNKNOWN, false);
            add(result, app, 1, 2, Event.ARRIVE, "e1", kind, true);
            add(result, app, 1, 3, Event.UPDATE, "e1", kind, false);
            add(result, app, 1, 2, Event.ARRIVE, "e1", kind, false);
            add(result, app, 1, 4, Event.UPDATE, "e2", kind, false);
            add(result, app, 1, 5, Event.ARRIVE, "e2", kind, false);
            add(result, app, 1, 6, Event.GAP, "", Kind.UNKNOWN, false);
            add(result, app, 1, 7, Event.ARRIVE, "e3", kind, false);
            add(result, app, 1, 5, Event.BASELINE, "", Kind.UNKNOWN, false);
            add(result, app, 1, 8, Event.BASELINE, "", Kind.UNKNOWN, false);
            add(result, app, 1, 9, Event.ARRIVE, "e3", kind, false);
            add(result, app, 1, 10, Event.ARRIVE, "e4", Kind.UNKNOWN, false);
            add(result, app, 1, 11, Event.ARRIVE, "e4", kind, false);
            add(result, app, 1, 12, Event.REMOVE, "e6", kind, false);
            add(result, app, 1, 13, Event.ARRIVE, "e6", kind, false);
            add(result, app, 2, 1, Event.BASELINE, "", Kind.UNKNOWN, false);
            add(result, app, 1, 12, Event.ARRIVE, "e5", kind, false);
            add(result, app, 2, 2, Event.ARRIVE, "e1", kind, true);
            add(result, app, 2, 3, app == App.QQ ? Event.CLOSE : Event.REVOKE, "", Kind.UNKNOWN, false);
            add(result, app, 3, 1, Event.BASELINE, "", Kind.UNKNOWN, false);
            add(result, app, 3, 2, Event.ARRIVE, "e2", kind, false);
        }
        return List.copyOf(result);
    }

    private static void add(List<SignalPlan> result, App app, int session, int seq, Event event,
                            String id, Kind kind, boolean alert) {
        result.add(new SignalPlan(new ImEvent(app, Channel.UIA, session, seq, event, id, kind, 0), alert));
    }
}
