package org.quietcampus.check;

import org.quietcampus.core.ActionJournal;
import org.quietcampus.core.InboxStore;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.TaskStore;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** 单进程、单线程合成验收替身，无持久化能力。 */
final class MemoryStores {
    private MemoryStores() {}

    static final class Inbox implements InboxStore {
        private final Map<SourceKey, SourceState> progress = new HashMap<>();
        private final Map<ItemKey, RawItem> items = new HashMap<>();

        public SourceState state(SourceKey source) {
            return progress.getOrDefault(source, SourceState.initial());
        }

        public List<RawItem> items(SourceKey source) {
            return items.values().stream().filter(item -> item.key().source().equals(source)).toList();
        }

        public void commit(SourceKey source, SourceState next, List<RawItem> page) {
            if (state(source).generation() + 1 != next.generation()) throw new ConcurrentModificationException();
            for (var item : page) {
                if (!item.key().source().equals(source)) throw new IllegalArgumentException();
                var before = items.get(item.key());
                if (before != null && !before.equals(item)) throw new AssertionError("Unexpected fixture change");
            }
            page.forEach(item -> items.put(item.key(), item));
            progress.put(source, next);
        }
    }

    static final class Tasks implements TaskStore {
        private final Map<UUID, Snapshot> tasks = new HashMap<>();

        public Optional<Snapshot> find(UUID id) {
            return Optional.ofNullable(tasks.get(id));
        }

        public Snapshot save(Task task, long expectedVersion) {
            var current = find(task.id());
            long version = current.map(Snapshot::version).orElse(0L);
            if (current.isPresent() && current.get().task().equals(task)
                    && (expectedVersion == version || expectedVersion == version - 1)) return current.get();
            if (version != expectedVersion) throw new ConcurrentModificationException();
            var saved = new Snapshot(task, version + 1);
            tasks.put(task.id(), saved);
            return saved;
        }

        public Page page(Query query, Optional<Cursor> after, int limit) {
            throw new UnsupportedOperationException("No task paging in this check");
        }
    }

    static final class Journal implements ActionJournal {
        private final Map<UUID, Entry> rows = new HashMap<>();

        public Optional<Entry> find(UUID id) {
            return Optional.ofNullable(rows.get(id));
        }

        public boolean reserve(Entry pending) {
            if (pending.status() != Status.PENDING) throw new IllegalArgumentException();
            if (rows.containsKey(pending.operationId()) || rows.values().stream().anyMatch(
                    row -> row.blocksDispatch() && row.effectKey().equals(pending.effectKey()))) return false;
            rows.put(pending.operationId(), pending);
            return true;
        }

        public Entry transition(Entry expected, Status next) {
            var result = expected.transition(next);
            if (!rows.replace(expected.operationId(), expected, result)) throw new ConcurrentModificationException();
            return result;
        }
    }
}
