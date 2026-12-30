package org.quietcampus.storage;

import org.quietcampus.core.TaskStore;
import org.quietcampus.domain.Task;

import java.nio.file.Path;
import java.util.ConcurrentModificationException;
import java.util.Optional;
import java.util.UUID;

/** 将现有 SQLite 任务仓储接入 core 契约。构造与读写均应在后台线程进行。 */
public final class SqliteTaskRepository implements TaskStore {
    private final Path file;
    private final SqliteTaskStore store;

    public SqliteTaskRepository(Path file) {
        this.file = file.toAbsolutePath().normalize();
        store = new SqliteTaskStore(this.file);
    }

    SqliteTaskRepository(Path file, SqliteDatabase database) {
        this.file = file;
        store = new SqliteTaskStore(database);
    }

    @Override
    public Optional<Snapshot> find(UUID id) {
        return store.find(id).map(SqliteTaskRepository::snapshot);
    }

    @Override
    public Snapshot save(Task task, long expectedVersion) {
        return snapshot(store.save(task, expectedVersion));
    }

    private static Snapshot snapshot(SqliteTaskStore.Snapshot saved) {
        return new Snapshot(saved.task(), saved.version());
    }

    @Override
    public Page page(Query query, Optional<Cursor> after, int limit) {
        var filter = new TaskQuery(query.status(), query.fromInclusive(), query.untilExclusive());
        var page = store.page(filter, after.map(this::unwrap), limit);
        var entries = page.entries().stream().map(SqliteTaskRepository::snapshot).toList();
        return new Page(entries, page.next().map(cursor -> new Continuation(file, cursor)));
    }

    private TaskPage.Cursor unwrap(Cursor cursor) {
        if (!(cursor instanceof Continuation continuation)) {
            throw new IllegalArgumentException("Unsupported task cursor");
        }
        // 复制库文件也会复制目录标记。先隔离文件，再由原仓储校验查询和目录标记。
        if (!file.equals(continuation.file)) {
            throw new ConcurrentModificationException("Task cursor belongs to another database");
        }
        return continuation.cursor;
    }

    private static final class Continuation implements Cursor {
        private final Path file;
        private final TaskPage.Cursor cursor;

        private Continuation(Path file, TaskPage.Cursor cursor) {
            this.file = file;
            this.cursor = cursor;
        }

        @Override
        public String toString() {
            return "TaskCursor[opaque]";
        }
    }
}
