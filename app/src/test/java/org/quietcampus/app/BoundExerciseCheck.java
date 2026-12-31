package org.quietcampus.app;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.domain.RawItem;
import org.quietcampus.storage.PrivateWorkspace;

import java.time.Clock;
import java.time.Duration;

/** Manually invoked, one named exercise only. No sync, credential export or automatic retry. */
public final class BoundExerciseCheck {
    private BoundExerciseCheck() {}

    public static void main(String[] args) {
        if (args.length != 1 || !"--status-only".equals(args[0])) return;
        run(null);
    }

    static void run(java.time.Instant consentEnd) {
        try {
            var vault = PersonalVault.currentUser();
            var clock = Clock.systemDefaultZone();
            var root = vault.preferencesFile().getParent().getParent();
            var slot = CourseConnectorHost.Slot.PUBLIC;
            try (var db = PrivateWorkspace.openExisting(vault.dataFile(), vault.load().orElseThrow().key())) {
                if (PersonalHost.paused(db, slot.source)) throw new IllegalStateException();
                var fields = db.metadata(slot.metadata()).orElseThrow().split("\n", -1);
                if (fields.length != 3) throw new IllegalStateException();
                var profile = root.resolve("MOOC-P0").resolve("Chrome");
                CourseConnectorHost.checkProfile(profile);
                var match = slot.checked(slot.selection(profile, java.util.Optional.empty(), clock),
                        new CourseConnector.Match(fields[0], fields[1], fields[2]));
                var items = db.inbox().items(slot.source).stream().filter(MoocDelegation::eligible).toList();
                System.out.println("BOUND_TARGETS=" + items.size());
                if (items.size() != 1) throw new IllegalStateException();
                var context = new CourseConnector.Context(profile, match.accountLabel(),
                        java.util.List.of(slot.binding(match)), clock, Duration.ofMinutes(5));
                java.util.function.BiConsumer<String,Integer> diagnostics = (name, count) -> {
                    if (name.matches("[A-Z_]{1,52}") && count >= 0 && count <= 1000) {
                        System.out.println(name + "=" + count);
                    }
                };
                if (consentEnd != null) {
                    var item = items.getFirst();
                    if (!consentEnd.isAfter(clock.instant()) || consentEnd.isAfter(clock.instant().plusSeconds(900))) {
                        throw new IllegalArgumentException();
                    }
                    var permit = new MoocDelegation.Permit(item.key(), item.revision(), consentEnd);
                    var result = LiveMoocExercise.run(db, context, item, permit,
                            () -> clock.instant().isBefore(consentEnd), diagnostics, false);
                    System.out.println("DECISION=" + result.result());
                    return;
                }
                try (var session = org.quietcampus.mooc.MoocExercise.open(context, items.getFirst(), diagnostics)) {
                    if (session == null) throw new IllegalStateException();
                    System.out.println("STATUS_OPEN=1");
                }
            }
        } catch (Exception | LinkageError failure) {
            System.out.println("STATUS_STOP=" + failure.getClass().getSimpleName());
            System.exit(1);
        }
    }
}
