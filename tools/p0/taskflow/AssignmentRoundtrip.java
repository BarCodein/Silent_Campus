import org.quietcampus.app.FixedAssignmentTrial;

/** Explicit synthetic-only billable check. Keep all model reply bytes inside this JVM. */
final class AssignmentRoundtrip {
    public static void main(String[] args) {
        try {
            if (args.length != 1 || !"--fixed-car-trial".equals(args[0])) throw new IllegalArgumentException();
            byte[] data = FixedAssignmentTrial.run();
            try {
                AssignmentModelChecks.replayForCheck(data);
            } finally {
                java.util.Arrays.fill(data, (byte) 0);
            }
        } catch (Exception | AssertionError stopped) {
            System.err.println("ASSIGNMENT_ROUNDTRIP_STOPPED");
            System.exit(1);
        }
    }
}
