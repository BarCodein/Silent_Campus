package org.quietcampus.dingtalk;

import com.github.cliftonlabs.json_simple.JsonException;
import org.quietcampus.api.InputFailure;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.quietcampus.dingtalk.HistoryWindow.invalid;

/** Temporary subscription ownership must come from the CLI's control channel, never an IM frame. */
final class DwsEventLease {
    enum Stage { READY, OWNERSHIP, PREVIEW, RECHECK, STOP, CONFIRMATION, CONTESTED }

    @FunctionalInterface
    interface Control {
        DwsHistoryReader.Reply run(List<String> command) throws InputFailure, InterruptedException;
    }

    private static final Pattern ID = Pattern.compile("[a-zA-Z0-9_][a-zA-Z0-9_-]{0,255}");
    private static final Set<String> PREVIEW_FIELDS = Set.of("action", "identity", "subscribe_id");
    private static final Set<String> EXPLICIT_PREVIEW = Set.of("action", "identity", "subscribe_id", "all", "dry_run");
    // The listener allows 65 s for shutdown. Leave 15 s for pipe draining, late readiness
    // and consumer exit, and reserve one full 10 s control request before each read-back.
    private static final long LAST_CHECK_START = TimeUnit.SECONDS.toNanos(40);
    private final DwsBinding binding;
    private final Control control;
    private final String event;
    private final String profile;
    private final Map<String, String> previous;
    private String subscription;
    private volatile boolean contested;
    private boolean attempted;
    private volatile boolean released;
    private volatile Stage stage = Stage.READY;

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
        if (!line.startsWith("[event] ready ") || contested) return false;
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
        if (!event.equals(key) || id == null || !ID.matcher(id).matches()) return false;
        if (subscription != null && !id.equals(subscription)) {
            contested = true;
            return false;
        }
        if (attempted || previous.containsKey(id)) return false;
        subscription = id;
        return true;
    }

    Stage stage() {
        return contested ? Stage.CONTESTED : stage;
    }

    boolean release() throws InputFailure, InterruptedException {
        String id;
        synchronized (this) {
            id = subscription;
            if (id == null || contested || attempted) return released;
            attempted = true;
        }
        // Do not block the control-channel reader while invoking a separate process. A second
        // ready ID arriving during preview must still be able to revoke this stop.
        long started = System.nanoTime();
        stage = Stage.OWNERSHIP;
        var current = status();
        if (contested) return false;
        if (!current.containsKey(id)) return released = true;
        if (!event.equals(current.get(id))) return false;
        stage = Stage.PREVIEW;
        var preview = control.run(stop(id, "--dry-run"));
        if (preview.exitCode() != 0) return released = confirmGone(id, started);
        if (!targetsOnly(preview, id) || contested) return false;
        // Preview is a separate process. A disconnect or replacement may have raced it.
        stage = Stage.RECHECK;
        var checked = status();
        if (contested) return false;
        if (!checked.containsKey(id)) return released = true;
        if (!event.equals(checked.get(id))) return false;
        stage = Stage.STOP;
        try {
            control.run(stop(id, "--yes"));
        } catch (InputFailure failure) {
            if (failure.reason() == InputFailure.Reason.LOGIN_REQUIRED) throw failure;
            // A lost or undecodable response may follow a successful stop. Never resend it.
        }
        return released = confirmGone(id, started);
    }

    private boolean confirmGone(String id, long started) throws InputFailure, InterruptedException {
        // The consumer can expire while stop is running, and status can lag behind a successful
        // exit. Only a complete response for this account proves the subscription is gone.
        stage = Stage.CONFIRMATION;
        for (int delay : new int[] {0, 200, 800}) {
            if (delay > 0) TimeUnit.MILLISECONDS.sleep(delay);
            if (contested || System.nanoTime() - started > LAST_CHECK_START) return false;
            try {
                var after = status(false);
                if (!after.containsKey(id)) return !contested;
                if (!event.equals(after.get(id))) return false;
            } catch (InputFailure failure) {
                if (failure.reason() != InputFailure.Reason.UNAVAILABLE) throw failure;
            }
        }
        return false;
    }

    private static boolean targetsOnly(DwsHistoryReader.Reply preview, String id) {
        try {
            // In DWS 1.0.74 action and identity are descriptive strings, not a second target.
            var root = DwsHistoryDecoder.parse(preview.output());
            // Some clients explicitly include both flags. Require a single-target dry run,
            // rejecting omitted partners, strings masquerading as booleans and extra targets.
            if (!id.equals(root.get("subscribe_id"))) return false;
            if (!PREVIEW_FIELDS.containsAll(root.keySet())
                    && !(EXPLICIT_PREVIEW.equals(root.keySet()) && Boolean.FALSE.equals(root.get("all"))
                    && Boolean.TRUE.equals(root.get("dry_run")))) return false;
            return root.keySet().stream().filter(PREVIEW_FIELDS::contains).map(root::get)
                    .allMatch(value -> value instanceof String text
                            && !text.isBlank() && !text.contains("--all")
                            && text.chars().noneMatch(Character::isISOControl)
                            && StandardCharsets.UTF_8.newEncoder().canEncode(text));
        } catch (JsonException | InputFailure | RuntimeException malformed) {
            return false;
        }
    }

    private List<String> stop(String id, String confirmation) {
        return List.of("event", "stop", id, "--profile", profile, confirmation, "-f", "json", "--timeout", "8");
    }

    private Map<String, String> status() throws InputFailure, InterruptedException {
        return status(true);
    }

    private Map<String, String> status(boolean requireActive) throws InputFailure, InterruptedException {
        var reply = control.run(List.of("event", "status", "--profile", profile, "-f", "json", "--timeout", "8"));
        if (reply.exitCode() != 0 && reply.output().isBlank()) throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        try {
            var root = DwsHistoryDecoder.parse(reply.output());
            DwsHistoryDecoder.checkErrors(root, reply.exitCode());
            DwsHistoryDecoder.checkAccount(root, binding.organizationId(), binding.userId());
            if (!(root.get("identity") instanceof Map<?, ?> identity)
                    || !binding.organizationId().equals(identity.get("corp_id"))
                    || !binding.userId().equals(identity.get("user_id"))
                    || root.containsKey("user_id") && !binding.userId().equals(root.get("user_id"))
                    || root.containsKey("paginationKnown") && !Boolean.TRUE.equals(root.get("paginationKnown"))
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
                    if (entry.containsKey("user_id") && !binding.userId().equals(entry.get("user_id"))) throw invalid();
                    // Unknown states cannot authorize a stop. On read-back any valid row
                    // still counts as present, even if the service is removing it.
                    if (entry.containsKey("status") && (!(entry.get("status") instanceof String state)
                            || state.isBlank() || requireActive && !"active".equalsIgnoreCase(state))) throw invalid();
                }
            }
            return result;
        } catch (JsonException | RuntimeException malformed) {
            throw invalid();
        }
    }

    @Override public String toString() { return "DwsEventLease[redacted]"; }
}
