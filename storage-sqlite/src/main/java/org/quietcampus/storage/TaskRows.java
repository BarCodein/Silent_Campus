package org.quietcampus.storage;

import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.SqliteTaskStore.Snapshot;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

final class TaskRows {
    private TaskRows() {}

    static Optional<Snapshot> find(Connection connection, UUID id) throws SQLException {
        try (var query = connection.prepareStatement(withEvidence("SELECT * FROM tasks WHERE id=?"))) {
            query.setString(1, id.toString());
            try (var rows = query.executeQuery()) {
                return snapshots(rows).stream().findFirst();
            }
        }
    }

    // 先选择任务，再在同一条语句的快照内展开证据，不让多条证据占用多个任务名额。
    static String withEvidence(String selection) {
        return """
                SELECT t.*, e.position, e.plugin, e.account, e.scope, e.local_id
                FROM (%s) AS t LEFT JOIN task_evidence AS e ON e.task_id=t.id
                ORDER BY t.sort_second, t.due_nano, t.id, e.position
                """.formatted(selection);
    }

    static List<Snapshot> snapshots(ResultSet rows) throws SQLException {
        var snapshots = new ArrayList<Snapshot>();
        boolean available = rows.next();
        while (available) {
            String id = rows.getString("id");
            long version = rows.getLong("version");
            String title = rows.getString("title");
            var status = Task.Status.valueOf(rows.getString("status"));
            var urgency = Task.Urgency.valueOf(rows.getString("urgency"));
            var handler = Task.Handler.valueOf(rows.getString("handler"));
            long seconds = rows.getLong("due_second");
            Optional<Instant> due = rows.wasNull() ? Optional.empty()
                    : Optional.of(Instant.ofEpochSecond(seconds, rows.getInt("due_nano")));

            var evidence = new ArrayList<ItemKey>();
            do {
                int position = rows.getInt("position");
                if (!rows.wasNull()) {
                    if (position != evidence.size()) {
                        throw new IllegalStateException("Non-contiguous evidence positions");
                    }
                    var source = new SourceKey(rows.getString("plugin"), rows.getString("account"),
                            rows.getString("scope"));
                    evidence.add(new ItemKey(source, rows.getString("local_id")));
                }
                available = rows.next();
            } while (available && id.equals(rows.getString("id")));
            var task = new Task(UUID.fromString(id), title, due, status, urgency, handler, evidence);
            snapshots.add(new Snapshot(task, version));
        }
        return List.copyOf(snapshots);
    }
}
