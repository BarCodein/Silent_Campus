package org.quietcampus.app;

import org.quietcampus.domain.RawItem;
import org.quietcampus.storage.PrivateWorkspace;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Task-level owner closure for an exercise whose automatic submit outcome remains unknown.
 * The original action journal entry is never changed.
 */
final class ExerciseClosure {
    private static final String PREFIX = "mooc.owner-confirmed.v1.";
    private static final String FORMAT = "1";

    record Closed(int used, int total, Instant confirmedAt) {}

    private ExerciseClosure() {}

    static Optional<Closed> find(PrivateWorkspace db, RawItem item) {
        var fields = db.metadata(key(item)).orElse("").split("\\|", -1);
        if (fields.length != 4 || !FORMAT.equals(fields[0])) return Optional.empty();
        try {
            int used = Integer.parseInt(fields[2]), total = Integer.parseInt(fields[3]);
            if (used <= 0 || total <= 0 || used > total) return Optional.empty();
            return Optional.of(new Closed(used, total, Instant.parse(fields[1])));
        } catch (RuntimeException invalid) {
            return Optional.empty();
        }
    }

    static Closed confirm(PrivateWorkspace db, Clock clock, RawItem item, int used, int total) {
        if (used <= 0 || total <= 0 || used > total)
            throw new IllegalArgumentException("Invalid platform count");
        var existing = find(db, item);
        if (existing.isPresent()) return existing.get();
        var now = clock.instant();
        db.putMetadata(key(item), FORMAT + "|" + now + "|" + used + "|" + total);
        return new Closed(used, total, now);
    }

    private static String key(RawItem item) {
        return PREFIX + UUID.nameUUIDFromBytes(("owner-confirmed/" + DelegationStore.key(item.key()))
                .getBytes(StandardCharsets.UTF_8));
    }
}
