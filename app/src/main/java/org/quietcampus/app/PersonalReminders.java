package org.quietcampus.app;

import org.quietcampus.core.MessageDecision;
import org.quietcampus.core.ReminderPlanner;
import org.quietcampus.core.TaskStore;
import org.quietcampus.desktop.WorkspaceCommand;
import org.quietcampus.desktop.WorkspaceSnapshot;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.SqliteReminderStore;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** Only anonymous delivery IDs and leases enter the reminder DB. Content stays in the encrypted store. */
final class PersonalReminders {
    interface Sink {
        void task(String eventId, UUID task);
        void message(String eventId, ItemKey item);
        default void verifyResult(String eventId, UUID task) {
            throw new IllegalStateException("No handler for unresolved submissions");
        }
    }

    private final SqliteReminderStore store;
    private final Clock clock;
    private final ReminderPlanner planner;
    private final TaskStore tasks;
    private final Map<String, SqliteReminderStore.Lease> shown = new HashMap<>();
    private final Map<String, ItemKey> messages = new HashMap<>();
    private final Set<String> scheduled = new HashSet<>();
    private final Set<String> relevant = new HashSet<>();

    PersonalReminders(SqliteReminderStore store, Clock clock, TaskStore tasks) {
        this.store = store;
        this.clock = clock;
        this.tasks = tasks;
        this.planner = new ReminderPlanner(clock);
    }

    void reconcile(WorkspaceSnapshot snapshot, Predicate<RawItem> allowsImmediate) {
        reconcile(snapshot, allowsImmediate, Set.of());
    }

    void reconcile(WorkspaceSnapshot snapshot, Predicate<RawItem> allowsImmediate, Set<UUID> awaitingReceipt) {
        relevant.clear();
        messages.clear();
        var kept = new HashSet<ItemKey>();
        var imminent = new HashSet<UUID>();
        var plan = planner.plan(tasks, snapshot.focus().until().isPresent());
        plan.urgent().forEach(entry -> imminent.add(entry.task().id()));
        var items = new HashMap<ItemKey, RawItem>();
        for (var item : snapshot.items()) items.put(item.key(), item);
        for (var task : snapshot.tasks()) {
            // Managed conversations always notify by message revision. Only a user-created
            // follow-up has its own deadline, even if an automatic task would be imminent.
            boolean chat = task.evidence().stream().anyMatch(k -> snapshot.flags().containsKey(k)
                    && snapshot.flags().get(k).conversationRule());
            if (chat) {
                boolean manual = task.evidence().stream().anyMatch(k -> snapshot.inbox().containsKey(k)
                        && snapshot.inbox().get(k).followUp().filter(task.id()::equals).isPresent());
                if (!manual || !imminent.contains(task.id())) continue;
            }
            kept.addAll(task.evidence());
            if (!chat && awaitingReceipt.contains(task.id())) {
                enqueue("verify:" + task.id() + ":" + tasks.find(task.id()).orElseThrow().version(),
                        SqliteReminderStore.Ref.task(task.id()), clock.instant());
                continue;
            }
            if (task.status() != Task.Status.OPEN && task.status() != Task.Status.NEEDS_CONFIRMATION) continue;
            if (task.dueAt().filter(due -> !due.isAfter(clock.instant())).isPresent()) continue;
            boolean urgent = task.evidence().stream().anyMatch(key -> urgent(snapshot, key));
            if (!urgent && !imminent.contains(task.id())) continue;
            var latest = task.evidence().stream().map(items::get).filter(java.util.Objects::nonNull)
                    .map(RawItem::observedAt).max(Instant::compareTo).orElse(Instant.EPOCH);
            String key = "task:" + task.id() + ":" + tasks.find(task.id()).orElseThrow().version();
            if (!imminent.contains(task.id()) && task.evidence().stream()
                    .filter(k -> urgent(snapshot, k)).map(items::get).filter(java.util.Objects::nonNull)
                    .noneMatch(allowsImmediate) && !existing(key)) continue;
            enqueue(key, SqliteReminderStore.Ref.task(task.id()), latest);
        }
        for (var item : snapshot.items()) {
            if (kept.contains(item.key()) || !urgent(snapshot, item.key())) continue;
            var mark = snapshot.inbox().get(item.key());
            if (mark != null && (mark.read() || mark.archived())) continue;
            var source = item.key().source();
            if (snapshot.flags().get(item.key()).conversationRule()
                    && (!snapshot.settings().remindersEnabled() || snapshot.activity().get(source).paused())) continue;
            boolean notice = PersonalTimeline.classroomNotice(item);
            if (notice && (snapshot.activity().get(source).paused()
                    || item.dueAt().map(due -> !clock.instant().isBefore(due))
                    .orElseGet(() -> !item.observedAt().isAfter(clock.instant().minusSeconds(600))))) continue;
            String opaque = String.join("\0", source.pluginId(), source.account(), source.scope(), item.key().localId());
            String key = "msg:" + UUID.nameUUIDFromBytes(opaque.getBytes(StandardCharsets.UTF_8))
                    + (notice ? ":class-event" : ":" + item.revision());
            if (!allowsImmediate.test(item) && !existing(key)) continue;
            messages.put(key, item.key());
            enqueue(key, SqliteReminderStore.Ref.source(source), item.observedAt());
        }
        shown.keySet().removeIf(key -> {
            if (relevant.contains(key)) return false;
            store.cancel(key);
            return true;
        });
    }

    private boolean existing(String key) {
        return scheduled.contains(key) || store.receipt(key).isPresent();
    }

    private static boolean urgent(WorkspaceSnapshot snapshot, ItemKey key) {
        var flags = snapshot.flags().get(key);
        return flags != null && flags.delivery() == MessageDecision.Delivery.URGENT;
    }

    private void enqueue(String key, SqliteReminderStore.Ref ref, Instant at) {
        relevant.add(key);
        if (!scheduled.contains(key)) {
            store.enqueue(key, ref, at);
            scheduled.add(key);
        }
    }

    void deliver(Sink sink, boolean enabled) {
        if (!enabled) return;
        shown.values().removeIf(lease -> !lease.expiresAt().isAfter(clock.instant()));
        for (int i = 0; i < 12 && shown.size() < 12; i++) {
            var claimed = store.claim(Duration.ofMinutes(5));
            if (claimed.isEmpty()) break;
            var lease = claimed.get();
            String key = lease.key();
            if (!relevant.contains(key)) {
                store.cancel(key);
                continue;
            }
            shown.put(key, lease);
            try {
                if (key.startsWith("verify:")) sink.verifyResult(key, lease.ref().taskId().orElseThrow());
                else if (lease.ref().taskId().isPresent()) sink.task(key, lease.ref().taskId().get());
                else sink.message(key, messages.get(key));
            } catch (RuntimeException failure) {
                shown.remove(key);
                store.fail(lease);
                throw failure;
            }
        }
    }

    void reply(WorkspaceCommand.Reminder command) {
        var lease = shown.get(command.eventId());
        if (lease == null) throw new IllegalStateException("Unknown reminder");
        boolean accepted = command.snoozeUntil().map(until -> store.snooze(lease, until))
                .orElseGet(() -> store.acknowledge(lease));
        if (!accepted) throw new IllegalStateException("Expired reminder");
        shown.remove(command.eventId());
    }

    void release() {
        for (var lease : shown.values()) store.fail(lease);
        shown.clear();
    }
}
