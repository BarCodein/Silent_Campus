package org.quietcampus.storage;

import org.quietcampus.storage.TaskPage.Cursor;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;

final class TaskPagination {
    private TaskPagination() {}

    static TaskPage load(Connection connection, TaskQuery query, Optional<Cursor> after, int limit)
            throws SQLException {
        String token = token(connection);
        if (after.isPresent() && !token.equals(after.get().token())) {
            throw new ConcurrentModificationException("Task list changed; reload from the first page");
        }
        var selection = select(query, after, limit);
        try (var statement = connection.prepareStatement(TaskRows.withEvidence(selection.sql()))) {
            selection.bind(statement);
            try (var rows = statement.executeQuery()) {
                var entries = TaskRows.snapshots(rows);
                if (entries.size() <= limit) {
                    return new TaskPage(entries, Optional.empty());
                }
                var last = entries.get(limit - 1).task();
                var cursor = new Cursor(query, last.dueAt(), last.id(), token);
                return new TaskPage(entries.subList(0, limit), Optional.of(cursor));
            }
        }
    }

    private static String token(Connection connection) throws SQLException {
        try (var sql = connection.createStatement();
             var row = sql.executeQuery("SELECT token FROM task_catalog WHERE singleton=1")) {
            if (!row.next()) {
                throw new IllegalStateException("Missing task catalog");
            }
            return row.getString(1);
        }
    }

    record Selection(String sql, List<Object> parameters) {
        Selection {
            parameters = List.copyOf(parameters);
        }

        void bind(PreparedStatement statement) throws SQLException {
            for (int index = 0; index < parameters.size(); index++) {
                statement.setObject(index + 1, parameters.get(index));
            }
        }
    }

    // 只拼接固定谓词，使状态索引和全局时间索引都能按需使用。参数包含所有可变值。
    static Selection select(TaskQuery query, Optional<Cursor> after, int limit) {
        var sql = new StringBuilder("SELECT * FROM tasks WHERE 1=1");
        var parameters = new ArrayList<>();
        query.status().ifPresent(status -> {
            sql.append(" AND status=?");
            parameters.add(status.name());
        });
        query.fromInclusive().ifPresent(from -> {
            sql.append(" AND (sort_second, due_nano) >= (?, ?)");
            parameters.add(from.getEpochSecond());
            parameters.add(from.getNano());
            if (query.untilExclusive().isEmpty()) {
                sql.append(" AND due_second IS NOT NULL");
            }
        });
        query.untilExclusive().ifPresent(until -> {
            sql.append(" AND (sort_second, due_nano) < (?, ?)");
            parameters.add(until.getEpochSecond());
            parameters.add(until.getNano());
        });
        after.ifPresent(cursor -> {
            sql.append(" AND (sort_second, due_nano, id) > (?, ?, ?)");
            // 空截止列排序在 Instant.MAX 之后，与 schema 的生成列保持一致。
            parameters.add(cursor.dueAt().map(Instant::getEpochSecond).orElse(Long.MAX_VALUE));
            parameters.add(cursor.dueAt().map(Instant::getNano).orElse(0));
            parameters.add(cursor.id().toString());
        });
        sql.append(" ORDER BY sort_second, due_nano, id LIMIT ?");
        parameters.add(limit + 1);
        return new Selection(sql.toString(), parameters);
    }
}
