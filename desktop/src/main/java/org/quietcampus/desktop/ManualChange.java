package org.quietcampus.desktop;

import org.quietcampus.domain.Task;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/** 每次确认生成不可变请求。失败重试时复用原始参数及新建意图编号。 */
record ManualChange(UUID id, Task expected, String title, Optional<Instant> dueAt, boolean cancel) {
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);

    static boolean editable(Task task) {
        return task.evidence().isEmpty()
                && (task.status() == Task.Status.OPEN || task.status() == Task.Status.COMPLETED);
    }

    static String showDate(Task task, ZoneId zone) {
        return task == null ? "" : task.dueAt().map(date -> FORMAT.format(date.atZone(zone))).orElse("");
    }

    static ManualChange prepare(Task expected, String title, String localDue, ZoneId zone, boolean cancel) {
        if (expected != null && !editable(expected)) {
            throw new IllegalArgumentException("只能编辑待处理或已完成的手工任务。");
        }
        if (cancel) {
            if (expected == null) {
                throw new IllegalArgumentException("没有可取消的任务。");
            }
            return new ManualChange(expected.id(), expected, expected.title(), expected.dueAt(), true);
        }
        return fields(expected, title, localDue, zone, expected == null ? Optional.empty() : expected.dueAt());
    }

    static ManualChange fields(Task expected, String title, String localDue, ZoneId zone, Optional<Instant> original) {
        if (title.isBlank()) {
            throw new IllegalArgumentException("请输入任务标题。");
        }
        var due = Optional.<Instant>empty();
        if (!localDue.isBlank()) {
            if (original.filter(value -> TimeLabels.full(value, zone).equals(localDue.strip())).isPresent()) {
                due = original;
            } else {
                try {
                    var local = LocalDateTime.parse(localDue.strip(), FORMAT);
                    var offsets = zone.getRules().getValidOffsets(local);
                    if (offsets.size() != 1) {
                        throw new IllegalArgumentException("此时刻在本地时区不存在或有歧义，请另选时间。");
                    }
                    due = Optional.of(local.toInstant(offsets.getFirst()));
                } catch (DateTimeParseException invalid) {
                    throw new IllegalArgumentException("请按 年-月-日 时:分 输入有效的本地时间。");
                }
            }
        }
        return new ManualChange(expected == null ? UUID.randomUUID() : expected.id(), expected, title.strip(), due, false);
    }

    CompletionStage<WorkspaceSnapshot> submit(WorkspaceHost host) {
        if (expected == null) {
            return host.createTask(id, title, dueAt);
        }
        return cancel ? host.cancelTask(expected) : host.editTask(expected, title, dueAt);
    }

    boolean confirmed(WorkspaceSnapshot data) {
        var status = cancel ? Task.Status.CANCELLED : expected == null ? Task.Status.OPEN : expected.status();
        return data.tasks().stream().anyMatch(task -> task.id().equals(id) && task.status() == status
                && task.evidence().isEmpty() && task.title().equals(title) && task.dueAt().equals(dueAt));
    }

    @Override
    public String toString() { return "ManualChange[redacted]"; }
}
