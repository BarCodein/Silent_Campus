package org.quietcampus.storage;

import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.CancellationException;

/** 仅读取明确选定来源的本地最新修订。时间基准为 observedAt，不代表平台发布时间。 */
public final class SqliteHistory {
    static final String CANDIDATES = """
            SELECT local_id, observed_at FROM items WHERE plugin=? AND account=? AND scope=?""";
    static final String LOOKUP = """
            SELECT revision,kind,title,body,observed_at,due_at,progress FROM items
            WHERE plugin=? AND account=? AND scope=? AND local_id=?""";
    private static final Comparator<Position> ORDER = Comparator.comparing(Position::observed).reversed()
            .thenComparing(p -> p.key.source().pluginId())
            .thenComparing(p -> p.key.source().account())
            .thenComparing(p -> p.key.source().scope())
            .thenComparing(p -> p.key.localId());
    private final Path file;
    private final SqliteDatabase memory;

    /** 打开已有文件，不建库、不升级。加密库使用 PrivateWorkspace.history()。 */
    public SqliteHistory(Path inboxFile) {
        this(inboxFile.toAbsolutePath().normalize(), null);
    }

    SqliteHistory(Path file, SqliteDatabase memory) {
        this.file = file;
        this.memory = memory;
    }

    public record Query(Set<SourceKey> sources, Optional<Instant> fromInclusive,
                        Optional<Instant> untilExclusive, String search) {
        public Query {
            sources = checked(sources);
            Objects.requireNonNull(fromInclusive);
            Objects.requireNonNull(untilExclusive);
            if (fromInclusive.isPresent() && untilExclusive.isPresent()
                    && !fromInclusive.get().isBefore(untilExclusive.get())) {
                throw new IllegalArgumentException("Invalid observation time range");
            }
            if (search.length() > 256 || search.indexOf(0) >= 0) {
                throw new IllegalArgumentException("Invalid history search");
            }
        }

        @Override public String toString() {
            return "HistoryQuery[sources=" + sources.size() + ", filtered=" + !search.isEmpty() + "]";
        }
    }

    private record Position(Instant observed, ItemKey key) {}

    public static final class Cursor {
        private final Path file;
        private final Query query;
        private final Map<SourceKey, Long> versions;
        private final Position last;

        private Cursor(Path file, Query query, Map<SourceKey, Long> versions, Position last) {
            this.file = file;
            this.query = query;
            this.versions = versions;
            this.last = last;
        }

        @Override public String toString() {
            return "HistoryCursor[opaque]";
        }
    }

    public record Page(List<RawItem> entries, Optional<Cursor> next, Map<SourceKey, Long> generations) {
        public Page {
            entries = List.copyOf(entries);
            Objects.requireNonNull(next);
            generations = Map.copyOf(generations);
        }

        @Override public String toString() {
            return "HistoryPage[size=" + entries.size() + ", hasNext=" + next.isPresent() + "]";
        }
    }

    private static Set<SourceKey> checked(Set<SourceKey> selected) {
        var sources = Set.copyOf(selected);
        if (sources.isEmpty() || sources.size() > 128) {
            throw new IllegalArgumentException("Expected 1 to 128 explicit sources");
        }
        return sources;
    }

    private <T> T read(SqliteDatabase.Operation<T> operation) {
        if (memory != null) {
            return memory.read(operation);
        }
        var url = "jdbc:sqlite:" + file.toUri().toASCIIString() + "?mode=ro";
        return SqliteDatabase.transaction(url, "BEGIN", connection -> {
            try (var sql = connection.createStatement()) {
                sql.execute("PRAGMA query_only=ON");
                try (var row = sql.executeQuery("PRAGMA user_version")) {
                    if (!row.next() || row.getInt(1) < 1 || row.getInt(1) > Schema.CURRENT) {
                        throw new IllegalStateException("Unsupported inbox version");
                    }
                }
            }
            return operation.run(connection);
        });
    }

    /** 比较来源代次后仅重读有变化的来源，避免以采集时间推断增量。 */
    public Map<SourceKey, Long> generations(Set<SourceKey> sources) {
        var selected = checked(sources);
        return read(connection -> versions(connection, selected));
    }

    private static Map<SourceKey, Long> versions(Connection connection, Set<SourceKey> sources) throws SQLException {
        var result = new HashMap<SourceKey, Long>();
        try (var query = connection.prepareStatement("""
                SELECT generation FROM sources WHERE plugin=? AND account=? AND scope=?""")) {
            for (var source : sources) {
                SqliteInboxStore.bindSource(query, source);
                try (var row = query.executeQuery()) {
                    result.put(source, row.next() ? row.getLong(1) : 0L);
                }
            }
        }
        return Map.copyOf(result);
    }

    public Page page(Query query, Optional<Cursor> after, int limit) {
        if (limit < 1 || limit > 200) {
            throw new IllegalArgumentException("Expected a page size between 1 and 200");
        }
        var cursor = after.orElse(null);
        if (cursor != null && !query.equals(cursor.query)) {
            throw new IllegalArgumentException("History cursor belongs to another query");
        }
        return read(connection -> {
            var versions = versions(connection, query.sources());
            if (cursor != null && (!file.equals(cursor.file) || !versions.equals(cursor.versions))) {
                throw new ConcurrentModificationException("History changed; reload first page");
            }
            var selected = positions(connection, query, cursor, limit);
            Optional<Cursor> next = Optional.empty();
            if (selected.size() > limit) {
                selected.removeLast();
                next = Optional.of(new Cursor(file, query, versions, selected.getLast()));
            }
            return new Page(hydrate(connection, selected), next, versions);
        });
    }

    // v1/v2 时间文本的小数位数不固定，文本序可能与时间序相反。按来源索引读取键与时间，
    // 只保留 limit+1 个候选，再用完整主键回查当前页，避免将所有正文读入 JVM。
    private static ArrayList<Position> positions(Connection connection, Query query, Cursor cursor, int limit)
            throws SQLException {
        var best = new PriorityQueue<Position>(limit + 1, ORDER.reversed());
        String filter = query.search().isEmpty() ? "" :
                " AND (instr(lower(title),lower(?))>0 OR instr(lower(body),lower(?))>0)";
        try (var select = connection.prepareStatement(CANDIDATES + filter)) {
            if (!query.search().isEmpty()) {
                select.setString(4, query.search());
                select.setString(5, query.search());
            }
            for (var source : query.sources()) {
                SqliteInboxStore.bindSource(select, source);
                try (var rows = select.executeQuery()) {
                    while (rows.next()) {
                        if (Thread.currentThread().isInterrupted()) {
                            throw new CancellationException("History interrupted");
                        }
                        var time = Instant.parse(rows.getString(2));
                        if (time.isBefore(query.fromInclusive().orElse(Instant.MIN))
                                || (query.untilExclusive().isPresent() && !time.isBefore(query.untilExclusive().get()))) {
                            continue;
                        }
                        var position = new Position(time, new ItemKey(source, rows.getString(1)));
                        if (cursor != null && ORDER.compare(position, cursor.last) <= 0) {
                            continue;
                        }
                        if (best.size() == limit + 1) {
                            if (ORDER.compare(position, best.element()) >= 0) {
                                continue;
                            }
                            best.remove();
                        }
                        best.add(position);
                    }
                }
            }
        }
        var sorted = new ArrayList<>(best);
        sorted.sort(ORDER);
        return sorted;
    }

    private static List<RawItem> hydrate(Connection connection, List<Position> selected) throws SQLException {
        var result = new ArrayList<RawItem>();
        try (var query = connection.prepareStatement(LOOKUP)) {
            for (var position : selected) {
                var key = position.key();
                SqliteInboxStore.bindSource(query, key.source());
                query.setString(4, key.localId());
                try (var row = query.executeQuery()) {
                    if (!row.next()) {
                        throw new IllegalStateException("Missing history item");
                    }
                    result.add(new RawItem(key, row.getLong("revision"), RawItem.Kind.valueOf(row.getString("kind")),
                            row.getString("title"), row.getString("body"), position.observed(),
                            Optional.ofNullable(row.getString("due_at")).map(Instant::parse),
                            RawItem.Progress.valueOf(row.getString("progress"))));
                }
            }
        }
        return result;
    }
}
