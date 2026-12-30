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
        String configured = System.getenv("QUIETCAMPUS_DWS");
        if (configured != null && !configured.isBlank()) return Path.of(configured);
        return Path.of(".local", "dws-p0", "dws.exe").toAbsolutePath().normalize();
    }

    public static void main(String[] args) {
        boolean listen = args.length == 1 && args[0].equals("--listen");
        if (!listen && args.length != 0) throw new IllegalArgumentException("Unknown check");
        try {
            var vault = PersonalVault.currentUser();
            var profile = vault.load().orElseThrow();
            var clock = Clock.systemDefaultZone();
            try (var db = new PrivateWorkspace(vault.dataFile(), profile.key());
                 var sync = PersonalSync.live(executable(), profile, db.inbox(), clock)) {
                var enabled = profile.bindings().keySet().stream().filter(s -> !PersonalHost.paused(db, s)).toList();
                if (enabled.isEmpty()) throw new IllegalStateException("No enabled sources");
                var requests = enabled.stream().map(source -> {
                    sync.setEnabled(source, true);
                    return sync.request(source).toCompletableFuture();
                }).toList();
                if (listen) {
                    var count = new java.util.concurrent.atomic.AtomicInteger();
                    sync.listen(source -> count.incrementAndGet());
                    long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
                    while (System.nanoTime() < limit && enabled.stream()
                            .anyMatch(source -> sync.state(source) == DwsEvents.State.CONNECTING)) {
                        Thread.sleep(200);
                    }
                    for (var source : enabled) {
                        System.out.println("mode=" + profile.bindings().get(source).kind() + " event=" + sync.state(source));
                    }
                    System.out.println("signals=" + count.get());
                    if (enabled.stream().anyMatch(source -> sync.state(source) != DwsEvents.State.LISTENING)) {
                        throw new IllegalStateException("Incomplete readiness");
                    }
                }
                CompletableFuture.allOf(requests.toArray(CompletableFuture[]::new)).get(120, TimeUnit.SECONDS);
                int current = 0;
                for (var entry : profile.bindings().entrySet()) {
                    if (!enabled.contains(entry.getKey())) continue;
                    var state = db.inbox().state(entry.getKey());
                    if (state.status() == SourceState.Status.CURRENT) current++;
                    System.out.println("mode=" + entry.getValue().kind() + " status=" + state.status()
                            + " items=" + db.inbox().items(entry.getKey()).size()
                            + " generation=" + state.generation());
                }
                if (current != requests.size() || requests.stream()
                        .anyMatch(r -> r.join().stop() != SyncScheduler.Stop.CURRENT)) {
                    throw new IllegalStateException("Incomplete read");
                }
            }
            try (var db = new PrivateWorkspace(vault.dataFile(), profile.key())) {
                for (var source : profile.bindings().keySet()) {
                    if (!PersonalHost.paused(db, source) && db.inbox().state(source).lastSuccess().isEmpty()) {
                        throw new IllegalStateException("No persisted success");
                    }
                }
                System.out.println("PERSONAL_CHECK_OK reopened=true");
            }
        } catch (Exception failure) {
            System.err.println("Personal check stopped: " + failure.getClass().getSimpleName());
            System.exit(2);
        }
    }
}
