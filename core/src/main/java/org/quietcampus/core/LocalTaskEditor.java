package org.quietcampus.core;

import org.quietcampus.domain.Task;

import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static org.quietcampus.core.TaskStore.Snapshot;
import static org.quietcampus.domain.Task.Status.*;

/** 只管理没有平台证据的手工任务。同步调用，宿主在后台串行处理用户确认。 */
public final class LocalTaskEditor {
    private final TaskStore store;

    public LocalTaskEditor(TaskStore store) {
        this.store = Objects.requireNonNull(store);
    }

    /** 每次新建意图生成一个新 UUID。同一次确认丢失回执后必须带原 ID 和原内容重试。 */
    public Snapshot create(UUID id, String title, Optional<Instant> dueAt) {
        var task = new Task(id, title.strip(), dueAt, OPEN, Task.Urgency.BRIEFING, Task.Handler.HUMAN, List.of());
        return save(task, 0);
    }

    /** 只改标题和截止时间。选择空值时清除截止，保留已完成状态。 */
    public Snapshot edit(Snapshot expected, String title, Optional<Instant> dueAt) {
        var task = manual(expected);
        return change(expected, new Task(task.id(), title.strip(), dueAt, task.status(),
                task.urgency(), task.handler(), List.of()));
    }

    /** 保留任务与原有字段，不删除任务或改动平台记录。 */
    public Snapshot cancel(Snapshot expected) {
        var task = manual(expected);
        return change(expected, new Task(task.id(), task.title(), task.dueAt(), CANCELLED,
                task.urgency(), task.handler(), List.of()));
    }

    private static Task manual(Snapshot expected) {
        var task = Objects.requireNonNull(expected).task();
        if (!task.evidence().isEmpty() || task.status() != OPEN && task.status() != COMPLETED) {
            throw new IllegalArgumentException("Expected an editable manual task");
        }
        return task;
    }

    private Snapshot change(Snapshot expected, Task desired) {
        var current = store.find(desired.id()).orElseThrow(LocalTaskEditor::conflict);
        if (!current.task().evidence().isEmpty()) throw conflict();
        if (current.equals(expected)) {
            return current.task().equals(desired) ? current : save(desired, expected.version());
        }
        // 仅承认紧邻显示版本且完整结果相同的重复确认，避免多次编辑后碰巧回到相同内容。
        if (current.version() == expected.version() + 1 && current.task().equals(desired)) return current;
        throw conflict();
    }

    private Snapshot save(Task desired, long version) {
        var saved = store.save(desired, version);
        if (!desired.equals(saved.task()) || saved.version() != version + 1) throw conflict();
        return saved;
    }

    private static ConcurrentModificationException conflict() {
        return new ConcurrentModificationException("Manual task changed since display");
    }
}
