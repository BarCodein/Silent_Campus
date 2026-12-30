package org.quietcampus.storage;

import org.quietcampus.core.TaskStore;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.quietcampus.storage.StoredTime.decode;
import static org.quietcampus.storage.StoredTime.encode;

/** 单文件待发队列。投递方按 key 去重，外部投递成功后再提交回执。 */
public final class SqliteReminderStore {
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
    private final LocalStateDatabase database;
    private final Clock clock;

    public SqliteReminderStore(Path file, Clock clock) {
        this.clock = Objects.requireNonNull(clock);
        database = new LocalStateDatabase(file, """
                CREATE TABLE IF NOT EXISTS reminders (
                    id TEXT PRIMARY KEY, task_id TEXT, plugin TEXT, account TEXT, scope TEXT,
                    planned TEXT NOT NULL, ready TEXT NOT NULL, token TEXT, attempts INTEGER NOT NULL DEFAULT 0,
                    status TEXT NOT NULL, changed TEXT NOT NULL, managed INTEGER NOT NULL,
                    CHECK ((task_id IS NOT NULL AND plugin IS NULL AND account IS NULL AND scope IS NULL)
                        OR (task_id IS NULL AND plugin IS NOT NULL AND account IS NOT NULL AND scope IS NOT NULL))
                ) STRICT""", """
                CREATE INDEX IF NOT EXISTS reminders_ready ON reminders(ready,id)
                    WHERE status='PENDING'""", """
                CREATE INDEX IF NOT EXISTS reminders_task ON reminders(task_id) WHERE managed=1""", """
                CREATE TABLE IF NOT EXISTS scanned_tasks (task_id TEXT PRIMARY KEY, version INTEGER NOT NULL) STRICT""");
    }

    public record Ref(Optional<UUID> taskId, Optional<SourceKey> source) {
        public Ref {
            if (taskId.isPresent() == source.isPresent()) {
                throw new IllegalArgumentException("Expected one reminder reference");
            }
            source.ifPresent(key -> {
                LocalStateDatabase.alias(key.account());
                LocalStateDatabase.alias(key.scope());
            });
        }

        public static Ref task(UUID id) {
            return new Ref(Optional.of(id), Optional.empty());
        }

        public static Ref source(SourceKey source) {
            return new Ref(Optional.empty(), Optional.of(source));
        }

        @Override public String toString() {
            return taskId.isPresent() ? "Ref[task]" : "Ref[source]";
        }
    }

    public record Lease(String key, Ref ref, UUID token, Instant expiresAt, int attempts) {
        @Override public String toString() {
            return "Lease[attempts=" + attempts + "]";
        }
    }

    public enum Status { PENDING, ACKNOWLEDGED, CANCELLED }

    public record Receipt(Status status, Instant changedAt, int attempts, Optional<Instant> nextAttempt) {
        @Override public String toString() {
            return "Receipt[status=" + status + ", attempts=" + attempts + "]";
        }
    }

    public boolean enqueue(String key, Ref ref, Instant at) {
        if (!KEY.matcher(key).matches() || key.startsWith("auto:")) {
            throw new IllegalArgumentException("Invalid reminder key");
        }
        return database.write(connection -> insert(connection, key, ref, at, false, clock.instant()));
    }

    private static boolean insert(Connection connection, String key, Ref ref, Instant at,
                                  boolean managed, Instant now) throws SQLException {
        try (var write = connection.prepareStatement("""
                INSERT INTO reminders(id,task_id,plugin,account,scope,planned,ready,status,changed,managed)
                VALUES (?,?,?,?,?,?,?,'PENDING',?,?) ON CONFLICT(id) DO NOTHING""")) {
            write.setString(1, key);
            write.setString(2, ref.taskId().map(UUID::toString).orElse(null));
            write.setString(3, ref.source().map(SourceKey::pluginId).orElse(null));
            write.setString(4, ref.source().map(SourceKey::account).orElse(null));
            write.setString(5, ref.source().map(SourceKey::scope).orElse(null));
            write.setString(6, encode(at));
            write.setString(7, encode(at));
            write.setString(8, encode(now));
            write.setInt(9, managed ? 1 : 0);
            if (write.executeUpdate() == 1) {
                return true;
            }
        }
        try (var lookup = connection.prepareStatement("SELECT * FROM reminders WHERE id=?")) {
            lookup.setString(1, key);
            try (var row = lookup.executeQuery()) {
                if (!row.next() || !reference(row).equals(ref) || !decode(row.getString("planned")).equals(at)) {
                    throw new IllegalStateException("Conflicting reminder identity");
                }
                return false;
            }
        }
    }

    private static Ref reference(ResultSet row) throws SQLException {
        String task = row.getString("task_id");
        return task == null ? Ref.source(new SourceKey(row.getString("plugin"),
                row.getString("account"), row.getString("scope"))) : Ref.task(UUID.fromString(task));
    }

    public Optional<Receipt> receipt(String key) {
        return database.read(connection -> {
            try (var query = connection.prepareStatement("SELECT * FROM reminders WHERE id=?")) {
                query.setString(1, key);
                try (var row = query.executeQuery()) {
                    if (!row.next()) {
                        return Optional.empty();
                    }
                    var status = Status.valueOf(row.getString("status"));
                    var ready = decode(row.getString("ready"));
                    return Optional.of(new Receipt(status, decode(row.getString("changed")), row.getInt("attempts"),
                            status == Status.PENDING ? Optional.of(ready) : Optional.empty()));
                }
            }
        });
    }

    public Optional<Lease> claim(Duration lease) {
        if (!lease.isPositive() || lease.compareTo(Duration.ofDays(1)) > 0) {
            throw new IllegalArgumentException("Expected lease in (0, 24h]");
        }
        return database.write(connection -> {
            var now = clock.instant();
            var expires = now.plus(lease);
            var token = UUID.randomUUID();
            try (var claim = connection.prepareStatement("""
                    UPDATE reminders SET ready=?,token=?,attempts=attempts+1,changed=?
                    WHERE id=(SELECT id FROM reminders WHERE status='PENDING' AND ready<=?
                              ORDER BY ready,id LIMIT 1) RETURNING *""")) {
                claim.setString(1, encode(expires));
                claim.setString(2, token.toString());
                claim.setString(3, encode(now));
                claim.setString(4, encode(now));
                try (var row = claim.executeQuery()) {
                    if (!row.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new Lease(row.getString("id"), reference(row), token, expires,
                            Math.toIntExact(row.getLong("attempts"))));
                }
            }
        });
    }

    public boolean acknowledge(Lease lease) {
        return finish(lease, Status.ACKNOWLEDGED, null, false);
    }

    public boolean snooze(Lease lease, Instant until) {
        return finish(lease, Status.PENDING, Objects.requireNonNull(until), false);
    }

    public boolean fail(Lease lease) {
        return finish(lease, Status.PENDING, null, true);
    }

    private boolean finish(Lease lease, Status status, Instant until, boolean retry) {
        return database.write(connection -> {
            var now = clock.instant();
            if (until != null && !until.isAfter(now)) {
                throw new IllegalArgumentException("Expected a future reminder");
            }
            long seconds = Math.min(3600L, 30L << Math.min(7, lease.attempts() - 1));
            var ready = retry ? now.plusSeconds(seconds) : until == null ? now : until;
            try (var update = connection.prepareStatement("""
                    UPDATE reminders SET status=?,ready=?,token=NULL,changed=?
                    WHERE id=? AND status='PENDING' AND token=? AND ready>? AND attempts=?""")) {
                update.setString(1, status.name());
                update.setString(2, encode(ready));
                update.setString(3, encode(now));
                update.setString(4, lease.key());
                update.setString(5, lease.token().toString());
                update.setString(6, encode(now));
                update.setInt(7, lease.attempts());
                return update.executeUpdate() == 1;
            }
        });
    }

    public boolean cancel(String key) {
        return database.write(connection -> {
            try (var update = connection.prepareStatement("""
                    UPDATE reminders SET status='CANCELLED', token=NULL, changed=?
                    WHERE id=? AND status='PENDING'""")) {
                update.setString(1, encode(clock.instant()));
                update.setString(2, key);
                return update.executeUpdate() == 1;
            }
        });
    }

    /** 完整读取后一次提交补偿。只管理本方法排入的提醒，不影响手动排入项。 */
    public int rescan(TaskStore store, Duration lead) {
        if (lead.isNegative()) {
            throw new IllegalArgumentException("Negative reminder lead");
        }
        record Candidate(UUID id, long version, Optional<Instant> at) {}
        var candidates = new ArrayList<Candidate>();
        Optional<TaskStore.Cursor> cursor = Optional.empty();
        do {
            var page = store.page(TaskStore.Query.all(), cursor, 200);
            for (var snapshot : page.entries()) {
                var task = snapshot.task();
                var at = switch (task.status()) {
                    case OPEN, NEEDS_CONFIRMATION -> task.dueAt().map(due -> due.minus(lead));
                    case COMPLETED, CANCELLED -> Optional.<Instant>empty();
                };
                candidates.add(new Candidate(task.id(), snapshot.version(), at));
            }
            cursor = page.next();
        } while (cursor.isPresent());
        return database.write(connection -> {
            int added = 0;
            var now = clock.instant();
            try (var mark = connection.prepareStatement("""
                    INSERT INTO scanned_tasks VALUES(?,?) ON CONFLICT(task_id)
                    DO UPDATE SET version=excluded.version WHERE version<excluded.version""");
                 var cancel = connection.prepareStatement("""
                    UPDATE reminders SET status='CANCELLED',token=NULL,changed=?
                    WHERE managed=1 AND task_id=? AND status='PENDING'""");
                 var adjust = connection.prepareStatement("""
                    UPDATE reminders SET planned=?,ready=?,changed=?
                    WHERE id=? AND status='PENDING' AND attempts=0 AND planned<>?""")) {
                for (var candidate : candidates) {
                    String id = candidate.id().toString();
                    String key = "auto:" + id + ":" + candidate.version();
                    mark.setString(1, id);
                    mark.setLong(2, candidate.version());
                    if (mark.executeUpdate() == 0) {
                        // 提前量改变只调整从未领取的同版待发项，不打断稍后提醒、退避或在途租约。
                        if (candidate.at().isPresent()) {
                            String at = encode(candidate.at().get());
                            adjust.setString(1, at);
                            adjust.setString(2, at);
                            adjust.setString(3, encode(now));
                            adjust.setString(4, key);
                            adjust.setString(5, at);
                            adjust.executeUpdate();
                        }
                        continue;
                    }
                    cancel.setString(1, encode(now));
                    cancel.setString(2, id);
                    cancel.executeUpdate();
                    if (candidate.at().isPresent() && insert(connection, key,
                            Ref.task(candidate.id()), candidate.at().get(), true, now)) {
                        added++;
                    }
                }
            }
            return added;
        });
    }
}
