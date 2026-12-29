import java.io.BufferedReader;
import java.io.StringReader;
import java.time.OffsetDateTime;

/** Synthetic records only. Run using JDK 25 source launcher from this directory. */
public class MoocRecoveryTest {
    public static void main(String[] args) throws Exception {
        var due = OffsetDateTime.parse("2027-01-03T12:00Z");
        var base = new MoocSnapshotProbe.Value(due, "open");
        var missing = new MoocSnapshotProbe.Value(null, "?");
        var held = missing.retainKnownFields(base);
        require(held.equals(base), "losing both fields must not invalidate the reminder");
        require(base.retainKnownFields(held).equals(base), "restoration must not create a change");
        var completed = new MoocSnapshotProbe.Value(null, "done").retainKnownFields(held);
        require(completed.deadline().equals(due) && completed.state().equals("done"),
                "known completion should survive an absent deadline");
        var postponed = new MoocSnapshotProbe.Value(due.plusDays(1), "?").retainKnownFields(held);
        require(postponed.deadline().equals(due.plusDays(1)) && postponed.state().equals("open"),
                "known rescheduling should survive an absent status");
        var rows = """
                A|C1|T1|quiz|2027-01-03T12:00Z|open
                B|C1|T1|quiz|?|?
                """;
        require(MoocSnapshotProbe.compare(new BufferedReader(new StringReader(rows))) == 0,
                "comparison rejected an explicitly unknown field");
        System.out.println("Recovery assertions passed");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
