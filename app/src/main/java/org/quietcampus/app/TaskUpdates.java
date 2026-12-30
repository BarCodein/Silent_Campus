package org.quietcampus.app;

import org.quietcampus.core.LocalTaskActions;
import org.quietcampus.core.TaskStore;
import org.quietcampus.desktop.TaskCommands;
import org.quietcampus.domain.Task;

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Serial local reads and writes. An idle worker exits, accepted writes drain on window close. */
final class TaskUpdates implements TaskCommands {
    private final TaskStore store;
    private final LocalTaskActions actions;
    private final ThreadPoolExecutor operations = new ThreadPoolExecutor(0, 1, 1, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(16),
            Thread.ofPlatform().daemon(false).name("quietcampus-local-task-", 1).factory());

    TaskUpdates(TaskStore store) {
        this.store = store;
        actions = new LocalTaskActions(store);
    }

    @Override
    public CompletionStage<Task> apply(Task expected, Task.Status target) {
        return enqueue(() -> actions.setStatus(expected, target));
    }

    @Override
    public CompletionStage<List<Task>> reload() {
        return enqueue(this::snapshot);
    }

    /** Also used for initial assembly before JavaFX starts. Never return a mixed snapshot. */
    List<Task> snapshot() {
        for (int attempt = 0; ; attempt++) {
            var loaded = new ArrayList<Task>();
            Optional<TaskStore.Cursor> after = Optional.empty();
            try {
                do {
                    var page = store.page(TaskStore.Query.all(), after, 100);
                    page.entries().forEach(entry -> loaded.add(entry.task()));
                    after = page.next();
                } while (after.isPresent());
                return List.copyOf(loaded);
            } catch (ConcurrentModificationException changed) {
                if (attempt >= 1) throw changed;
            }
        }
    }

    private <T> CompletionStage<T> enqueue(Supplier<T> operation) {
        try {
            return CompletableFuture.supplyAsync(operation, operations).minimalCompletionStage();
        } catch (RejectedExecutionException busy) {
            // Never fall back to executing a database operation on the JavaFX thread.
            return CompletableFuture.failedStage(busy);
        }
    }
}
