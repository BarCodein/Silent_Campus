import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Synthetic, already matched observations for one task. No platform or scheduler access. */
public class MoocDeadlineTest {
    enum Source { MOOC, DING }
    record Evidence(long revision, Instant due, boolean cancel) {
        Evidence {
            if (cancel == (due != null)) throw new IllegalArgumentException("Expected deadline or explicit cancellation");
        }
    }

    private final Map<Source, Evidence> latest = new EnumMap<>(Source.class);
    private Instant reminder;
    private boolean needsReview;
    private int changes;

    // A missing field is not an event. An old revision cannot reopen a confirmed decision.
    void observe(Source source, Evidence next) {
        var old = latest.get(source);
        if (next == null || old != null && next.revision() <= old.revision()) return;
        latest.put(source, next);
        Set<Instant> dates = new HashSet<>();
        boolean cancellation = false;
        for (var evidence : latest.values()) {
            if (evidence.cancel()) cancellation = true;
            else dates.add(evidence.due());
        }
        needsReview = cancellation || dates.size() > 1;
        var earliest = dates.stream().min(Instant::compareTo).orElse(reminder);
        // While a cancellation is unresolved, do not postpone an existing earlier reminder.
        if (!cancellation || reminder == null || earliest.isBefore(reminder)) setReminder(earliest);
    }

    void confirm(Source source) {
        if (!needsReview || !latest.containsKey(source)) throw new IllegalStateException();
        setReminder(latest.get(source).due());
        needsReview = false;
    }

    void setReminder(Instant due) {
        if (!java.util.Objects.equals(reminder, due)) changes++;
        reminder = due;
    }

    void check(String step, Instant expected, boolean review, int count) {
        if (!java.util.Objects.equals(reminder, expected) || needsReview != review || changes != count)
            throw new AssertionError(step);
        System.out.println("PASS " + step);
    }

    public static void main(String[] args) {
        var test = new MoocDeadlineTest();
        var thu = OffsetDateTime.parse("2027-01-07T22:00+08:00").toInstant();
        var fri = OffsetDateTime.parse("2027-01-08T22:00+08:00").toInstant();
        var chat = new Evidence(1, fri, false);
        test.observe(Source.MOOC, new Evidence(1, thu, false));
        test.observe(Source.DING, chat);
        test.check("conflict keeps earlier deadline", thu, true, 1);
        test.confirm(Source.DING);
        test.check("confirmation replaces old reminder once", fri, false, 2);
        test.observe(Source.DING, chat);
        test.observe(Source.MOOC, new Evidence(1, thu, false));
        test.check("replay does not reopen conflict", fri, false, 2);
        test.observe(Source.MOOC, new Evidence(2, Instant.parse("2027-01-08T14:00:00Z"), false));
        test.check("equivalent UTC deadline agrees", fri, false, 2);
        test.observe(Source.DING, new Evidence(2, thu, false));
        test.check("new earlier evidence reopens review", thu, true, 3);
        test.observe(Source.MOOC, new Evidence(3, thu, false));
        test.check("agreement closes review", thu, false, 3);
        test.observe(Source.MOOC, null);
        test.check("missing data preserves reminder", thu, false, 3);
        var cancel = new Evidence(4, null, true);
        test.observe(Source.MOOC, cancel);
        test.check("explicit cancellation requires confirmation", thu, true, 3);
        test.confirm(Source.MOOC);
        test.check("confirmed cancellation removes reminder", null, false, 4);
        test.observe(Source.MOOC, cancel);
        test.observe(Source.DING, chat);
        test.check("stale data cannot revive cancelled task", null, false, 4);
    }
}
