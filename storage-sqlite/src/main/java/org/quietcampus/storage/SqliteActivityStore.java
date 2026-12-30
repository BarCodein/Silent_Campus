package org.quietcampus.storage;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static org.quietcampus.storage.StoredTime.decode;
import static org.quietcampus.storage.StoredTime.encode;

/** 只保存已结束的半开时间段，空别名保留给专注。应用由调用方映射为匿名稳定别名。 */
public final class SqliteActivityStore {
    private static final String FOCUS = "";
    private final LocalStateDatabase database;

    public SqliteActivityStore(Path file) {
        database = new LocalStateDatabase(file, """
                CREATE TABLE IF NOT EXISTS activity (
                    id TEXT PRIMARY KEY, alias TEXT NOT NULL, started TEXT NOT NULL, ended TEXT NOT NULL,
                    CHECK(started < ended)
                ) STRICT""",
                "CREATE INDEX IF NOT EXISTS activity_end ON activity(ended,started)",
                "CREATE INDEX IF NOT EXISTS activity_start ON activity(started)",
                """
                CREATE TABLE IF NOT EXISTS activity_retention (
                    singleton INTEGER PRIMARY KEY CHECK(singleton=1), cutoff TEXT NOT NULL
                ) STRICT""");
    }

    public record Day(LocalDate date, Duration focus, Map<String, Duration> usage) {
        public Day {
            usage = Map.copyOf(usage);
        }

        @Override public String toString() {
            return "Day[applications=" + usage.size() + "]";
        }
    }

    public record Session(UUID id, Instant start, Instant end) {
        @Override public String toString() {
            return "Session[duration=" + Duration.between(start, end) + "]";
        }
    }

    public boolean recordSession(UUID id, Instant start, Instant end) {
        return record(id, FOCUS, start, end);
    }

    public boolean recordUsage(UUID id, String appAlias, Instant start, Instant end) {
        return record(id, LocalStateDatabase.alias(appAlias), start, end);
    }

    private boolean record(UUID id, String alias, Instant start, Instant end) {
        Objects.requireNonNull(id);
        checkInterval(start, end);
        return database.write(connection -> {
            var floor = cutoff(connection);
            if (!end.isAfter(floor)) {
                return false;
            }
            String from = encode(start.isBefore(floor) ? floor : start);
            String until = encode(end);
            try (var write = connection.prepareStatement("""
                    INSERT INTO activity(id,alias,started,ended) VALUES(?,?,?,?)
                    ON CONFLICT(id) DO NOTHING""")) {
                write.setString(1, id.toString());
                write.setString(2, alias);
                write.setString(3, from);
                write.setString(4, until);
                if (write.executeUpdate() == 1) {
                    return true;
                }
            }
            try (var existing = connection.prepareStatement("SELECT alias,started,ended FROM activity WHERE id=?")) {
                existing.setString(1, id.toString());
                try (var row = existing.executeQuery()) {
                    if (!row.next() || !alias.equals(row.getString(1)) || !from.equals(row.getString(2))
                            || !until.equals(row.getString(3))) {
                        throw new ConcurrentModificationException("Activity identity already used");
                    }
                    return false;
                }
            }
        });
    }

    private static void checkInterval(Instant start, Instant end) {
        if (!start.isBefore(end)) {
            throw new IllegalArgumentException("Expected a positive interval");
        }
    }

    /** 返回与查询区间相交的完整保留会话，按开始时刻和 UUID 排序。 */
    public List<Session> sessions(Instant fromInclusive, Instant untilExclusive) {
        checkInterval(fromInclusive, untilExclusive);
        return database.read(connection -> {
            try (var query = connection.prepareStatement("""
                    SELECT id,started,ended FROM activity WHERE alias='' AND ended>? AND started<?
                    ORDER BY started,id""")) {
                query.setString(1, encode(fromInclusive));
                query.setString(2, encode(untilExclusive));
                var result = new ArrayList<Session>();
                try (var rows = query.executeQuery()) {
                    while (rows.next()) {
                        result.add(new Session(UUID.fromString(rows.getString(1)), decode(rows.getString(2)),
                                decode(rows.getString(3))));
                    }
                }
                return List.copyOf(result);
            }
        });
    }

    /** 以实际经过时间统计。每个应用与专注各自合并重叠区间，跨应用不互相抵扣。 */
    public List<Day> daily(LocalDate fromInclusive, LocalDate untilExclusive, ZoneId zone) {
        long days = ChronoUnit.DAYS.between(fromInclusive, untilExclusive);
        if (days <= 0 || days > 366) {
            throw new IllegalArgumentException("Expected 1 to 366 days");
        }
        var from = fromInclusive.atStartOfDay(zone).toInstant();
        var until = untilExclusive.atStartOfDay(zone).toInstant();
        return database.read(connection -> {
            var totals = new HashMap<LocalDate, Map<String, Duration>>();
            var previousEnd = new HashMap<String, Instant>();
            try (var query = connection.prepareStatement("""
                    SELECT alias,started,ended FROM activity
                    WHERE ended>? AND started<? ORDER BY started""")) {
                query.setString(1, encode(from));
                query.setString(2, encode(until));
                try (var rows = query.executeQuery()) {
                    while (rows.next()) {
                        String alias = rows.getString(1);
                        Instant start = decode(rows.getString(2));
                        Instant end = decode(rows.getString(3));
                        Instant last = previousEnd.getOrDefault(alias, from);
                        if (start.isBefore(last)) {
                            start = last;
                        }
                        if (end.isAfter(until)) {
                            end = until;
                        }
                        if (!start.isBefore(end)) {
                            continue;
                        }
                        previousEnd.put(alias, end);
                        while (start.isBefore(end)) {
                            LocalDate day = start.atZone(zone).toLocalDate();
                            Instant midnight = day.plusDays(1).atStartOfDay(zone).toInstant();
                            Instant stop = end.isBefore(midnight) ? end : midnight;
                            totals.computeIfAbsent(day, ignored -> new HashMap<>())
                                    .merge(alias, Duration.between(start, stop), Duration::plus);
                            start = stop;
                        }
                    }
                }
            }
            var result = new ArrayList<Day>();
            for (var day = fromInclusive; day.isBefore(untilExclusive); day = day.plusDays(1)) {
                var usage = totals.getOrDefault(day, new HashMap<>());
                var focus = usage.remove(FOCUS);
                result.add(new Day(day, focus == null ? Duration.ZERO : focus, usage));
            }
            return List.copyOf(result);
        });
    }

    /** 只推进保留边界，截断相交区间。返回删除或截短的条数。旧记录重放不能恢复清理掉的时长。 */
    public int purgeBefore(Instant cutoff) {
        return database.write(connection -> {
            if (!cutoff.isAfter(cutoff(connection))) {
                return 0;
            }
            String value = encode(cutoff);
            try (var delete = connection.prepareStatement("DELETE FROM activity WHERE ended<=?");
                 var trim = connection.prepareStatement("UPDATE activity SET started=? WHERE started<?");
                 var mark = connection.prepareStatement("""
                        INSERT INTO activity_retention VALUES(1,?)
                        ON CONFLICT(singleton) DO UPDATE SET cutoff=excluded.cutoff""")) {
                delete.setString(1, value);
                trim.setString(1, value);
                trim.setString(2, value);
                mark.setString(1, value);
                int changed = delete.executeUpdate() + trim.executeUpdate();
                if (mark.executeUpdate() != 1) {
                    throw new IllegalStateException("Retention checkpoint failed");
                }
                return changed;
            }
        });
    }

    private static Instant cutoff(Connection connection) throws SQLException {
        try (var sql = connection.createStatement();
             var row = sql.executeQuery("SELECT cutoff FROM activity_retention WHERE singleton=1")) {
            return row.next() ? decode(row.getString(1)) : Instant.MIN;
        }
    }
}
