package org.quietcampus.storage;

import org.quietcampus.core.InboxStore;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;

public final class SqliteInboxStore implements InboxStore {
    private final String url;

    public SqliteInboxStore(Path path) {
        url = "jdbc:sqlite:" + path.toAbsolutePath().normalize();
        transaction(connection -> {
            try (var sql = connection.createStatement()) {
                int version;
                try (var result = sql.executeQuery("PRAGMA user_version")) {
                    version = result.getInt(1);
                }
                if (version == 1) {
                    return;
                }
                if (version != 0) {
                    throw new IllegalStateException("Unsupported schema version");
                }
                sql.execute("""
                        CREATE TABLE sources (
                            plugin TEXT NOT NULL, account TEXT NOT NULL, scope TEXT NOT NULL,
                            generation INTEGER NOT NULL, cursor TEXT, status TEXT NOT NULL, last_success TEXT,
                            PRIMARY KEY(plugin, account, scope)
                        )""");
                sql.execute("""
                        CREATE TABLE items (
                            plugin TEXT NOT NULL, account TEXT NOT NULL, scope TEXT NOT NULL, local_id TEXT NOT NULL,
                            revision INTEGER NOT NULL, kind TEXT NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL,
                            observed_at TEXT NOT NULL, due_at TEXT, progress TEXT NOT NULL,
                            PRIMARY KEY(plugin, account, scope, local_id)
                        )""");
                sql.execute("PRAGMA user_version = 1");
            }
        });
    }

    @Override
    public SourceState state(SourceKey source) {
        try (var connection = DriverManager.getConnection(url);
             var query = connection.prepareStatement("""
                     SELECT generation, cursor, status, last_success FROM sources
                     WHERE plugin=? AND account=? AND scope=?""")) {
            bindSource(query, source);
            try (var row = query.executeQuery()) {
                if (!row.next()) {
                    return SourceState.initial();
                }
                return new SourceState(row.getLong("generation"), Optional.ofNullable(row.getString("cursor")),
                        SourceState.Status.valueOf(row.getString("status")), readTime(row, "last_success"));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read source state", e);
        }
    }

    @Override
    public List<RawItem> items(SourceKey source) {
        try (var connection = DriverManager.getConnection(url);
             var query = connection.prepareStatement("""
                     SELECT local_id, revision, kind, title, body, observed_at, due_at, progress FROM items
                     WHERE plugin=? AND account=? AND scope=? ORDER BY local_id""")) {
            bindSource(query, source);
            var items = new ArrayList<RawItem>();
            try (var row = query.executeQuery()) {
                while (row.next()) {
                    items.add(new RawItem(new ItemKey(source, row.getString("local_id")), row.getLong("revision"),
                            RawItem.Kind.valueOf(row.getString("kind")), row.getString("title"),
                            row.getString("body"), Instant.parse(row.getString("observed_at")),
                            readTime(row, "due_at"), RawItem.Progress.valueOf(row.getString("progress"))));
                }
            }
            return List.copyOf(items);
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read inbox", e);
        }
    }

    @Override
    public void commit(SourceKey source, SourceState next, List<RawItem> items) {
        transaction(connection -> {
            advance(connection, source, next);
            try (var write = connection.prepareStatement("""
                    INSERT INTO items (plugin, account, scope, local_id, revision, kind, title, body,
                                       observed_at, due_at, progress) VALUES (?,?,?,?,?,?,?,?,?,?,?)
                    ON CONFLICT(plugin, account, scope, local_id) DO UPDATE SET
                        revision=excluded.revision, kind=excluded.kind, title=excluded.title, body=excluded.body,
                        observed_at=excluded.observed_at, due_at=excluded.due_at, progress=excluded.progress
                    WHERE excluded.revision > items.revision""")) {
                bindSource(write, source);
                for (var item : items) {
                    if (!source.equals(item.key().source())) {
                        throw new IllegalArgumentException("Unexpected source");
                    }
                    write.setString(4, item.key().localId());
                    write.setLong(5, item.revision());
                    write.setString(6, item.kind().name());
                    write.setString(7, item.title());
                    write.setString(8, item.body());
                    write.setString(9, item.observedAt().toString());
                    write.setString(10, item.dueAt().map(Instant::toString).orElse(null));
                    write.setString(11, item.progress().name());
                    write.executeUpdate();
                }
            }
        });
    }

    private static void advance(Connection connection, SourceKey source, SourceState next) throws SQLException {
        String statement = next.generation() == 1
                ? """
                  INSERT INTO sources (plugin, account, scope, generation, cursor, status, last_success)
                  VALUES (?,?,?,?,?,?,?) ON CONFLICT(plugin, account, scope) DO NOTHING"""
                : """
                  UPDATE sources SET generation=?4, cursor=?5, status=?6, last_success=?7
                  WHERE plugin=?1 AND account=?2 AND scope=?3 AND generation=?8""";
        try (var update = connection.prepareStatement(statement)) {
            bindSource(update, source);
            update.setLong(4, next.generation());
            update.setString(5, next.cursor().orElse(null));
            update.setString(6, next.status().name());
            update.setString(7, next.lastSuccess().map(Instant::toString).orElse(null));
            if (next.generation() != 1) {
                update.setLong(8, next.generation() - 1);
            }
            if (update.executeUpdate() != 1) {
                throw new ConcurrentModificationException("Stale source generation");
            }
        }
    }

    private static Optional<Instant> readTime(ResultSet row, String field) throws SQLException {
        return Optional.ofNullable(row.getString(field)).map(Instant::parse);
    }

    private static void bindSource(PreparedStatement statement, SourceKey source) throws SQLException {
        statement.setString(1, source.pluginId());
        statement.setString(2, source.account());
        statement.setString(3, source.scope());
    }

    @FunctionalInterface
    private interface Write {
        void run(Connection connection) throws SQLException;
    }

    private void transaction(Write work) {
        try (var connection = DriverManager.getConnection(url)) {
            connection.setAutoCommit(false);
            try {
                work.run(connection);
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Inbox transaction failed", e);
        }
    }
}
