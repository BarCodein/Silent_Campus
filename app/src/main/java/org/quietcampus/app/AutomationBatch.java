package org.quietcampus.app;

import org.quietcampus.core.TaskStore;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A finite, immutable batch of existing background work. This class owns no
 * storage, credentials, tasks or receipts; {@link BackgroundTasks} keeps all
 * dispatch, reconciliation and reporting state.
 *
 * <p>A run snapshots the input list and rejects null entries or two unequal
 * work items for the same complete {@link ItemKey} before calling the queue.
 * Exact duplicates collapse to their first occurrence. Results keep the first
 * occurrence order, while a bounded pool calls the existing
 * {@link BackgroundTasks#submit} once per remaining item. Work is offered in
 * rounds across source keys so one slow source cannot occupy every worker.
 * The returned stage carries the queue's original decision and report flag;
 * an execution error completes the stage exceptionally and is never turned
 * into a decision or retried. Invalid input throws before any dispatch.
 *
 * <p>Example:
 * <pre>{@code
 * var batch = new AutomationBatch(queue);
 * CompletionStage<List<AutomationBatch.Outcome>> pending = batch.run(List.of(
 *     new AutomationBatch.Work(openQuiz, quiz),
 *     new AutomationBatch.Work(openAssignment, assignment)));
 * }</pre>
 */
final class AutomationBatch {
    /** Maximum queue submissions in flight for one run. */
    static final int MAX_IN_FLIGHT = 4;

    record Work(TaskStore.Snapshot expected, RawItem item) {
        Work {
            Objects.requireNonNull(expected, "expected");
            Objects.requireNonNull(item, "item");
        }
    }

    record Outcome(ItemKey key, BackgroundTasks.Decision decision) {
        Outcome {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(decision, "decision");
        }
    }

    private final BackgroundTasks queue;

    AutomationBatch(BackgroundTasks queue) {
        this.queue = Objects.requireNonNull(queue, "queue");
    }

    /**
     * Starts a bounded run and returns without waiting for any queue work.
     *
     * @throws NullPointerException if the list or an entry is null
     * @throws IllegalArgumentException if one complete item key has unequal work
     */
    CompletionStage<List<Outcome>> run(List<Work> work) {
        var snapshot = snapshot(work);
        if (snapshot.isEmpty()) return CompletableFuture.completedFuture(List.of());

        var dispatch = dispatchOrder(snapshot);
        var futures = new ArrayList<CompletableFuture<Outcome>>();
        for (int i = 0; i < snapshot.size(); i++) futures.add(null);
        var workers = Executors.newFixedThreadPool(MAX_IN_FLIGHT,
                Thread.ofPlatform().daemon(true).name("automation-batch-", 0).factory());
        try {
            for (int index : dispatch) {
                var next = snapshot.get(index);
                futures.set(index, CompletableFuture.supplyAsync(() -> {
                    var decision = queue.submit(next.expected(), next.item()).toCompletableFuture().join();
                    return new Outcome(next.item().key(), decision);
                }, workers));
            }
        } catch (RuntimeException | Error failure) {
            workers.shutdownNow();
            throw failure;
        }
        workers.shutdown();

        var all = CompletableFuture.allOf(futures.toArray(new CompletableFuture<?>[0]));
        return all.thenApply(ignored -> {
            var outcomes = new ArrayList<Outcome>(snapshot.size());
            for (var future : futures) outcomes.add(future.join());
            return List.copyOf(outcomes);
        });
    }

    private static List<Work> snapshot(List<Work> work) {
        var copy = List.copyOf(Objects.requireNonNull(work, "work"));
        var unique = new LinkedHashMap<ItemKey, Work>();
        for (var entry : copy) {
            var prior = unique.putIfAbsent(entry.item().key(), entry);
            if (prior != null && !prior.equals(entry)) {
                throw new IllegalArgumentException("Conflicting work for the same item key");
            }
        }
        return List.copyOf(unique.values());
    }

    /** Preserve each source's input order, but give every source one turn per round. */
    private static List<Integer> dispatchOrder(List<Work> work) {
        var sources = new LinkedHashMap<SourceKey, ArrayDeque<Integer>>();
        for (int i = 0; i < work.size(); i++) {
            sources.computeIfAbsent(work.get(i).item().key().source(), ignored -> new ArrayDeque<>())
                    .addLast(i);
        }
        var order = new ArrayList<Integer>(work.size());
        while (!sources.isEmpty()) {
            var iterator = sources.values().iterator();
            while (iterator.hasNext()) {
                var lane = iterator.next();
                order.add(lane.removeFirst());
                if (lane.isEmpty()) iterator.remove();
            }
        }
        return List.copyOf(order);
    }
}
