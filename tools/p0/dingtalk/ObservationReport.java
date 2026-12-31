import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.regex.Pattern;

/** Offline reader for the one scheduled observation. No DWS, personal data, UI, or network access. */
public final class ObservationReport {
    private static final Instant START = Instant.parse("2026-12-30T23:40:00Z");
    private static final Instant END = START.plusSeconds(3600);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneOffset.ofHours(8));
    private static final Pattern CARD = Pattern.compile(
            "CARD=(GROUP_SUMMARY_CANDIDATE|MEMBER_RECEIPT_CANDIDATE|UNCLASSIFIED) change=(NEW|UPDATED|CONFLICT) ageMs=(\\d{1,12})");
    private static final Pattern FINAL = Pattern.compile(
            "FINAL polls=(\\d+) failed=(\\d+) coveredUntil=(\\S+) signals=(\\d+) unique=(\\d+)"
            + " summaries=(\\d+) receipts=(\\d+) otherCards=(\\d+) updates=(\\d+) conflicts=(\\d+) repeats=(\\d+)");
    private static final Pattern SCOPE = Pattern.compile(
            "SCOPE_OK mode=(NORMAL|MUTED|IMPORTANT) reminders=(true|false) UI=NOT_OBSERVED");
    private static final Pattern PULL = Pattern.compile(
            "PULL_OK unique=\\d+ state=(STOPPED|CONNECTING|LISTENING|RETRYING|LOGIN_REQUIRED) signals=\\d+ wakeLagMs=-?\\d+");

    private String mode = "UNVERIFIED", release = "UNVERIFIED", problem = "NONE";
    private Instant firstPull, lastPull, firstListener, firstSummary, covered, finish, previous;
    private boolean pollingOnly;
    private int pulls, errors, unavailable, summaries, receipts, changes, conflicts, signals, unique, repeats, reconnects, other;
    private int editedSummaries, editedReceipts;
    private long firstAge = -1, maxInterval;

    private void add(String line) {
        if (line.length() > 480 || line.indexOf(' ') < 1) throw invalid();
        int split = line.indexOf(' ');
        Instant at = Instant.parse(line.substring(0, split));
        String entry = line.substring(split + 1);
        if (at.isBefore(START) || at.isAfter(END.plusSeconds(240))
                || previous != null && at.isBefore(previous)) throw invalid();
        previous = at;
        if ("STOPPED".equals(entry)) {
            if (finish == null) problem = "INTERRUPTED";
            return;
        }
        if (entry.matches("ERROR=[A-Za-z0-9_$]+")) {
            problem = "ERROR";
            return;
        }
        if (finish != null) {
            if ("RELEASED".equals(entry)) release = "VERIFIED";
            else if ("RELEASE_UNVERIFIED".equals(entry)) release = "UNVERIFIED";
            else throw invalid();
            return;
        }
        var scope = SCOPE.matcher(entry);
        if (scope.matches() && mode.equals("UNVERIFIED")) {
            mode = scope.group(1);
            return;
        }
        if (entry.matches("MAIN_IN_USE|NOT_AUTHORIZED|OUTSIDE")) {
            problem = entry;
            return;
        }
        if (mode.equals("UNVERIFIED")) throw invalid();
        if (entry.matches("POLL_ONLY reason=[A-Z_]+")) {
            pollingOnly = true;
            return;
        }
        if (entry.matches("STATE=(STOPPED|CONNECTING|LISTENING|RETRYING|LOGIN_REQUIRED)")) {
            if ("STATE=LISTENING".equals(entry) && firstListener == null) firstListener = at;
            if ("STATE=RETRYING".equals(entry)) reconnects++;
            if ("STATE=LOGIN_REQUIRED".equals(entry)) problem = "LOGIN_REQUIRED_SEEN";
            return;
        }
        if (PULL.matcher(entry).matches()) {
            pulls++;
            if (firstPull == null) firstPull = at;
            if (lastPull != null) maxInterval = Math.max(maxInterval, Duration.between(lastPull, at).toSeconds());
            lastPull = at;
            return;
        }
        if ("CONTINUATION".equals(entry)) return;
        if (entry.matches("PULL_FAILURE=[A-Z_]+")) {
            errors++;
            if (entry.equals("PULL_FAILURE=UNAVAILABLE")) unavailable++;
            return;
        }
        var card = CARD.matcher(entry);
        if (card.matches()) {
            if ("CONFLICT".equals(card.group(2))) conflicts++;
            if ("UPDATED".equals(card.group(2))) {
                if ("GROUP_SUMMARY_CANDIDATE".equals(card.group(1))) editedSummaries++;
                if ("MEMBER_RECEIPT_CANDIDATE".equals(card.group(1))) editedReceipts++;
            }
            if ("NEW".equals(card.group(2))) {
                switch (card.group(1)) {
                    case "GROUP_SUMMARY_CANDIDATE" -> {
                        summaries++;
                        if (firstSummary == null) {
                            firstSummary = at;
                            firstAge = Long.parseLong(card.group(3));
                        }
                    }
                    case "MEMBER_RECEIPT_CANDIDATE" -> receipts++;
                    default -> other++;
                }
            }
            return;
        }
        var end = FINAL.matcher(entry);
        if (!end.matches()) throw invalid();
        finish = at;
        covered = Instant.parse(end.group(3));
        if (covered.isBefore(START) || covered.isAfter(END) || covered.isAfter(finish)
                || pulls == 0 && !covered.equals(START)
                || lastPull != null && covered.isAfter(lastPull)
                || pulls + errors > Integer.parseInt(end.group(1))
                || errors != Integer.parseInt(end.group(2))
                || summaries != Integer.parseInt(end.group(6))
                || receipts != Integer.parseInt(end.group(7))
                || other != Integer.parseInt(end.group(8))
                || conflicts != Integer.parseInt(end.group(10))) throw invalid();
        signals = Integer.parseInt(end.group(4));
        unique = Integer.parseInt(end.group(5));
        changes = Integer.parseInt(end.group(9));
        repeats = Integer.parseInt(end.group(11));
        if ((long) summaries + receipts + other > unique || editedSummaries + editedReceipts > changes) throw invalid();
        if (pollingOnly) release = "NO_LISTENER_REQUESTED";
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid counters");
    }

    private static String time(Instant value) {
        return value == null ? "UNKNOWN" : TIME.format(value);
    }

    private String report() {
        if ("NONE".equals(problem) && finish != null && pulls == 0) problem = "NO_SUCCESSFUL_PULL";
        return "FIELD status=" + (finish == null ? "INCOMPLETE" : "FINAL_SEEN")
                + " problem=" + problem + " mode=" + mode + " UI=NOT_OBSERVED"
                + "\nCST firstListening=" + time(firstListener) + " firstPull=" + time(firstPull)
                + " lastPull=" + time(lastPull) + " coveredUntilExclusive=" + time(covered)
                + " tailSeconds=" + (covered == null ? "UNKNOWN" : Duration.between(covered, END).toSeconds())
                + " finished=" + time(finish) + " release=" + release
                + "\nPULL success=" + pulls + " errors=" + errors + " unavailable=" + unavailable
                + " retryStates=" + reconnects
                + " maxSuccessGapSeconds=" + (pulls < 2 ? "UNKNOWN" : maxInterval)
                + " signals=" + (finish == null ? "UNKNOWN" : signals)
                + "\nCARDS coverage=" + (covered == null || !covered.isAfter(START) ? "UNVERIFIED" : "SEE_INTERVAL")
                + " observedNewSummaries=" + summaries + " firstObserved=" + time(firstSummary)
                + " firstAgeMs=" + (firstAge < 0 ? "UNKNOWN" : firstAge) + " memberCandidates=" + receipts
                + " editedSummaries=" + editedSummaries + " editedMembers=" + editedReceipts
                + " other=" + other + " conflicts=" + conflicts
                + (finish == null ? "" : " uniqueMessages=" + unique + " updates=" + changes + " repeats=" + repeats)
                + "\nOBSERVER_ONLY submissionCapability=false userAttendance=UNKNOWN";
    }

    private static String parse(List<String> lines) {
        try {
            var result = new ObservationReport();
            for (String line : lines) result.add(line);
            return result.report();
        } catch (RuntimeException malformed) {
            return "FIELD status=INVALID_OR_PARTIAL";
        }
    }

    private static void test() {
        String start = START + " SCOPE_OK mode=NORMAL reminders=true UI=NOT_OBSERVED";
        String poll = END.minusSeconds(10) + " PULL_OK unique=1 state=LISTENING signals=1 wakeLagMs=60";
        String card = START.plusSeconds(9) + " CARD=GROUP_SUMMARY_CANDIDATE change=NEW ageMs=600";
        String end = END + " FINAL polls=1 failed=0 coveredUntil=" + END.minusSeconds(15)
                + " signals=1 unique=1 summaries=1 receipts=0 otherCards=0 updates=0 conflicts=0 repeats=0";
        String full = parse(List.of(start, START + " STATE=LISTENING", card, poll, end, END + " RELEASED"));
        String noData = parse(List.of(start, START + " STATE=LISTENING", START + " PULL_FAILURE=UNAVAILABLE",
                END + " FINAL polls=1 failed=1 coveredUntil=" + START
                + " signals=2 unique=0 summaries=0 receipts=0 otherCards=0 updates=0 conflicts=0 repeats=0",
                END + " RELEASE_UNVERIFIED", END + " STOPPED"));
        if (!noData.contains("problem=NO_SUCCESSFUL_PULL") || !noData.contains("unavailable=1")
                || !noData.contains("coverage=UNVERIFIED") || !noData.contains("release=UNVERIFIED")) {
            throw new AssertionError();
        }
        if (!full.contains("firstListening=07:40:00") || !full.contains("release=VERIFIED")
                || !full.contains("tailSeconds=15") || !full.contains("firstAgeMs=600")
                || !parse(List.of(start, poll)).contains("INCOMPLETE")
                || !parse(List.of(start, poll, end)).contains("INVALID")
                || !parse(List.of(start, card, poll.replace(END.minusSeconds(10).toString(),
                        START.plusSeconds(10).toString()), end)).contains("INVALID")
                || !parse(List.of(start, card, card.replace("NEW", "UPDATED"), poll,
                        end.replace("updates=0", "updates=1"))).contains("editedSummaries=1")
                || !parse(List.of(START + " MAIN_IN_USE")).contains("MAIN_IN_USE")
                || !parse(List.of(start, START + " POLL_ONLY reason=UNAVAILABLE", card, poll, end))
                    .contains("NO_LISTENER_REQUESTED")
                || !parse(List.of(start, START + " private-content")).equals("FIELD status=INVALID_OR_PARTIAL")) {
            throw new AssertionError();
        }
        System.out.println("OBSERVATION_REPORT_OK");
    }

    public static void main(String[] args) {
        if (args.length == 0) { test(); return; }
        if (args.length != 1 || !"--report".equals(args[0])) throw invalid();
        Path input = Path.of("target-round7/A/result.txt");
        try {
            if (!Files.isRegularFile(input, LinkOption.NOFOLLOW_LINKS)) {
                System.out.println("FIELD status=NO_RESULT");
            } else if (Files.size(input) > 4_194_304) {
                System.out.println("FIELD status=TOO_LARGE");
            } else {
                System.out.println(parse(Files.readAllLines(input)));
            }
        } catch (IOException failed) {
            System.out.println("FIELD status=UNREADABLE");
        }
    }
}
