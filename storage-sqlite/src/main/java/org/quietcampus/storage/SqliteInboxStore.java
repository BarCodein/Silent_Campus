package org.quietcampus.storage;

import org.quietcampus.core.InboxStore;
import org.quietcampus.core.RevisionConflictException;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

public final class SqliteInboxStore implements InboxStore {
    static final String REPLAY_LOOKUP = """
            SELECT revision, kind, title, body, due_at, progress FROM items
            WHERE plugin=? AND account=? AND scope=? AND local_id=?""";

    private final SqliteDatabase database;

    public SqliteInboxStore(Path path) {
        database = new SqliteDatabase(path);
    }

    SqliteInboxStore(SqliteDatabase database) {
        this.database = database;
    }

    @Override
    public SourceState state(SourceKey source) {
        return database.read(connection -> {
            try (var query = connection.prepareStatement("""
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
            }
        });
    }

    @Override
    public List<RawItem> items(SourceKey source) {
        return database.read(connection -> loadItems(connection, source));
    }

    static List<RawItem> loadItems(Connection connection, SourceKey source) throws SQLException {
        try (var query = connection.prepareStatement("""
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
        }
    }

    @Override
    public void commit(SourceKey source, SourceState next, List<RawItem> items) {
        var page = orderedPage(items);
        database.write(connection -> {
            writePage(connection, source, next, page);
            return null;
        });
    }

    static void writePage(Connection connection, SourceKey source, SourceState next,
                          List<RawItem> page) throws SQLException {
        advance(connection, source, next);
        try (var write = connection.prepareStatement("""
                INSERT INTO items (plugin, account, scope, local_id, revision, kind, title, body,
                                   observed_at, due_at, progress) VALUES (?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(plugin, account, scope, local_id) DO UPDATE SET
                    revision=excluded.revision, kind=excluded.kind, title=excluded.title, body=excluded.body,
                    observed_at=excluded.observed_at, due_at=excluded.due_at, progress=excluded.progress
                WHERE excluded.revision > items.revision""");
             var existing = connection.prepareStatement(REPLAY_LOOKUP)) {
            bindSource(write, source);
            bindSource(existing, source);
            for (var item : page) {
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
                if (write.executeUpdate() == 0) {
                    verifyReplay(existing, item);
                }
            }
        }
    }

    // 同一键的旧修订先核对，避免本页较高修订先覆盖库中待比较的记录。
    // 保持不同键首次出现的顺序，同版重放保留第一次采集时刻。
    static List<RawItem> orderedPage(List<RawItem> items) {
        var ordered = new ArrayList<>(items);
        var firstIndex = new HashMap<ItemKey, Integer>();
        for (int i = 0; i < ordered.size(); i++) {
            firstIndex.putIfAbsent(ordered.get(i).key(), i);
        }
        if (firstIndex.size() != ordered.size()) {
            ordered.sort(Comparator.comparingInt((RawItem item) -> firstIndex.get(item.key()))
                    .thenComparingLong(RawItem::revision));
        }
        return ordered;
    }

    // 只有未写入的行需要回查，按完整主键定位。observedAt 不属于修订内容。
    private static void verifyReplay(PreparedStatement existing, RawItem item) throws SQLException {
        existing.setString(4, item.key().localId());
        try (var row = existing.executeQuery()) {
            if (!row.next() || row.getLong("revision") < item.revision()) {
                throw new IllegalStateException("Inbox write was ignored");
            }
            if (row.getLong("revision") > item.revision()) {
                return;
            }
            if (!item.kind().name().equals(row.getString("kind"))
                    || !item.title().equals(row.getString("title"))
                    || !item.body().equals(row.getString("body"))
                    || !item.dueAt().equals(readTime(row, "due_at"))
                    || !item.progress().name().equals(row.getString("progress"))) {
                throw new RevisionConflictException();
            }
        }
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

    static void bindSource(PreparedStatement statement, SourceKey source) throws SQLException {
        statement.setString(1, source.pluginId());
        statement.setString(2, source.account());
        statement.setString(3, source.scope());
    }
}
