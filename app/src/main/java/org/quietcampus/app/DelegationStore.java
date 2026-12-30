package org.quietcampus.app;

import org.quietcampus.core.TaskStore;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.storage.PrivateWorkspace;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** One exact enrollment per source item. A new enrollment never clears a dispatch record. */
final class DelegationStore {
    record Permit(UUID token, Instant until) {}
    record Attempt(UUID operation, UUID taskId, long version, long revision, RawItem.Kind kind) {
        boolean matches(TaskStore.Snapshot snapshot, RawItem item) {
            return taskId.equals(snapshot.task().id()) && version == snapshot.version()
                    && revision == item.revision() && kind == item.kind();
        }
    }

    private final PrivateWorkspace db;

    DelegationStore(PrivateWorkspace db) {
        this.db = db;
    }

    private static String key(ItemKey item) {
        var s = item.source();
        // Length prefixes keep separators in platform identifiers unambiguous.
        var data = new StringBuilder();
        for (String part : new String[]{s.pluginId(), s.account(), s.scope(), item.localId()}) {
            data.append(part.length()).append(':').append(part);
        }
        return UUID.nameUUIDFromBytes(data.toString().getBytes(StandardCharsets.UTF_8)).toString();
    }

    static String action(RawItem.Kind type) {
        return switch (type) {
            case QUIZ -> "offline.quiz";
            case ASSIGNMENT -> "offline.assignment";
            default -> throw new IllegalArgumentException("Unsupported delegation");
        };
    }

    void allow(RawItem item, Instant until) {
        db.putMetadata("delegate.allow." + key(item.key()), item.revision() + "|" + action(item.kind())
                + "|" + UUID.randomUUID() + "|" + until.toEpochMilli());
    }

    void revoke(ItemKey item) {
        String name = "delegate.allow." + key(item);
        synchronized (db) {
            var snapshot = db.metadataBatch(Set.of(name));
            db.updateMetadata(snapshot.version(), Map.of(), Set.of(name));
        }
    }

    Optional<Permit> find(RawItem item) {
        return db.metadata("delegate.allow." + key(item.key())).flatMap(value -> decode(item, value));
    }

    private static Optional<Permit> decode(RawItem item, String value) {
        var fields = value.split("\\|", -1);
        if (fields.length != 4 || !fields[0].equals(Long.toString(item.revision()))
                || !fields[1].equals(action(item.kind()))) return Optional.empty();
        return Optional.of(new Permit(UUID.fromString(fields[2]), Instant.ofEpochMilli(Long.parseLong(fields[3]))));
    }

    // Spend the enrollment before reading any question or invoking a solver. A repeated sync,
    // even after a crash or an invalid answer, cannot spend the same permission again.
    boolean claimPreparation(RawItem item, Permit expected) {
        String id = key(item.key());
        String allowed = "delegate.allow." + id;
        String prepared = "delegate.prepared." + id;
        String attempted = "delegate.attempt." + id;
        synchronized (db) {
            var snapshot = db.metadataBatch(Set.of(allowed, prepared, attempted));
            var values = snapshot.values();
            if (values.containsKey(attempted) || !values.containsKey(allowed)
                    || decode(item, values.get(allowed)).filter(expected::equals).isEmpty()
                    || expected.token().toString().equals(values.get(prepared))) return false;
            db.updateMetadata(snapshot.version(), Map.of(prepared, expected.token().toString()), Set.of());
            return true;
        }
    }

    Optional<Attempt> previous(ItemKey item) {
        return db.metadata("delegate.attempt." + key(item)).map(value -> {
            var f = value.split("\\|", -1);
            if (f.length != 5) throw new IllegalStateException("Invalid attempt");
            return new Attempt(UUID.fromString(f[0]), UUID.fromString(f[1]), Long.parseLong(f[2]),
                    Long.parseLong(f[3]), RawItem.Kind.valueOf(f[4]));
        });
    }

    // Record the operation before dispatch. Only the action journal can prove a dispatch outcome.
    void begin(ItemKey item, Attempt attempt) {
        String name = "delegate.attempt." + key(item);
        if (!insert(name, attempt.operation() + "|" + attempt.taskId()
                + "|" + attempt.version() + "|" + attempt.revision() + "|" + attempt.kind())) {
            throw new IllegalStateException("Already reserved");
        }
    }

    // Metadata has a workspace-wide version. Keep independent workers from racing over that version.
    private boolean insert(String name, String value) {
        synchronized (db) {
            var snapshot = db.metadataBatch(Set.of(name));
            if (snapshot.values().containsKey(name)) return false;
            db.updateMetadata(snapshot.version(), Map.of(name, value), Set.of());
            return true;
        }
    }

    // The encrypted report itself is the durable output. Refreshes read the same report, not a new push.
    boolean report(Attempt attempt) {
        return insert("delegate.completed." + attempt.operation(), attempt.taskId().toString());
    }

    Optional<UUID> completed(UUID operation) {
        return db.metadata("delegate.completed." + operation).map(UUID::fromString);
    }
}
