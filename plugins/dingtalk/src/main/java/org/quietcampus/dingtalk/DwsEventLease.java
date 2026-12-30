package org.quietcampus.dingtalk;

import com.github.cliftonlabs.json_simple.JsonException;
import org.quietcampus.api.InputFailure;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.quietcampus.dingtalk.HistoryWindow.invalid;

/** Temporary subscription ownership must come from the CLI's control channel, never an IM frame. */
final class DwsEventLease {
    @FunctionalInterface
    interface Control {
        DwsHistoryReader.Reply run(List<String> command) throws InputFailure, InterruptedException;
    }

    private static final Pattern ID = Pattern.compile("[a-zA-Z0-9_][a-zA-Z0-9_-]{0,255}");
    private final DwsBinding binding;
    private final Control control;
    private final String event;
    private final String profile;
    private final Map<String, String> previous;
    private volatile String subscription;

    DwsEventLease(DwsBinding binding, Control control) throws InputFailure, InterruptedException {
        this.binding = binding;
        this.control = control;
        event = DwsEvents.arguments(binding).get(2);
        profile = binding.organizationId() + ":" + binding.userId();
        previous = status();
        // A pre-existing listener may belong to a different client. Never take it over.
        if (previous.containsValue(event)) throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
    }

    synchronized boolean ready(String line) {
        if (!line.startsWith("[event] ready")) return false;
        String key = null;
        String id = null;
        for (String segment : line.split("\\s+")) {
            if (segment.startsWith("event_key=")) {
                if (key != null) return false;
                key = segment.substring(10);
            }
            if (segment.startsWith("subscribe_id=")) {
                if (id != null) return false;
                id = segment.substring(13);
            }
        }
        if (!event.equals(key) || id == null || !ID.matcher(id).matches() || previous.containsKey(id)) return false;
        if (subscription != null && !id.equals(subscription)) return false;
        subscription = id;
        return true;
    }

    boolean release() throws InputFailure, InterruptedException {
        var id = subscription;
        if (id == null) return false;
        var current = status();
        if (!current.containsKey(id)) return true;
        if (!event.equals(current.get(id))) return false;
        var preview = control.run(stop(id, "--dry-run"));
        if (preview.exitCode() != 0 || preview.output().contains("--all")
                || !Pattern.compile("(?<![A-Za-z0-9_-])" + Pattern.quote(id) + "(?![A-Za-z0-9_-])")
                        .matcher(preview.output()).find()) return false;
        var result = control.run(stop(id, "--yes"));
        return result.exitCode() == 0 && !status().containsKey(id);
    }

    private List<String> stop(String id, String confirmation) {
        return List.of("event", "stop", id, "--profile", profile, confirmation, "-f", "json", "--timeout", "8");
    }

    private Map<String, String> status() throws InputFailure, InterruptedException {
        var reply = control.run(List.of("event", "status", "--profile", profile, "-f", "json", "--timeout", "8"));
        if (reply.exitCode() != 0) throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        try {
            var root = DwsHistoryDecoder.parse(reply.output());
            if (!(root.get("identity") instanceof Map<?, ?> identity)
                    || !binding.organizationId().equals(identity.get("corp_id"))
                    || !binding.userId().equals(identity.get("user_id"))
                    || !root.containsKey("subscriptions")) throw invalid();
            if (root.get("subscriptions") == null) return Map.of();
            if (!(root.get("subscriptions") instanceof List<?> rows)) throw invalid();
            var result = new HashMap<String, String>();
            for (Object row : rows) {
                if (!(row instanceof Map<?, ?> entry)
                        || !(entry.get("subscribe_id") instanceof String id) || id.isBlank()
                        || !(entry.get("event_key") instanceof String key) || key.isBlank()
                        || result.put(id, key) != null) throw invalid();
            }
            return result;
        } catch (JsonException | RuntimeException malformed) {
            throw invalid();
        }
    }

    @Override public String toString() { return "DwsEventLease[redacted]"; }
}
