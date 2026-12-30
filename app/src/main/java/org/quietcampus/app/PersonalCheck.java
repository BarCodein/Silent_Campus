package org.quietcampus.app;

import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncScheduler;
import org.quietcampus.dingtalk.DwsEvents;
import org.quietcampus.storage.PrivateWorkspace;

import java.nio.file.Path;
import java.time.Clock;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Explicit one-shot real integration check. Outputs only anonymous counts and status. */
public final class PersonalCheck {
    private PersonalCheck() {}

    static Path executable() {
        return DwsLocation.executable();
    }

    public static void main(String[] args) {
        boolean pair = args.length == 1 && args[0].equals("--enrolled-pair");
        boolean listen = pair || args.length == 1 && args[0].equals("--listen");
        if (!listen && args.length != 0) throw new IllegalArgumentException("Unknown check");
        try {
            var vault = PersonalVault.currentUser();
            var profile = vault.load().orElseThrow();
            var clock = Clock.systemDefaultZone();
            var totals = new java.util.HashMap<org.quietcampus.domain.SourceKey, Integer>();
            boolean ready = true;
            try (var db = PrivateWorkspace.openExisting(vault.dataFile(), profile.key());
                 var sync = PersonalSync.live(executable(), profile, db, clock)) {
                var bindings = sync.chatScope().bindings();
                var enabled = bindings.keySet().stream().filter(s -> !PersonalHost.paused(db, s)).toList();
                if (enabled.isEmpty()) throw new IllegalStateException("No enabled sources");
                if (pair && (!profile.bindings().equals(bindings) || enabled.size() != 2
                        || bindings.values().stream().map(b -> b.kind()).distinct().count() != 2)) {
                    throw new IllegalStateException("Unexpected selection");
                }
                for (var key : enabled) totals.put(key, db.inbox().items(key).size());
                if (pair) new PersonalTimeline(db, bindings, clock, true);
                var requests = enabled.stream().map(source -> {
                    sync.setEnabled(source, true);
                    return sync.request(source).toCompletableFuture();
                }).toList();
                if (listen) {
                    sync.listen(source -> {});
                    long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
                    while (System.nanoTime() < limit && enabled.stream()
                            .anyMatch(source -> sync.state(source) == DwsEvents.State.CONNECTING)) {
                        Thread.sleep(200);
                    }
                    for (var source : enabled) {
                        System.out.println("mode=" + bindings.get(source).kind() + " event=" + sync.state(source));
                    }
                    System.out.println("signals=" + sync.signals());
                    if (enabled.stream().anyMatch(source -> sync.state(source) != DwsEvents.State.LISTENING)) {
                        System.out.println("EVENT_NOT_READY fallback=history");
                        ready = false;
                    }
                }
                CompletableFuture.allOf(requests.toArray(CompletableFuture[]::new)).get(120, TimeUnit.SECONDS);
                int current = 0;
                for (var entry : bindings.entrySet()) {
                    if (!enabled.contains(entry.getKey())) continue;
                    var state = db.inbox().state(entry.getKey());
                    int count = db.inbox().items(entry.getKey()).size();
                    int added = count - totals.put(entry.getKey(), count);
                    if (state.status() == SourceState.Status.CURRENT) current++;
                    System.out.println("mode=" + entry.getValue().kind() + " status=" + state.status()
                            + " items=" + count + " added=" + added
                            + " generation=" + state.generation());
                }
                if (current != requests.size() || requests.stream()
                        .anyMatch(r -> r.join().stop() != SyncScheduler.Stop.CURRENT)) {
                    throw new IllegalStateException("Incomplete read");
                }
            }
            if (pair) {
                for (var binding : profile.bindings().values()) DwsEvents.requireIdle(executable(), binding);
                System.out.println("EVENT_IDLE_OK kinds=2");
            }
            try (var db = PrivateWorkspace.openExisting(vault.dataFile(), profile.key())) {
                for (var source : ChatScope.read(db, profile).entries().keySet()) {
                    if (totals.containsKey(source) && totals.get(source) != db.inbox().items(source).size()) {
                        throw new IllegalStateException("Unexpected count on reopen");
                    }
                    if (!PersonalHost.paused(db, source) && db.inbox().state(source).lastSuccess().isEmpty()) {
                        throw new IllegalStateException("No persisted success");
                    }
                }
                if (!ready) throw new IllegalStateException("Incomplete readiness");
                System.out.println("PERSONAL_CHECK_OK reopened=true");
            }
        } catch (Exception failure) {
            System.err.println("Personal check stopped: " + failure.getClass().getSimpleName());
            System.exit(2);
        }
    }
}
