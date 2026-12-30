package org.quietcampus.app;

import org.quietcampus.app.ChatTrace.Trigger;
import org.quietcampus.core.SyncScheduler;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/** Confined to the host worker. One slot per consent, one outstanding wake-up per slot. */
final class ChatPolls {
    record Start(SourceKey source, Trigger trigger) {}

    private static final class Slot {
        Instant last;
        Instant requested;
        Instant notBefore;
        Trigger trigger;
        boolean active;
        boolean listening;
        int failures;

        Instant due(boolean fast) {
            Instant at = last == null ? requested : last.plusSeconds(fast ? 4 : 120);
            if (requested != null && requested.isBefore(at)) at = requested;
            return notBefore != null && notBefore.isAfter(at) ? notBefore : at;
        }
    }

    private final Clock clock;
    private final Map<SourceKey, Slot> slots = new LinkedHashMap<>();
    // When both classes are ready, give ordinary chats at least one turn in four.
    // Either class borrows all unused turns. Within a class the oldest deadline wins.
    private static final int PRIORITY_BURST = 3;
    private int consecutivePriority;
    private Instant previous;

    ChatPolls(Clock clock) {
        this.clock = clock;
    }

    void wake(SourceKey source, Trigger trigger) {
        var slot = slots.computeIfAbsent(source, ignored -> new Slot());
        if (slot.requested == null) {
            slot.requested = clock.instant();
            slot.trigger = trigger;
        }
    }

    void remove(SourceKey source) {
        slots.remove(source);
    }

    void complete(SourceKey source, SyncScheduler.Stop stop) {
        var slot = slots.get(source);
        if (slot == null || !slot.active) return;
        slot.active = false;
        if (stop == SyncScheduler.Stop.CURRENT || stop == SyncScheduler.Stop.PAGE_LIMIT) {
            slot.failures = 0;
            // A slow success may already be overdue. Leave a full tick before another read.
            slot.notBefore = clock.instant().plusSeconds(1);
        } else {
            int seconds = stop == SyncScheduler.Stop.LOGIN_REQUIRED || stop == SyncScheduler.Stop.INVALID_DATA
                    ? 120 : Math.min(120, 5 << Math.min(5, slot.failures));
            slot.failures = Math.min(5, slot.failures + 1);
            slot.notBefore = clock.instant().plusSeconds(seconds);
        }
    }

    Optional<Start> next(Predicate<SourceKey> urgent, Predicate<SourceKey> listening) {
        Instant now = clock.instant();
        if (previous != null && now.isBefore(previous)) {
            for (var slot : slots.values()) {
                slot.last = now;
                slot.notBefore = null;
                if (slot.requested != null) slot.requested = now;
            }
            previous = null;
        }
        if (previous != null && now.isBefore(previous.plusSeconds(1))
                || slots.values().stream().filter(slot -> slot.active).count() >= 4) return Optional.empty();
        SourceKey priority = null;
        SourceKey ordinary = null;
        Instant priorityDue = null;
        Instant ordinaryDue = null;
        for (var entry : slots.entrySet()) {
            var key = entry.getKey();
            var slot = entry.getValue();
            boolean live = listening.test(key);
            if (live && !slot.listening && slot.last != null) wake(key, Trigger.RECONNECT);
            slot.listening = live;
            if (slot.active) continue;
            boolean important = urgent.test(key);
            var due = slot.due(important && !live);
            if (due.isAfter(now)) continue;
            // Already-listening chats have coverage at startup. Promote actual signals
            // and reconnects so a queued event does not wait behind the whole directory.
            if (important && (!live || slot.trigger == Trigger.EVENT || slot.trigger == Trigger.RECONNECT)) {
                if (priorityDue == null || due.isBefore(priorityDue)) {
                    priority = key;
                    priorityDue = due;
                }
            } else if (ordinaryDue == null || due.isBefore(ordinaryDue)) {
                ordinary = key;
                ordinaryDue = due;
            }
        }
        if (priority == null && ordinary == null) return Optional.empty();
        boolean prefer = priority != null && (ordinary == null || consecutivePriority < PRIORITY_BURST);
        var selected = prefer ? priority : ordinary;
        consecutivePriority = prefer ? Math.min(PRIORITY_BURST, consecutivePriority + 1) : 0;
        previous = now;
        var slot = slots.get(selected);
        slot.active = true;
        var reason = slot.trigger != null ? slot.trigger : slot.failures > 0 ? Trigger.RECONNECT : Trigger.TIMER;
        slot.last = now;
        slot.requested = null;
        slot.trigger = null;
        return Optional.of(new Start(selected, reason));
    }
}
