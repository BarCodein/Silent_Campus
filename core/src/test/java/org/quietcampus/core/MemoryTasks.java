package org.quietcampus.core;

import org.quietcampus.domain.Task;

import java.time.Instant;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

class MemoryTasks implements TaskStore {
    private record Position(int offset, int generation, Query query) implements Cursor {}

    final Map<UUID, Snapshot> tasks = new LinkedHashMap<>();
    int saves;
    int pages;
    Runnable beforeSave = () -> {};
    Runnable afterSave = () -> {};
    Runnable afterPage = () -> {};

    @Override
    public synchronized Optional<Snapshot> find(UUID id) {
        return Optional.ofNullable(tasks.get(id));
    }

    @Override
    public synchronized Snapshot save(Task task, long expectedVersion) {
        beforeSave.run();
        var old = find(task.id());
        long version = old.map(Snapshot::version).orElse(0L);
        if (old.isPresent() && old.get().task().equals(task)
                && (expectedVersion == version || expectedVersion == version - 1)) {
            return old.get();
        }
        if (version != expectedVersion) throw new ConcurrentModificationException();
        var snapshot = new Snapshot(task, version + 1);
        tasks.put(task.id(), snapshot);
        saves++;
        afterSave.run();
        return snapshot;
    }

    @Override
    public synchronized Page page(Query query, Optional<Cursor> after, int limit) {
        if (limit < 1 || limit > 200) throw new IllegalArgumentException();
        var cursor = (Position) after.orElse(new Position(0, saves, query));
        if (!query.equals(cursor.query())) throw new IllegalArgumentException();
        if (cursor.generation() != saves) throw new ConcurrentModificationException();
        var rows = tasks.values().stream()
                .filter(s -> query.status().isEmpty() || query.status().get() == s.task().status())
                .filter(s -> query.fromInclusive().isEmpty()
                        || s.task().dueAt().filter(d -> !d.isBefore(query.fromInclusive().get())).isPresent())
                .filter(s -> query.untilExclusive().isEmpty()
                        || s.task().dueAt().filter(d -> d.isBefore(query.untilExclusive().get())).isPresent())
                .sorted(Comparator.comparing((Snapshot s) -> s.task().dueAt().orElse(Instant.MAX))
                        .thenComparing(s -> s.task().id().toString()))
                .toList();
        int end = Math.min(rows.size(), cursor.offset() + limit);
        pages++;
        var page = new Page(rows.subList(cursor.offset(), end),
                end == rows.size() ? Optional.empty() : Optional.of(new Position(end, saves, query)));
        afterPage.run();
        return page;
    }
}
