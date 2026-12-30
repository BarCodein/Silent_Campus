package org.quietcampus.app;

import org.quietcampus.desktop.FocusStats;
import org.quietcampus.desktop.ForegroundApps;
import org.quietcampus.storage.PrivateWorkspace;
import org.quietcampus.storage.SqliteActivityStore;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Confined to the host thread. Only the latest foreground sample crosses threads. */
final class PersonalFocus implements AutoCloseable {
    interface Monitor {
        Runnable start(Consumer<String> receive);

        static Monitor windows() {
            return receive -> {
                var apps = new ForegroundApps();
                apps.start(receive);
                return apps::close;
            };
        }
    }

    private record Sample(Instant at, String app) {}
    private final Clock clock;
    private final PrivateWorkspace db;
    private final SqliteActivityStore store;
    private final Monitor monitor;
    private final Map<String, String> aliases = new HashMap<>();
    private AtomicReference<Sample> latest;
    private Runnable stop;
    private Instant from;
    private Instant until;
    private Sample last;
    private Instant segment;
    private boolean collect;

    PersonalFocus(Clock clock, PrivateWorkspace db, SqliteActivityStore store, Monitor monitor) {
        this.clock = clock;
        this.db = db;
        this.store = store;
        this.monitor = monitor;
    }

    void setCollect(boolean enabled) {
        if (enabled == collect) return;
        collect = enabled;
        if (enabled) beginMonitoring();
        else stopMonitoring(clock.instant());
    }

    void change(int minutes) {
        if (minutes < 0 || minutes > 1440) throw new IllegalArgumentException("Invalid focus duration");
        Instant now = clock.instant();
        finish(now);
        if (minutes > 0) {
            from = now;
            until = now.plus(Duration.ofMinutes(minutes));
            beginMonitoring();
        }
    }

    private void beginMonitoring() {
        if (!collect || until == null || stop != null) return;
        // A late callback from an old session must not be attributed to a new one.
        var slot = new AtomicReference<Sample>();
        latest = slot;
        stop = monitor.start(app -> slot.set(new Sample(clock.instant(), app)));
    }

    private void stopMonitoring(Instant now) {
        if (stop == null) return;
        stop.run();
        stop = null;
        sample(now);
        flushUsage(now.isBefore(until) ? now : until);
        latest = null;
        last = null;
        segment = null;
    }

    private String alias(String name) {
        return aliases.computeIfAbsent(name, n -> {
            String lookup = "focus.id." + UUID.nameUUIDFromBytes(n.getBytes(StandardCharsets.UTF_8));
            return db.metadata(lookup).orElseGet(() -> {
                String id = "app-" + UUID.randomUUID();
                var current = db.metadataBatch(java.util.Set.of(lookup));
                db.updateMetadata(current.version(), Map.of(lookup, id, "focus.name." + id, n), java.util.Set.of());
                return id;
            });
        });
    }

    private void flushUsage(Instant end) {
        if (last == null || segment == null || last.app().isEmpty()) return;
        // Suspend, stalled monitor or lock screen: do not assign the whole gap to the last application.
        Instant cap = last.at().plusSeconds(2);
        if (end.isAfter(cap)) end = cap;
        if (end.isAfter(segment)) {
            store.recordUsage(UUID.randomUUID(), alias(last.app()), segment, end);
            segment = end;
        }
    }

    private void sample(Instant now) {
        if (latest == null) return;
        Sample value = latest.getAndSet(null);
        if (value == null || value.at().isBefore(from) || !value.at().isBefore(until)
                || value.at().isAfter(now) || last != null && value.at().isBefore(last.at())) return;
        if (last == null || !last.app().equals(value.app()) || value.at().isAfter(last.at().plusSeconds(3))) {
            flushUsage(value.at());
            segment = value.at();
        }
        last = value;
    }

    boolean tick() {
        if (until == null) return false;
        Instant now = clock.instant();
        if (!now.isBefore(until) || now.isBefore(from)) {
            finish(now);
            return true;
        }
        sample(now);
        if (now.isBefore(from.plusSeconds(60))) return false;
        flushUsage(now);
        recordThrough(now);
        return true;
    }

    private void recordThrough(Instant end) {
        if (end.isAfter(from)) {
            store.recordSession(UUID.randomUUID(), from, end);
            from = end;
        }
    }

    private void finish(Instant now) {
        if (until == null) return;
        stopMonitoring(now);
        recordThrough(now.isAfter(until) ? until : now);
        until = null;
        from = null;
    }

    FocusStats snapshot() {
        tick();
        Instant now = clock.instant();
        LocalDate today = now.atZone(clock.getZone()).toLocalDate();
        var day = store.daily(today, today.plusDays(1), clock.getZone()).getFirst();
        var usage = new HashMap<String, Duration>();
        day.usage().forEach((id, duration) -> db.metadata("focus.name." + id)
                .ifPresent(name -> usage.merge(name, duration, Duration::plus)));
        Duration time = day.focus();
        if (until != null) {
            Instant start = today.atStartOfDay(clock.getZone()).toInstant();
            if (from.isAfter(start)) start = from;
            if (now.isAfter(start)) time = time.plus(Duration.between(start, now));
            if (segment != null && last != null && !last.app().isEmpty()) {
                Instant since = segment.isBefore(start) ? start : segment;
                Instant end = now.isAfter(last.at().plusSeconds(2)) ? last.at().plusSeconds(2) : now;
                if (end.isAfter(since)) usage.merge(last.app(), Duration.between(since, end), Duration::plus);
            }
        }
        return new FocusStats(Optional.ofNullable(until), time, usage);
    }

    @Override public void close() { finish(clock.instant()); }
}
