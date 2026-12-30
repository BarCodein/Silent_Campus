package org.quietcampus.app;

import org.quietcampus.dingtalk.CheckInRehearsal;
import org.quietcampus.dingtalk.GroupCheckIn.Activity;
import org.quietcampus.dingtalk.GroupCheckIn.Attempt;
import org.quietcampus.dingtalk.GroupCheckIn.Permit;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.storage.PrivateWorkspace;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A second guard in addition to the per-target action journal. Two different messages
 * or two activities in one approval window share the same, non-releasable slot.
 */
final class CheckInLedger implements CheckInRehearsal.Ledger {
    private final PrivateWorkspace db;
    private final Permit permit;
    private final String key;
    private final String binding;

    CheckInLedger(PrivateWorkspace db, Permit permit) {
        this.db = db;
        this.permit = permit;
        var group = permit.group();
        // DwsBinding forbids control characters. Do not key by a display name or chat message.
        String window = String.join("\0", "checkin-window-v1", group.organizationId(), group.userId(),
                group.conversationId(), permit.from().toString(), permit.until().toString());
        key = "checkin.once." + UUID.nameUUIDFromBytes(window.getBytes(StandardCharsets.UTF_8));
        var source = permit.source();
        binding = String.join(".", encode(source.pluginId()), encode(source.account()), encode(source.scope()));
    }

    @Override public boolean reserve(Attempt attempt) {
        var activity = attempt.activity();
        if (!permit.id().equals(attempt.permit()) || !permit.active(attempt.reservedAt())
                || !permit.active(activity.start()) || !permit.group().equals(activity.owner())
                || !permit.source().equals(activity.card().source()) || activity.start().isAfter(attempt.reservedAt())
                || !attempt.reservedAt().isBefore(activity.end())) throw new IllegalArgumentException("Invalid attempt");
        var snapshot = db.metadataBatch(Set.of(key));
        if (!snapshot.values().isEmpty()) return false;
        String entry = String.join("|", "1", permit.id().toString(), binding, attempt.operation().toString(),
                attempt.reservedAt().toString(), encode(activity.card().localId()), Long.toString(activity.revision()),
                activity.alias().toString(), activity.start().toString(), activity.end().toString());
        db.updateMetadata(snapshot.version(), Map.of(key, entry), Set.of());
        return true;
    }

    Optional<Attempt> previous() {
        return db.metadata(key).map(value -> {
            try {
                var fields = value.split("\\|", -1);
                if (fields.length != 10 || !"1".equals(fields[0]) || !permit.id().toString().equals(fields[1])
                        || !binding.equals(fields[2])) throw new IllegalArgumentException();
                var localId = new String(Base64.getUrlDecoder().decode(fields[5]), StandardCharsets.UTF_8);
                var item = new ItemKey(permit.source(), localId);
                var activity = new Activity(permit.group(), item, Long.parseLong(fields[6]),
                        UUID.fromString(fields[7]), Instant.parse(fields[8]), Instant.parse(fields[9]));
                return new Attempt(permit.id(), UUID.fromString(fields[3]), activity, Instant.parse(fields[4]));
            } catch (RuntimeException invalid) {
                // Never echo a malformed value, or treat it as an unused grant.
                throw new IllegalStateException("Incompatible check-in reservation");
            }
        });
    }

    private static String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
}
