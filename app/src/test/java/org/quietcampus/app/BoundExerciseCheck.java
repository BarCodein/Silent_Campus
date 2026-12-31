package org.quietcampus.app;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.domain.RawItem;
import org.quietcampus.storage.PrivateWorkspace;

import java.time.Clock;
import java.time.Duration;

/** List details only. This entry point has no execution permit or solver. */
public final class BoundExerciseCheck {
    private BoundExerciseCheck() {}

    static boolean thirdWeek(RawItem item) {
        return MoocDelegation.thirdWeek(item);
    }

    public static void main(String[] args) {
        if (args.length != 1) return;
        java.util.function.Predicate<RawItem> target = switch (args[0]) {
            case "--week3-status-only" -> BoundExerciseCheck::thirdWeek;
            case "--status-only" -> MoocDelegation::eligible;
            default -> null;
        };
        if (target == null) return;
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
                var items = db.inbox().items(slot.source).stream().filter(target).toList();
                System.out.println("BOUND_TARGETS=" + items.size());
                if (items.size() != 1) throw new IllegalStateException();
                var context = new CourseConnector.Context(profile, match.accountLabel(),
                        java.util.List.of(slot.binding(match)), clock, Duration.ofMinutes(5));
                java.util.function.BiConsumer<String,Integer> diagnostics = (name, count) -> {
                    if (name.matches("[A-Z_]{1,52}") && count >= 0 && count <= 1000) {
                        System.out.println(name + "=" + count);
                    }
                };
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
