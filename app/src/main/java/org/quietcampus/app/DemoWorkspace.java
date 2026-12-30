package org.quietcampus.app;

import org.quietcampus.core.SourceState;
import org.quietcampus.core.TaskStore;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.SqliteInboxStore;
import org.quietcampus.storage.SqliteTaskRepository;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Composition for the isolated sample database. No general inference from arbitrary messages. */
record DemoWorkspace(List<RawItem> items, List<Task> tasks, SourceState state, TaskUpdates changes) {
    DemoWorkspace {
        items = List.copyOf(items);
        tasks = List.copyOf(tasks);
    }

    static DemoWorkspace load(Path file) throws InterruptedException {
        var inbox = new SqliteInboxStore(file);
        Map<ItemKey, RawItem> before = inbox.items(Main.DEMO).stream()
                .collect(Collectors.toMap(RawItem::key, item -> item));
        var state = Main.syncDemo(inbox);
        var items = inbox.items(Main.DEMO);
        TaskStore tasks = new SqliteTaskRepository(file);
        if (state.status() == SourceState.Status.CURRENT) {
            for (var item : items) {
                if (item.kind() == RawItem.Kind.ASSIGNMENT || item.kind() == RawItem.Kind.QUIZ) {
                    materialize(tasks, item, before.get(item.key()));
                }
            }
        }
        var changes = new TaskUpdates(tasks);
        return new DemoWorkspace(items, changes.snapshot(), state, changes);
    }

    private static void materialize(TaskStore store, RawItem item, RawItem earlier) {
        UUID id = UUID.nameUUIDFromBytes(("demo/class/" + item.key().localId()).getBytes(StandardCharsets.UTF_8));
        for (int attempt = 0; attempt < 2; attempt++) {
            var previous = store.find(id);
            var previousTask = previous.map(TaskStore.Snapshot::task);
            if (previousTask.isPresent()) {
                var saved = previousTask.get();
                // A replay must not reopen completed work or overwrite a manually changed task.
                if (earlier == null || earlier.revision() >= item.revision()
                        || !saved.dueAt().equals(earlier.dueAt())
                        || saved.status() != Task.Status.OPEN || !saved.evidence().equals(List.of(item.key()))
                        || !saved.title().equals(item.title()) || saved.dueAt().equals(item.dueAt())) return;
            }
            var sample = new Task(id, item.title(), item.dueAt(), Task.Status.OPEN,
                    previousTask.map(Task::urgency).orElse(Task.Urgency.BRIEFING),
                    previousTask.map(Task::handler).orElse(Task.Handler.HUMAN), List.of(item.key()));
            try {
                store.save(sample, previous.map(TaskStore.Snapshot::version).orElse(0L));
                return;
            } catch (ConcurrentModificationException changed) {
                if (attempt == 1) throw changed;
            }
        }
    }
}
