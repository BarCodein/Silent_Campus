import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Offline comparison of anonymous task metadata. No page access or storage. */
public class MoocSnapshotProbe {
    record Key(String courseTerm, String item, String stage) {}
    record Value(OffsetDateTime deadline, String state) {
        // Compare only observed fields. A missing field is not a cancellation.
        Value retainKnownFields(Value previous) {
            return new Value(deadline == null ? previous.deadline : deadline,
                    state.equals("?") ? previous.state : state);
        }
    }

    static int compare(BufferedReader input) throws Exception {
        Map<Key, Value> first = new HashMap<>(), second = new HashMap<>();
        int n = 0;
        for (String line; (line = input.readLine()) != null;) {
            n++;
            String[] f = line.split("\\|", -1);
            if (f.length != 6 || !Set.of("A", "B").contains(f[0])
                    || !f[1].matches("C[0-9]+") || !f[2].matches("T[0-9]+")
                    || !Set.of("quiz", "submission", "review").contains(f[3])
                    || !Set.of("open", "done", "?").contains(f[5])) {
                return invalid(n);
            }
            OffsetDateTime due;
            try {
                due = f[4].equals("?") ? null : OffsetDateTime.parse(f[4]);
            } catch (DateTimeParseException e) {
                return invalid(n);
            }
            var key = new Key(f[1], f[2], f[3]);
            var value = new Value(due == null ? null : due.withOffsetSameInstant(java.time.ZoneOffset.UTC), f[5]);
            var snapshot = f[0].equals("A") ? first : second;
            var existing = snapshot.putIfAbsent(key, value);
            if (existing != null && !existing.equals(value)) return invalid(n);
        }
        if (first.isEmpty() || second.isEmpty()) {
            System.out.println("inconclusive: two nonempty snapshots required");
            return 2;
        }
        int added = 0, changed = 0, unchanged = 0, unknown = 0;
        for (var entry : second.entrySet()) {
            var previous = first.get(entry.getKey());
            var current = entry.getValue();
            if (current.deadline() == null || current.state().equals("?")) unknown++;
            if (previous == null) added++;
            else if (previous.equals(current.retainKnownFields(previous))) unchanged++;
            else changed++;
        }
        System.out.printf("A=%d B=%d new=%d changed=%d unchanged=%d missing=%d incompleteFields=%d%n",
                first.size(), second.size(), added, changed, unchanged,
                first.size() - unchanged - changed, unknown);
        return 0;
    }

    private static int invalid(int n) {
        System.out.println("invalid or conflicting row " + n);
        return 2;
    }

    public static void main(String[] args) throws Exception {
        System.exit(compare(new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))));
    }
}
