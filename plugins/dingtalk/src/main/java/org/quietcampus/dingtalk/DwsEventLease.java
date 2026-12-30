package org.quietcampus.dingtalk;

import com.github.cliftonlabs.json_simple.JsonException;
import org.quietcampus.api.InputFailure;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.quietcampus.dingtalk.HistoryWindow.invalid;

/** Temporary subscription ownership must come from the CLI's control channel, never an IM frame. */
final class DwsEventLease {
    @FunctionalInterface
    interface Control {
        DwsHistoryReader.Reply run(List<String> command) throws InputFailure, InterruptedException;
    }

    private static final Pattern ID = Pattern.compile("[a-zA-Z0-9_][a-zA-Z0-9_-]{0,255}");
    private static final Set<String> PREVIEW_FIELDS = Set.of("action", "identity", "subscribe_id");
    private final DwsBinding binding;
    private final Control control;
    private final String event;
    private final String profile;
    private final Map<String, String> previous;
    private String subscription;
    private boolean contested;
    private boolean attempted;
    private boolean released;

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
        if (!line.startsWith("[event] ready ") || contested || attempted) return false;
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
        if (subscription != null && !id.equals(subscription)) {
            contested = true;
            return false;
        }
        subscription = id;
        return true;
    }

    synchronized boolean release() throws InputFailure, InterruptedException {
        var id = subscription;
        if (id == null || contested || attempted) return released;
        attempted = true;
        var current = status();
        if (!current.containsKey(id)) return released = true;
        if (!event.equals(current.get(id))) return false;
        if (!targetsOnly(control.run(stop(id, "--dry-run")), id)) return false;
        // Preview is a separate process. A disconnect or replacement may have raced it.
        var checked = status();
        if (!checked.containsKey(id)) return released = true;
        if (!event.equals(checked.get(id))) return false;
        var result = control.run(stop(id, "--yes"));
        released = result.exitCode() == 0 && !status().containsKey(id);
        return released;
    }

    private static boolean targetsOnly(DwsHistoryReader.Reply preview, String id) {
        if (preview.exitCode() != 0 || preview.output().contains("--all")) return false;
        try {
            // In DWS 1.0.74 action and identity are descriptive strings, not a second target.
            var root = DwsHistoryDecoder.parse(preview.output());
            return id.equals(root.get("subscribe_id")) && PREVIEW_FIELDS.containsAll(root.keySet())
                    && root.values().stream().allMatch(String.class::isInstance);
        } catch (JsonException | InputFailure | RuntimeException malformed) {
            return false;
        }
    }

    private List<String> stop(String id, String confirmation) {
        return List.of("event", "stop", id, "--profile", profile, confirmation, "-f", "json", "--timeout", "8");
    }

    private Map<String, String> status() throws InputFailure, InterruptedException {
        var reply = control.run(List.of("event", "status", "--profile", profile, "-f", "json", "--timeout", "8"));
        if (reply.exitCode() != 0 && reply.output().isBlank()) throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        try {
            var root = DwsHistoryDecoder.parse(reply.output());
            DwsHistoryDecoder.checkErrors(root, reply.exitCode());
            DwsHistoryDecoder.checkAccount(root, binding.organizationId(), binding.userId());
            if (!(root.get("identity") instanceof Map<?, ?> identity)
                    || !binding.organizationId().equals(identity.get("corp_id"))
                    || !binding.userId().equals(identity.get("user_id"))
                    || root.containsKey("hasMore") && !Boolean.FALSE.equals(root.get("hasMore"))
                    || root.containsKey("complete") && !Boolean.TRUE.equals(root.get("complete"))
                    || root.get("nextPageToken") != null && !"".equals(root.get("nextPageToken"))
                    || !root.containsKey("subscriptions")) throw invalid();
            if (root.get("subscriptions") == null) return Map.of();
            if (!(root.get("subscriptions") instanceof List<?> rows)) throw invalid();
            var result = new HashMap<String, String>();
            for (Object row : rows) {
                if (!(row instanceof Map<?, ?> entry)
                        || !(entry.get("subscribe_id") instanceof String id) || id.isBlank()
                        || !(entry.get("event_key") instanceof String key) || key.isBlank()
                        || result.put(id, key) != null) throw invalid();
                DwsHistoryDecoder.checkErrors(entry, 0);
                if (id.equals(subscription)) {
                    DwsHistoryDecoder.checkScope(entry, binding);
                    if (entry.containsKey("status") && (!(entry.get("status") instanceof String state)
                            || !"active".equalsIgnoreCase(state))) throw invalid();
                }
            }
            return result;
        } catch (JsonException | RuntimeException malformed) {
            throw invalid();
        }
    }

    @Override public String toString() { return "DwsEventLease[redacted]"; }
}
