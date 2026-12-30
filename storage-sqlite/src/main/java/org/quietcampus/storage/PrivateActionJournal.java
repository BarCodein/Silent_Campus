package org.quietcampus.storage;

import org.quietcampus.core.ActionJournal;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ConcurrentModificationException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** 私有工作区内的防重日志。操作号永久保留，只有 NOT_SENT 可释放对应动作。 */
public final class PrivateActionJournal implements ActionJournal {
    public static final int MAX_ENTRIES = 65536;
    private static final String TABLE = """
            CREATE TABLE private_actions (
                operation TEXT PRIMARY KEY CHECK(length(operation)=36),
                effect TEXT NOT NULL CHECK(length(effect)=36),
                binding TEXT NOT NULL CHECK(length(binding)=36),
                status TEXT NOT NULL CHECK(status IN ('PENDING','UNKNOWN','CONFIRMED','REJECTED','NOT_SENT'))
            ) STRICT""";
    private static final String INDEX = """
            CREATE UNIQUE INDEX action_effect ON private_actions(effect) WHERE status<>'NOT_SENT'""";
    private final SqliteDatabase database;

    public PrivateActionJournal(PrivateWorkspace db) {
        database = Objects.requireNonNull(db).database();
    }

    static void prepare(Connection connection) throws SQLException {
        try (var sql = connection.createStatement()) {
            boolean seen = false;
            try (var rows = sql.executeQuery("SELECT sql FROM sqlite_schema WHERE name='private_actions'")) {
                if (rows.next()) {
                    seen = true;
                    if (!TABLE.equals(rows.getString(1))) throw new IllegalStateException("Invalid action schema");
                }
            }
            if (!seen) {
                sql.execute(TABLE);
                sql.execute(INDEX);
            } else {
                try (var rows = sql.executeQuery("SELECT sql FROM sqlite_schema WHERE name='action_effect'")) {
                    if (!rows.next() || !INDEX.equals(rows.getString(1))) {
                        throw new IllegalStateException("Invalid action index");
                    }
                }
            }
        }
    }

    @Override public Optional<Entry> find(UUID operationId) {
        Objects.requireNonNull(operationId);
        return database.read(connection -> find(connection, operationId));
    }

    private static Optional<Entry> find(Connection connection, UUID operationId) throws SQLException {
        try (var query = connection.prepareStatement(
                "SELECT effect,binding,status FROM private_actions WHERE operation=?")) {
            query.setString(1, operationId.toString());
            try (var row = query.executeQuery()) {
                if (!row.next()) return Optional.empty();
                try {
                    return Optional.of(new Entry(operationId, UUID.fromString(row.getString(1)),
                            UUID.fromString(row.getString(2)), Status.valueOf(row.getString(3))));
                } catch (IllegalArgumentException invalid) {
                    throw new IllegalStateException("Invalid action record");
                }
            }
        }
    }

    @Override public boolean reserve(Entry pending) {
        if (pending.status() != Status.PENDING) throw new IllegalArgumentException("Expected pending action");
        return database.write(connection -> {
            try (var insert = connection.prepareStatement("""
                    INSERT INTO private_actions(operation,effect,binding,status)
                    VALUES (?,?,?,'PENDING') ON CONFLICT DO NOTHING""")) {
                insert.setString(1, pending.operationId().toString());
                insert.setString(2, pending.effectKey().toString());
                insert.setString(3, pending.binding().toString());
                if (insert.executeUpdate() == 0) return false;
            }
            // 先检测重复，即使达到容量也能安全辨认重试。新记录超限时整笔撤销。
            try (var statement = connection.createStatement();
                 var count = statement.executeQuery("SELECT count(*) FROM private_actions")) {
                if (!count.next() || count.getLong(1) > MAX_ENTRIES) {
                    throw new IllegalStateException("Action journal full");
                }
            }
            return true;
        });
    }

    @Override public Entry transition(Entry expected, Status next) {
        return database.write(connection -> {
            if (find(connection, expected.operationId()).filter(expected::equals).isEmpty()) {
                throw new ConcurrentModificationException("Action journal changed");
            }
            var result = expected.transition(next);
            try (var update = connection.prepareStatement("""
                    UPDATE private_actions SET status=?
                    WHERE operation=? AND effect=? AND binding=? AND status=?""")) {
                update.setString(1, result.status().name());
                update.setString(2, expected.operationId().toString());
                update.setString(3, expected.effectKey().toString());
                update.setString(4, expected.binding().toString());
                update.setString(5, expected.status().name());
                if (update.executeUpdate() != 1) {
                    throw new ConcurrentModificationException("Action journal changed");
                }
            }
            return result;
        });
    }
}
