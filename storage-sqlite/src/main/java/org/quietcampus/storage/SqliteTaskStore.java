package org.quietcampus.storage;

import org.quietcampus.domain.Task;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** 与收件箱共用同一路径。任务版本独立于来源的 generation 和原始记录的 revision。 */
public final class SqliteTaskStore {
    private final SqliteDatabase database;

    public SqliteTaskStore(Path path) {
        database = new SqliteDatabase(path);
    }

    SqliteTaskStore(SqliteDatabase database) {
        this.database = database;
    }

    public record Snapshot(Task task, long version) {
        public Snapshot {
            Objects.requireNonNull(task);
            if (version < 1) {
                throw new IllegalArgumentException("Expected a persisted task version");
            }
        }
    }

    public Optional<Snapshot> find(UUID id) {
        Objects.requireNonNull(id);
        return database.read(connection -> TaskRows.find(connection, id));
    }

    /** 截止时间升序，无截止排最后。同一时刻按标准 UUID 文本升序。 */
    public TaskPage page(TaskQuery query, Optional<TaskPage.Cursor> after, int limit) {
        Objects.requireNonNull(query);
        Objects.requireNonNull(after);
        if (limit < 1 || limit > 200) {
            throw new IllegalArgumentException("Expected a page size between 1 and 200");
        }
        if (after.isPresent() && !query.equals(after.get().query())) {
            throw new IllegalArgumentException("Cursor belongs to a different query");
        }
        return database.read(connection -> TaskPagination.load(connection, query, after, limit));
    }

    /**
     * 首次创建传 0，修改传上次读取的版本。相同内容的直接重试不推进版本。
     * 不同内容的过期写入抛 ConcurrentModificationException，调用方应重新加载后决定是否合并。
     */
    public Snapshot save(Task task, long expectedVersion) {
        Objects.requireNonNull(task);
        if (expectedVersion < 0) {
            throw new IllegalArgumentException("Negative task version");
        }
        return database.write(connection -> {
            // 已持有写锁，比较、替换任务及全部证据之间不会插入其他写入。
            var previous = TaskRows.find(connection, task.id());
            long version = previous.map(Snapshot::version).orElse(0L);
            if (previous.isPresent() && task.equals(previous.get().task())
                    && (expectedVersion == version || expectedVersion == version - 1)) {
                return previous.get();
            }
            if (expectedVersion != version) {
                throw new ConcurrentModificationException("Stale task version");
            }
            var saved = new Snapshot(task, Math.incrementExact(version));
            writeTask(connection, saved);
            var oldEvidence = previous.map(snapshot -> snapshot.task().evidence()).orElse(List.of());
            if (!oldEvidence.equals(task.evidence())) {
                replaceEvidence(connection, task, oldEvidence.size());
            }
            try (var sql = connection.createStatement()) {
                if (sql.executeUpdate("UPDATE task_catalog SET token=hex(randomblob(16)) WHERE singleton=1") != 1) {
                    throw new IllegalStateException("Missing task catalog");
                }
            }
            return saved;
        });
    }

    private static void writeTask(Connection connection, Snapshot snapshot) throws SQLException {
        var task = snapshot.task();
        try (var write = connection.prepareStatement("""
                INSERT INTO tasks(id, version, title, status, urgency, handler, due_second, due_nano)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                    version=excluded.version, title=excluded.title, status=excluded.status,
                    urgency=excluded.urgency, handler=excluded.handler,
                    due_second=excluded.due_second, due_nano=excluded.due_nano""")) {
            write.setString(1, task.id().toString());
            write.setLong(2, snapshot.version());
            write.setString(3, task.title());
            write.setString(4, task.status().name());
            write.setString(5, task.urgency().name());
            write.setString(6, task.handler().name());
            if (task.dueAt().isPresent()) {
                var due = task.dueAt().get();
                write.setLong(7, due.getEpochSecond());
                write.setInt(8, due.getNano());
            } else {
                write.setNull(7, Types.BIGINT);
                write.setInt(8, 0);
            }
            if (write.executeUpdate() != 1) {
                throw new IllegalStateException("Task write was ignored");
            }
        }
    }

    private static void replaceEvidence(Connection connection, Task task, int previousCount) throws SQLException {
        String id = task.id().toString();
        try (var clear = connection.prepareStatement("DELETE FROM task_evidence WHERE task_id=?")) {
            clear.setString(1, id);
            if (clear.executeUpdate() != previousCount) {
                throw new IllegalStateException("Incomplete evidence removal");
            }
        }
        if (task.evidence().isEmpty()) {
            return;
        }
        try (var insert = connection.prepareStatement("""
                INSERT INTO task_evidence(task_id, position, plugin, account, scope, local_id)
                VALUES (?, ?, ?, ?, ?, ?)""")) {
            insert.setString(1, id);
            int position = 0;
            for (var key : task.evidence()) {
                insert.setInt(2, position++);
                insert.setString(3, key.source().pluginId());
                insert.setString(4, key.source().account());
                insert.setString(5, key.source().scope());
                insert.setString(6, key.localId());
                if (insert.executeUpdate() != 1) {
                    throw new IllegalStateException("Evidence write was ignored");
                }
            }
        }
    }
}
