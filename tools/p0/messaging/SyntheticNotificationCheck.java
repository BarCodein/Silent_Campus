import java.util.Set;
import java.util.function.Supplier;

/** Offline checks only. No WinRT, network, clipboard, files or real application IDs. */
public final class SyntheticNotificationCheck {
    enum State { READY, REGISTRATION_FAILED, ACCESS_REVOKED }
    enum Change { ADDED, REMOVED }
    enum Result { GAP, IGNORE, PREVIEW_MISSING, MARKER_FOUND }

    private static final Set<String> ALLOWED = Set.of("synthetic.qq");
    private static final String TEST_MARKER = "[QC-SYNTHETIC-001]";

    static Result evaluate(State state, Change change, String appId, Supplier<String> preview) {
        if (state != State.READY) return Result.GAP;
        if (change != Change.ADDED) return Result.IGNORE;
        if (appId == null || appId.isBlank()) return Result.GAP;
        if (!ALLOWED.contains(appId)) return Result.IGNORE;
        try {
            String text = preview.get();
            if (text == null || text.isBlank()) return Result.PREVIEW_MISSING;
            return TEST_MARKER.equals(text) ? Result.MARKER_FOUND : Result.IGNORE;
        } catch (SecurityException revoked) {
            return Result.GAP;
        }
    }

    private static int passed;

    private static void verify(String label, Result expected, Result actual) {
        if (expected != actual) throw new AssertionError(label + ": " + actual);
        System.out.println("PASS " + label);
        passed++;
    }

    public static void main(String[] args) {
        Supplier<String> rejectRead = () -> { throw new AssertionError("Unexpected preview read"); };
        State ready = State.READY;
        Change added = Change.ADDED;
        String target = "synthetic.qq";
        verify("registration-failed", Result.GAP,
                evaluate(State.REGISTRATION_FAILED, added, target, rejectRead));
        verify("revoked", Result.GAP,
                evaluate(State.ACCESS_REVOKED, added, target, rejectRead));
        verify("removed", Result.IGNORE, evaluate(ready, Change.REMOVED, target, rejectRead));
        verify("missing-source", Result.GAP, evaluate(ready, added, null, rejectRead));
        verify("different-source", Result.IGNORE, evaluate(ready, added, "synthetic.weixin", rejectRead));
        verify("similar-source", Result.IGNORE, evaluate(ready, added, target + ".other", rejectRead));
        verify("missing-preview", Result.PREVIEW_MISSING, evaluate(ready, added, target, () -> " "));
        verify("unrelated-preview", Result.IGNORE, evaluate(ready, added, target, () -> "test"));
        verify("marker", Result.MARKER_FOUND, evaluate(ready, added, target, () -> TEST_MARKER));
        verify("revoked-during-read", Result.GAP,
                evaluate(ready, added, target, () -> { throw new SecurityException(); }));
        System.out.println("Synthetic cases passed: " + passed);
    }
}
