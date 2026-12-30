package org.quietcampus.desktop;

import org.quietcampus.domain.Task;

import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/** 在界面线程管理请求，在工作线程向宿主递交。关闭时不取消已经递交的本地写入。 */
final class TaskActions implements AutoCloseable {
    private final BiFunction<Task, Task.Status, CompletionStage<Task>> save;
    private final Executor ui;
    private final Set<UUID> pending = new HashSet<>();
    private final Map<UUID, String> errors = new HashMap<>();
    private final ExecutorService submissions = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("quietcampus-task-submission").daemon(false).factory());
    private BiConsumer<Task, Optional<Task>> finished;
    private Consumer<Optional<Agenda>> reloadFinished;

    TaskActions(BiFunction<Task, Task.Status, CompletionStage<Task>> save, Executor ui,
                BiConsumer<Task, Optional<Task>> finished) {
        this.save = save;
        this.ui = ui;
        this.finished = finished;
    }

    boolean editable(Task task) {
        return save != null && finished != null
                && (task.status() == Task.Status.OPEN || task.status() == Task.Status.COMPLETED);
    }

    boolean pending(Task task) {
        return pending.contains(task.id());
    }

    boolean supportsReload() {
        return save instanceof TaskCommands;
    }

    boolean reloading() {
        return reloadFinished != null;
    }

    boolean canReload() {
        return supportsReload() && finished != null && !reloading() && pending.isEmpty();
    }

    boolean reload(Agenda original, Consumer<Optional<Agenda>> onResult) {
        if (!canReload()) {
            return false;
        }
        reloadFinished = onResult;
        var commands = (TaskCommands) save;
        CompletableFuture.supplyAsync(commands::reload, submissions)
                .thenCompose(stage -> stage)
                .thenApply(List::copyOf)
                .thenApplyAsync(original::withTasks, submissions)
                .whenCompleteAsync((updated, failure) -> {
                    // 读取期间不接受第二次读取或保存，直到界面线程消费结果。
                    var delivery = reloadFinished;
                    if (delivery == null) {
                        return;
                    }
                    reloadFinished = null;
                    if (failure == null) {
                        errors.clear();
                    }
                    delivery.accept(failure == null ? Optional.of(updated) : Optional.empty());
                }, ui);
        return true;
    }

    Optional<String> error(Task task) {
        return Optional.ofNullable(errors.get(task.id()));
    }

    boolean submit(Task task) {
        if (reloading() || !editable(task) || !pending.add(task.id())) {
            return false;
        }
        errors.remove(task.id());
        var target = task.status() == Task.Status.OPEN ? Task.Status.COMPLETED : Task.Status.OPEN;
        var expected = new Task(task.id(), task.title(), task.dueAt(), target,
                task.urgency(), task.handler(), task.evidence());
        CompletableFuture.supplyAsync(() -> save.apply(task, target), submissions)
                .thenCompose(stage -> stage)
                .whenCompleteAsync((result, failure) -> {
                    if (finished == null || !pending.remove(task.id())) {
                        return;
                    }
                    boolean valid = failure == null && expected.equals(result);
                    if (!valid) {
                        errors.put(task.id(), guidance(failure));
                    }
                    finished.accept(task, valid ? Optional.of(result) : Optional.empty());
                }, ui);
        return true;
    }

    private String guidance(Throwable failure) {
        Throwable cause = failure instanceof CompletionException ? failure.getCause() : failure;
        if (cause instanceof ConcurrentModificationException) {
            return supportsReload() ? "任务已在别处变动。按 F5 或在收件箱的本地任务页选择“刷新本地任务”。"
                    : "任务已在别处变动，请重新启动演示，核对最新状态。";
        }
        if (cause instanceof RejectedExecutionException) {
            return "本地保存队列繁忙，请稍后重试。";
        }
        return "未能确认保存结果，请核对本地任务后重试。";
    }

    @Override
    public void close() {
        finished = null;
        reloadFinished = null;
        pending.clear();
        errors.clear();
        submissions.shutdown();
    }
}
