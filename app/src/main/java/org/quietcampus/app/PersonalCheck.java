package org.quietcampus.app;

import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncScheduler;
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
        if (args.length != 0) throw new IllegalArgumentException("No arguments expected");
        try {
            var vault = PersonalVault.currentUser();
            var profile = vault.load().orElseThrow();
            var clock = Clock.systemDefaultZone();
            try (var db = new PrivateWorkspace(vault.dataFile(), profile.key());
                 var sync = PersonalSync.live(executable(), profile, db.inbox(), clock)) {
                var requests = profile.bindings().keySet().stream().map(source -> {
                    sync.setEnabled(source, true);
                    return sync.request(source).toCompletableFuture();
                }).toList();
                CompletableFuture.allOf(requests.toArray(CompletableFuture[]::new)).get(120, TimeUnit.SECONDS);
                int current = 0;
                for (var entry : profile.bindings().entrySet()) {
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
                    if (db.inbox().state(source).lastSuccess().isEmpty()) {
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
