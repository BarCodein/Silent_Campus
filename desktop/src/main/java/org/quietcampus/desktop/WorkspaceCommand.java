package org.quietcampus.desktop;

import org.quietcampus.domain.Task;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** 仅表达用户意图。宿主核对记录版本、权限及业务条件后再提交。 */
public sealed interface WorkspaceCommand {
    enum Kind { REFRESH, STATUS, DEADLINE, REMINDER, FOCUS, SETTINGS }

    Kind kind();

    record Refresh() implements WorkspaceCommand {
        public Kind kind() { return Kind.REFRESH; }
    }

    record Status(Task task, Task.Status target) implements WorkspaceCommand {
        public Status {
            if (!(task.status() == Task.Status.OPEN && target == Task.Status.COMPLETED
                    || task.status() == Task.Status.COMPLETED && target == Task.Status.OPEN)) {
                throw new IllegalArgumentException("Invalid transition");
            }
        }

        public Kind kind() { return Kind.STATUS; }
    }

    record Deadline(Task task, Instant dueAt) implements WorkspaceCommand {
        public Deadline {
            Objects.requireNonNull(dueAt);
            if (task.status() != Task.Status.NEEDS_CONFIRMATION) {
                throw new IllegalArgumentException("No pending confirmation");
            }
        }

        public Kind kind() { return Kind.DEADLINE; }
    }

    /** 空时间表示已读。延期后由宿主在到期时重新投递。 */
    record Reminder(String eventId, Optional<Instant> snoozeUntil) implements WorkspaceCommand {
        public Reminder {
            if (eventId.isBlank()) {
                throw new IllegalArgumentException("Missing event id");
            }
            Objects.requireNonNull(snoozeUntil);
        }

        public Kind kind() { return Kind.REMINDER; }

        @Override
        public String toString() { return "Reminder[snoozed=" + snoozeUntil.isPresent() + "]"; }
    }

    /** 0 表示提前结束。 */
    record Focus(int minutes) implements WorkspaceCommand {
        public Focus {
            if (minutes < 0 || minutes > 1440) {
                throw new IllegalArgumentException("Invalid duration");
            }
        }

        public Kind kind() { return Kind.FOCUS; }
    }

    record Settings(WorkspaceSettings settings) implements WorkspaceCommand {
        public Settings {
            Objects.requireNonNull(settings);
        }

        public Kind kind() { return Kind.SETTINGS; }
    }
}
