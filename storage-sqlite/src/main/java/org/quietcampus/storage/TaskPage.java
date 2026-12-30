package org.quietcampus.storage;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public record TaskPage(List<SqliteTaskStore.Snapshot> entries, Optional<Cursor> next) {
    public TaskPage {
        entries = List.copyOf(entries);
        Objects.requireNonNull(next);
    }

    /** 只供同一数据库、同一查询续页使用。任务集合已变时应重新加载首页。 */
    public record Cursor(TaskQuery query, Optional<Instant> dueAt, UUID id, String token) {
        public Cursor {
            Objects.requireNonNull(query);
            Objects.requireNonNull(dueAt);
            Objects.requireNonNull(id);
            Objects.requireNonNull(token);
        }

        @Override
        public String toString() {
            return "Cursor[hasDeadline=" + dueAt.isPresent() + "]";
        }
    }
}
