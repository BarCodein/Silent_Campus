package org.quietcampus.core;

import org.quietcampus.domain.Task;

import java.util.ConcurrentModificationException;
import java.util.Objects;

import static org.quietcampus.domain.Task.Status.COMPLETED;
import static org.quietcampus.domain.Task.Status.OPEN;

/** 用户主动切换本地任务状态。同步访问仓储，应由宿主在后台线程调用。 */
public final class LocalTaskActions {
    private final TaskStore store;

    public LocalTaskActions(TaskStore store) {
        this.store = Objects.requireNonNull(store);
    }

    /**
     * 只允许 OPEN 和 COMPLETED 之间切换。重复请求必须与目标任务的所有字段一致。
     * @throws IllegalArgumentException 请求涉及待确认或已取消状态
     * @throws ConcurrentModificationException 任务已不存在或有其他编辑，调用方应刷新
     */
    public Task setStatus(Task expected, Task.Status target) {
        Objects.requireNonNull(expected);
        Objects.requireNonNull(target);
        if (!editable(expected.status()) || !editable(target)) {
            throw new IllegalArgumentException("Unsupported local task status change");
        }

        var desired = new Task(expected.id(), expected.title(), expected.dueAt(), target,
                expected.urgency(), expected.handler(), expected.evidence());
        var current = store.find(expected.id()).orElseThrow(ConcurrentModificationException::new);
        if (desired.equals(current.task())) {
            return current.task();
        }
        if (!expected.equals(current.task())) {
            throw new ConcurrentModificationException("Task changed since display");
        }

        TaskStore.Snapshot saved;
        try {
            saved = store.save(desired, current.version());
        } catch (ConcurrentModificationException conflict) {
            // 另一窗口可能先完成了同一操作。只核对一次，不拿新版本覆盖其他编辑。
            return store.find(expected.id()).map(TaskStore.Snapshot::task)
                    .filter(desired::equals).orElseThrow(() -> conflict);
        }
        if (!desired.equals(saved.task())) {
            throw new ConcurrentModificationException("Saved task differs from requested task");
        }
        return saved.task();
    }

    private static boolean editable(Task.Status status) {
        return status == OPEN || status == COMPLETED;
    }
}
