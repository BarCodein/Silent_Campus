import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Independent comparison of the mutation plan/truth with observer evidence. */
public final class ImStats {
    private ImStats() {}

    private record PlanRow(int step, int atMs, String action, String arg1, String arg2, String arg3) {}
    private record TruthRow(int step, int atMs, String action, String arg1, String arg2, String arg3, Instant actual) {}
    private record Arrival(String id, String kind) {}
    private record Callback(String kind, Instant utc, String detail) {}
    private record Detection(Instant utc, String id, String kind, String window) {}

    private static final class MethodStats {
        String method;
        String pass;
        String platform;
        String hitUnit;
        int truthArrivalEvents;
        int truthArrivalSteps;
        int positiveSteps;
        int negativeSteps;
        int signals;
        int hits;
        int misses;
        int duplicates;
        int falsePositiveWindows;
        int falsePositiveSignals;
        int postRevokeSignals;
        int lateCallbacks;
        int postExitCallbacks;
        long latencyMin = -1;
        double latencyAvg;
        long latencyMax = -1;
        int childForegroundCount;
        int focusChecks;
        int foregroundChanges;
        String notes = "";
    }

    private static List<String[]> readTsv(Path file, String expectedHeader) throws Exception {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        if (lines.isEmpty() || !lines.get(0).equals(expectedHeader)) {
            throw new IllegalStateException("unexpected TSV header: " + file.getFileName());
        }
        List<String[]> rows = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            if (lines.get(i).isEmpty()) continue;
            rows.add(lines.get(i).split("\t", -1));
        }
        return rows;
    }

    private static Map<String, String> readSummary(Path file) throws Exception {
        Map<String, String> result = new LinkedHashMap<>();
        for (String[] row : readTsv(file, "metric\tvalue")) {
            if (row.length != 2) throw new IllegalStateException("bad summary row");
            if (result.put(row[0], row[1]) != null) throw new IllegalStateException("duplicate summary key");
        }
        return result;
    }

    private static List<PlanRow> readPlan(Path file) throws Exception {
        List<PlanRow> rows = new ArrayList<>();
        for (String[] c : readTsv(file, "step\tatMs\taction\targ1\targ2\targ3")) {
            if (c.length != 6) throw new IllegalStateException("bad plan row");
            rows.add(new PlanRow(Integer.parseInt(c[0]), Integer.parseInt(c[1]), c[2], c[3], c[4], c[5]));
        }
        if (rows.isEmpty()) throw new IllegalStateException("empty plan");
        return rows;
    }

    private static List<TruthRow> readTruth(Path file, List<PlanRow> plan) throws Exception {
        List<TruthRow> rows = new ArrayList<>();
        for (String[] c : readTsv(file, "step\tatMs\taction\targ1\targ2\targ3\tactualUtc")) {
            if (c.length != 7) throw new IllegalStateException("bad truth row");
            rows.add(new TruthRow(Integer.parseInt(c[0]), Integer.parseInt(c[1]), c[2], c[3], c[4], c[5],
                    Instant.parse(c[6])));
        }
        if (rows.size() != plan.size()) throw new IllegalStateException("truth/plan size mismatch");
        Instant previous = null;
        for (int i = 0; i < rows.size(); i++) {
            PlanRow p = plan.get(i);
            TruthRow t = rows.get(i);
            if (p.step != t.step || p.atMs != t.atMs || !p.action.equals(t.action)
                    || !p.arg1.equals(t.arg1) || !p.arg2.equals(t.arg2) || !p.arg3.equals(t.arg3)) {
                throw new IllegalStateException("truth does not match independent plan");
            }
            if (previous != null && !t.actual.isAfter(previous)) {
                throw new IllegalStateException("truth timestamps not increasing");
            }
            previous = t.actual;
        }
        return rows;
    }

    private static List<Arrival> arrivals(TruthRow row) {
        List<Arrival> result = new ArrayList<>();
        if ("arrive".equals(row.action) || "hidden-arrive".equals(row.action)) {
            result.add(new Arrival(row.arg1, row.arg2));
        } else if ("batch".equals(row.action)) {
            String[] first = row.arg1.split("\\|", -1);
            String[] second = row.arg2.split("\\|", -1);
            if (first.length == 2) result.add(new Arrival(first[0], first[1]));
            if (second.length == 2) result.add(new Arrival(second[0], second[1]));
        }
        return result;
    }

    private static int stepFor(Instant utc, List<TruthRow> truth) {
        int result = -1;
        for (int i = 0; i < truth.size(); i++) {
            if (!utc.isBefore(truth.get(i).actual)) result = i;
        }
        return result;
    }

    private static void percentileLatency(List<Long> latencies, MethodStats stats) {
        if (latencies.isEmpty()) return;
        long min = Long.MAX_VALUE;
        long max = Long.MIN_VALUE;
        long sum = 0;
        for (long value : latencies) {
            min = Math.min(min, value);
            max = Math.max(max, value);
            sum += value;
        }
        stats.latencyMin = min;
        stats.latencyMax = max;
        stats.latencyAvg = sum / (double) latencies.size();
    }

    private static void readFocus(Map<String, String> summary, MethodStats stats) {
        stats.childForegroundCount = Integer.parseInt(summary.getOrDefault("childForegroundCount", "-1"));
        stats.focusChecks = Integer.parseInt(summary.getOrDefault("focusChecks", "-1"));
        stats.foregroundChanges = Integer.parseInt(summary.getOrDefault("foregroundChanges", "-1"));
    }

    private static MethodStats callbacks(String pass, String platform, Path dir, List<PlanRow> plan,
                                         List<TruthRow> truth, boolean closeCleanup) throws Exception {
        String prefix = pass;
        Map<String, String> summary = readSummary(dir.resolve(prefix + "-summary.tsv"));
        readFocus(summary, statsShell("callbacks", pass, platform));
        List<Callback> events = new ArrayList<>();
        for (String[] c : readTsv(dir.resolve(prefix + "-events.tsv"), "kind\tutc\tdetail")) {
            if (c.length != 3) throw new IllegalStateException("bad callback event row");
            events.add(new Callback(c[0], Instant.parse(c[1]), c[2]));
        }
        MethodStats stats = new MethodStats();
        stats.method = closeCleanup ? "callbacks-close" : "callbacks";
        stats.pass = pass;
        stats.platform = platform;
        stats.hitUnit = "arrivalStep";
        readFocus(summary, stats);
        stats.lateCallbacks = Integer.parseInt(summary.getOrDefault("lateCallbacksAfterRevoke", "0"));
        stats.postExitCallbacks = Integer.parseInt(summary.getOrDefault("callbacksAfterExit", "0"));
        if (closeCleanup) {
            stats.signals = events.size();
            stats.notes = "close-cleanup pass; callbacksAfterUnsubscribe="
                    + summary.getOrDefault("callbacksAfterUnsubscribe", "?")
                    + "; unsubscribedAtExit=" + summary.getOrDefault("unsubscribedAtExit", "?")
                    + "; postExitCallbacks=" + stats.postExitCallbacks;
            return stats;
        }
        Instant revoke = "true".equals(summary.get("revoked")) ? Instant.parse(summary.get("revokedUtc")) : null;
        Instant go = Instant.parse(summary.get("goUtc"));
        int[] counts = new int[truth.size()];
        Instant[] first = new Instant[truth.size()];
        int preRevokeSignals = 0;
        int afterRevoke = 0;
        for (Callback cb : events) {
            if (revoke != null && !cb.utc.isBefore(revoke)) {
                afterRevoke++;
                continue;
            }
            if (cb.utc.isBefore(go)) continue;
            int index = stepFor(cb.utc, truth);
            if (index < 0) continue;
            preRevokeSignals++;
            counts[index]++;
            if (first[index] == null || cb.utc.isBefore(first[index])) first[index] = cb.utc;
        }
        stats.signals = preRevokeSignals;
        stats.postRevokeSignals = afterRevoke;
        List<Long> latencies = new ArrayList<>();
        int windowsWithSignals = 0;
        for (int i = 0; i < truth.size(); i++) {
            TruthRow row = truth.get(i);
            boolean preRevoke = revoke == null || row.actual.isBefore(revoke);
            if (!preRevoke) continue;
            List<Arrival> arrivals = arrivals(row);
            if (!arrivals.isEmpty()) {
                stats.truthArrivalSteps++;
                stats.truthArrivalEvents += arrivals.size();
                stats.positiveSteps++;
                if (counts[i] > 0) {
                    stats.hits++;
                    latencies.add(Duration.between(row.actual, first[i]).toMillis());
                } else {
                    stats.misses++;
                }
            } else {
                stats.negativeSteps++;
                if (counts[i] > 0) {
                    stats.falsePositiveWindows++;
                    stats.falsePositiveSignals += counts[i];
                }
            }
            if (counts[i] > 0) windowsWithSignals++;
        }
        stats.duplicates = Math.max(0, preRevokeSignals - windowsWithSignals);
        percentileLatency(latencies, stats);
        stats.notes = "callback hit/miss per arrival step; falsePositiveWindows=negative steps with callback; "
                + "duplicates=extra callbacks beyond first per window; no message identity in callback payload";
        return stats;
    }

    private static MethodStats statsShell(String method, String pass, String platform) {
        MethodStats s = new MethodStats();
        s.method = method;
        s.pass = pass;
        s.platform = platform;
        return s;
    }

    private static List<Detection> detections(Path file) throws Exception {
        List<Detection> result = new ArrayList<>();
        for (String[] c : readTsv(file, "event\tutc\targ1\targ2\targ3")) {
            if (!"DETECTION".equals(c[0])) continue;
            if (c.length != 5) throw new IllegalStateException("bad snapshot event row");
            result.add(new Detection(Instant.parse(c[1]), c[2], c[3], c[4]));
        }
        return result;
    }

    private static MethodStats snapshots(String pass, String platform, Path dir, List<TruthRow> truth)
            throws Exception {
        Map<String, String> summary = readSummary(dir.resolve(pass + "-summary.tsv"));
        MethodStats stats = statsShell("snapshots", pass, platform);
        stats.hitUnit = "arrivalId";
        readFocus(summary, stats);
        stats.lateCallbacks = 0;
        stats.postExitCallbacks = 0;
        List<Detection> detections = detections(dir.resolve(pass + "-events.tsv"));
        stats.signals = detections.size();
        Instant revoke = "true".equals(summary.get("revoked")) ? Instant.parse(summary.get("revokedUtc")) : null;
        List<TruthRow> arrivalRows = new ArrayList<>();
        Map<Integer, List<Arrival>> arrivalMap = new HashMap<>();
        for (int i = 0; i < truth.size(); i++) {
            TruthRow row = truth.get(i);
            boolean preRevoke = revoke == null || row.actual.isBefore(revoke);
            if (!preRevoke) continue;
            List<Arrival> arrivals = arrivals(row);
            if (!arrivals.isEmpty()) {
                arrivalRows.add(row);
                arrivalMap.put(i, arrivals);
                stats.positiveSteps++;
                stats.truthArrivalEvents += arrivals.size();
            } else {
                stats.negativeSteps++;
            }
        }
        stats.truthArrivalSteps = arrivalRows.size();
        boolean[] used = new boolean[detections.size()];
        List<Long> latencies = new ArrayList<>();
        for (int i = 0; i < truth.size(); i++) {
            List<Arrival> arrivals = arrivalMap.get(i);
            if (arrivals == null) continue;
            for (Arrival arrival : arrivals) {
                int match = -1;
                for (int d = 0; d < detections.size(); d++) {
                    Detection detection = detections.get(d);
                    if (!detection.id.equals(arrival.id)) continue;
                    if (detection.utc.isBefore(truth.get(i).actual)) continue;
                    if (revoke != null && !detection.utc.isBefore(revoke)) continue;
                    if (used[d]) continue;
                    match = d;
                    break;
                }
                if (match < 0) {
                    stats.misses++;
                    continue;
                }
                used[match] = true;
                stats.hits++;
                latencies.add(Duration.between(truth.get(i).actual, detections.get(match).utc).toMillis());
                for (int d = match + 1; d < detections.size(); d++) {
                    Detection detection = detections.get(d);
                    if (used[d]) continue;
                    if (detection.id.equals(arrival.id) && !detection.utc.isBefore(truth.get(i).actual)
                            && (revoke == null || detection.utc.isBefore(revoke))) {
                        used[d] = true;
                        stats.duplicates++;
                    }
                }
            }
        }
        int unmatched = 0;
        int afterRevoke = 0;
        for (int d = 0; d < detections.size(); d++) {
            Detection detection = detections.get(d);
            if (revoke != null && !detection.utc.isBefore(revoke)) {
                afterRevoke++;
                continue;
            }
            if (!used[d]) unmatched++;
        }
        stats.falsePositiveSignals = unmatched + afterRevoke;
        stats.postRevokeSignals = afterRevoke;
        // Negative windows with an unmatched pre-revoke alert.
        Set<Integer> negativeFpWindows = new LinkedHashSet<>();
        for (int d = 0; d < detections.size(); d++) {
            if (used[d]) continue;
            Detection detection = detections.get(d);
            if (revoke != null && !detection.utc.isBefore(revoke)) continue;
            int step = stepFor(detection.utc, truth);
            if (step >= 0 && arrivalMap.get(step) == null) negativeFpWindows.add(step);
        }
        stats.falsePositiveWindows = negativeFpWindows.size();
        percentileLatency(latencies, stats);
        stats.notes = "bounded snapshot hits/misses per pre-revoke truth arrival id; "
                + "falsePositiveSignals=unmatched alerts incl. post-revoke; duplicate=repeated same-id alert";
        return stats;
    }

    private static String f(double value) {
        if (value == Double.NEGATIVE_INFINITY || value == Double.POSITIVE_INFINITY) return "";
        return String.format(java.util.Locale.ROOT, "%.1f", value);
    }

    private static String statsLine(MethodStats s) {
        return String.join("\t", s.method, s.pass, s.platform, s.hitUnit,
                Integer.toString(s.truthArrivalEvents), Integer.toString(s.truthArrivalSteps),
                Integer.toString(s.positiveSteps), Integer.toString(s.negativeSteps),
                Integer.toString(s.signals), Integer.toString(s.hits), Integer.toString(s.misses),
                Integer.toString(s.duplicates), Integer.toString(s.falsePositiveWindows),
                Integer.toString(s.falsePositiveSignals), Integer.toString(s.postRevokeSignals),
                Integer.toString(s.lateCallbacks), Integer.toString(s.postExitCallbacks),
                s.latencyMin < 0 ? "" : Long.toString(s.latencyMin),
                s.latencyMin < 0 ? "" : f(s.latencyAvg),
                s.latencyMax < 0 ? "" : Long.toString(s.latencyMax),
                Integer.toString(s.childForegroundCount), Integer.toString(s.focusChecks),
                Integer.toString(s.foregroundChanges), s.notes);
    }

    private static void writeText(Path file, String text) throws Exception {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private static void compare(Path planPath, Path dir, Path out) throws Exception {
        List<PlanRow> plan = readPlan(planPath);
        List<TruthRow> truthCb = readTruth(dir.resolve("truth-callbacks-qq.tsv"), plan);
        List<TruthRow> truthSnapQq = readTruth(dir.resolve("truth-snapshots-qq.tsv"), plan);
        List<TruthRow> truthSnapWx = readTruth(dir.resolve("truth-snapshots-weixin.tsv"), plan);
        List<TruthRow> truthClose = readTruth(dir.resolve("truth-callbacks-close-qq.tsv"), plan);
        MethodStats cb = callbacks("callbacks-qq", "QQ", dir, plan, truthCb, false);
        MethodStats snapQq = snapshots("snapshots-qq", "QQ", dir, truthSnapQq);
        MethodStats snapWx = snapshots("snapshots-weixin", "WEIXIN", dir, truthSnapWx);
        MethodStats close = callbacks("callbacks-close-qq", "QQ", dir, plan, truthClose, true);
        String header = "method\tpass\tplatform\thitUnit\ttruthArrivalEvents\ttruthArrivalSteps\tpositiveSteps\t"
                + "negativeSteps\tsignals\thits\tmisses\tduplicates\tfalsePositiveWindows\tfalsePositiveSignals\t"
                + "postRevokeSignals\tlateCallbacks\tpostExitCallbacks\tlatencyMinMs\tlatencyAvgMs\tlatencyMaxMs\t"
                + "childForegroundCount\tfocusChecks\tforegroundChanges\tnotes\n";
        writeText(out.resolve("observed-statistics.tsv"),
                header + statsLine(cb) + "\n" + statsLine(snapQq) + "\n" + statsLine(snapWx) + "\n");

        // Per-arrival snapshot detections for audit.
        var detail = new StringBuilder("pass\tplatform\tstep\tid\tkind\ttruthUtc\tdetectedUtc\tstatus\tlatencyMs\n");
        for (Object[] pair : List.of(new Object[] { "snapshots-qq", "QQ", truthSnapQq },
                new Object[] { "snapshots-weixin", "WEIXIN", truthSnapWx })) {
            String pass = (String) pair[0];
            String platform = (String) pair[1];
            @SuppressWarnings("unchecked")
            List<TruthRow> truth = (List<TruthRow>) pair[2];
            Map<String, String> summary = readSummary(dir.resolve(pass + "-summary.tsv"));
            Instant revoke = "true".equals(summary.get("revoked")) ? Instant.parse(summary.get("revokedUtc")) : null;
            List<Detection> ds = detections(dir.resolve(pass + "-events.tsv"));
            for (int i = 0; i < truth.size(); i++) {
                TruthRow row = truth.get(i);
                if (revoke != null && !row.actual.isBefore(revoke)) continue;
                for (Arrival arrival : arrivals(row)) {
                    Detection found = null;
                    for (Detection detection : ds) {
                        if (!detection.id.equals(arrival.id)) continue;
                        if (detection.utc.isBefore(row.actual)) continue;
                        if (revoke != null && !detection.utc.isBefore(revoke)) continue;
                        found = detection;
                        break;
                    }
                    detail.append(pass).append('\t').append(platform).append('\t').append(row.step)
                            .append('\t').append(arrival.id).append('\t').append(arrival.kind).append('\t')
                            .append(row.actual).append('\t').append(found == null ? "" : found.utc).append('\t')
                            .append(found == null ? "MISS" : "HIT").append('\t')
                            .append(found == null ? "" : Long.toString(Duration.between(row.actual, found.utc).toMillis()))
                            .append('\n');
                }
            }
        }
        writeText(out.resolve("snapshot-detections.tsv"), detail.toString());

        // Callback per-step windows.
        var windows = new StringBuilder("step\tatMs\taction\tarrivalIds\tcallbacks\thitOrFp\twindowStart\n");
        Map<String, String> cbSummary = readSummary(dir.resolve("callbacks-qq-summary.tsv"));
        Instant cbGo = Instant.parse(cbSummary.get("goUtc"));
        Instant cbRevoke = "true".equals(cbSummary.get("revoked"))
                ? Instant.parse(cbSummary.get("revokedUtc")) : null;
        List<Callback> cbEvents = new ArrayList<>();
        for (String[] c : readTsv(dir.resolve("callbacks-qq-events.tsv"), "kind\tutc\tdetail")) {
            cbEvents.add(new Callback(c[0], Instant.parse(c[1]), c[2]));
        }
        int[] cbCounts = new int[truthCb.size()];
        for (Callback ev : cbEvents) {
            if (ev.utc.isBefore(cbGo)) continue;
            if (cbRevoke != null && !ev.utc.isBefore(cbRevoke)) continue;
            int index = stepFor(ev.utc, truthCb);
            if (index >= 0) cbCounts[index]++;
        }
        for (int i = 0; i < truthCb.size(); i++) {
            TruthRow row = truthCb.get(i);
            List<Arrival> arrivals = arrivals(row);
            String ids = "";
            for (Arrival a : arrivals) ids += (ids.isEmpty() ? "" : ",") + a.id;
            boolean preRevoke = cbRevoke == null || row.actual.isBefore(cbRevoke);
            String kind = !preRevoke ? "REVOKED" : arrivals.isEmpty()
                    ? (cbCounts[i] > 0 ? "FALSE_POSITIVE" : "SILENT") : (cbCounts[i] > 0 ? "HIT" : "MISS");
            windows.append(row.step).append('\t').append(row.atMs).append('\t').append(row.action).append('\t')
                    .append(ids).append('\t').append(cbCounts[i]).append('\t').append(kind).append('\t')
                    .append(row.actual).append('\n');
        }
        writeText(out.resolve("callback-windows.tsv"), windows.toString());

        // Cross-platform same-id detections are kept as separate platform keys.
        List<Detection> qq = detections(dir.resolve("snapshots-qq-events.tsv"));
        List<Detection> wx = detections(dir.resolve("snapshots-weixin-events.tsv"));
        Map<String, Integer> qqCounts = new HashMap<>();
        Map<String, Integer> wxCounts = new HashMap<>();
        for (Detection d : qq) qqCounts.merge(d.id, 1, Integer::sum);
        for (Detection d : wx) wxCounts.merge(d.id, 1, Integer::sum);
        Set<String> ids = new TreeSet<>();
        ids.addAll(qqCounts.keySet());
        ids.addAll(wxCounts.keySet());
        var cross = new StringBuilder("id\tqqCount\tweixinCount\tplatformSeparation\n");
        int shared = 0;
        for (String id : ids) {
            int a = qqCounts.getOrDefault(id, 0);
            int b = wxCounts.getOrDefault(id, 0);
            if (a > 0 && b > 0) shared++;
            cross.append(id).append('\t').append(a).append('\t').append(b).append("\tseparate\n");
        }
        writeText(out.resolve("cross-platform.tsv"), cross.toString());

        // Close cleanup details from the observer that kept handlers through exit.
        Map<String, String> closeSummary = readSummary(dir.resolve("callbacks-close-qq-summary.tsv"));
        var closeText = new StringBuilder("metric\tvalue\n");
        for (String key : List.of("callbacksTotal", "callbacksAfterExit", "callbacksAfterUnsubscribe",
                "unsubscribedAtExit", "halted", "focusChecks", "foregroundChanges", "childForegroundCount")) {
            closeText.append(key).append('\t').append(closeSummary.get(key)).append('\n');
        }
        writeText(out.resolve("close-cleanup.tsv"), closeText.toString());

        // Plan/truth consistency summary.
        var validation = new StringBuilder("pass\tplanRows\ttruthRows\tmatch\n");
        validation.append("callbacks-qq\t").append(plan.size()).append('\t').append(truthCb.size()).append("\ttrue\n");
        validation.append("snapshots-qq\t").append(plan.size()).append('\t').append(truthSnapQq.size()).append("\ttrue\n");
        validation.append("snapshots-weixin\t").append(plan.size()).append('\t').append(truthSnapWx.size()).append("\ttrue\n");
        validation.append("callbacks-close-qq\t").append(plan.size()).append('\t').append(truthClose.size()).append("\ttrue\n");
        writeText(out.resolve("plan-validation.tsv"), validation.toString());

        System.out.println("R9_STATS_OK callbackHits=" + cb.hits + " callbackMisses=" + cb.misses
                + " callbackFpWindows=" + cb.falsePositiveWindows + " callbackFpSignals=" + cb.falsePositiveSignals
                + " callbackDuplicates=" + cb.duplicates
                + " snapshotHits=" + snapQq.hits + " snapshotMisses=" + snapQq.misses
                + " snapshotFpSignals=" + snapQq.falsePositiveSignals
                + " snapshotDuplicates=" + snapQq.duplicates
                + " snapshotWxHits=" + snapWx.hits + " snapshotWxMisses=" + snapWx.misses
                + " crossPlatformSharedIds=" + shared
                + " closeAfterExit=" + closeSummary.get("callbacksAfterExit")
                + " closeAfterUnsubscribe=" + closeSummary.get("callbacksAfterUnsubscribe")
                + " childForeground=" + closeSummary.get("childForegroundCount"));
    }

    public static void main(String[] args) throws Exception {
        try {
            if (args.length == 3 && args[0].equals("compare")) {
                compare(Path.of(args[1]), Path.of(args[2]), Path.of(args[2]));
            } else {
                throw new IllegalArgumentException("usage: compare <plan> <passiveDir>");
            }
        } catch (Exception error) {
            System.err.println("R9_STATS_FAILED reason=" + error.getClass().getSimpleName()
                    + " " + (error.getMessage() == null ? "" : error.getMessage().replace('\n', ' ')));
            System.exit(1);
        }
    }
}
