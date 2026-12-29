import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Offline policy experiment. No Windows API, real messages, network or persistent data. */
public final class FocusReminderProbe {
    private enum Mode { FOCUS, BREAK, NORMAL }
    private enum Signal { DIRECT_PRIORITY, URGENT_TASK, SOURCE_OFFLINE, ORDINARY, IRRELEVANT }
    private record Message(String id, Signal signal) {}
    private record Alert(String id, Mode mode) {}

    private static final class Policy {
        private Mode mode = Mode.NORMAL;
        private final Set<String> seen = new HashSet<>();
        private final Set<String> pending = new LinkedHashSet<>();
        private final List<Alert> alerts = new ArrayList<>();

        void enter(Mode next) {
            // A transition is not a request to open the briefing.
            mode = next;
        }

        void receive(Message message) {
            if (!seen.add(message.id())) return;
            switch (message.signal()) {
                case DIRECT_PRIORITY, URGENT_TASK, SOURCE_OFFLINE ->
                        alerts.add(new Alert(message.id(), mode));
                case ORDINARY -> pending.add(message.id());
                case IRRELEVANT -> { }
            }
        }

        List<String> openBriefing() {
            var items = List.copyOf(pending);
            pending.clear();
            return items;
        }
    }

    private static void require(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
    }

    public static void main(String[] args) {
        var policy = new Policy();
        policy.enter(Mode.FOCUS);
        var expected = new ArrayList<String>();
        for (int i = 0; i < 100; i++) {
            String id = "ordinary-" + i;
            expected.add(id);
            var item = new Message(id, Signal.ORDINARY);
            policy.receive(item);
            policy.receive(item); // duplicate from catch-up
        }
        policy.receive(new Message("noise", Signal.IRRELEVANT));
        require(policy.alerts.isEmpty() && policy.pending.size() == 100, "silent collection");

        var urgent = List.of(new Message("teacher", Signal.DIRECT_PRIORITY),
                new Message("due", Signal.URGENT_TASK),
                new Message("relogin", Signal.SOURCE_OFFLINE));
        for (var item : urgent) {
            int before = policy.alerts.size();
            policy.receive(item);
            require(policy.alerts.size() == before + 1
                    && policy.alerts.getLast().equals(new Alert(item.id(), Mode.FOCUS)),
                    "urgent must be dispatched before receive returns");
        }

        for (var mode : List.of(Mode.BREAK, Mode.FOCUS, Mode.NORMAL, Mode.NORMAL)) {
            policy.enter(mode);
            urgent.forEach(policy::receive);
            require(policy.alerts.size() == urgent.size() && policy.pending.size() == 100,
                    "no flush on break, re-entry or exit");
        }
        require(policy.openBriefing().equals(expected), "briefing order and deduplication");
        policy.receive(new Message("ordinary-0", Signal.ORDINARY));
        require(policy.openBriefing().isEmpty(), "no replay after briefing");
        policy.receive(new Message("later", Signal.ORDINARY));
        require(policy.alerts.size() == 3 && policy.openBriefing().equals(List.of("later")),
                "ordinary stays silent outside focus");
        System.out.println("synthetic-focus=PASS urgent=3 ordinary=100 exit-alerts=0 duplicate-alerts=0");
    }
}
