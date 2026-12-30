package org.quietcampus.core;

import org.quietcampus.domain.Task;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** 本地判断，无执行权限。理由只使用固定文案，不复制消息、联系人和凭据。 */
public record MessageDecision(Category category, Delivery delivery, Task.Handler handler,
                              boolean createTask, Deadline deadline, List<String> reasons) {
    public enum Category { FILTERED, MESSAGE, NOTICE, ASSIGNMENT, QUIZ, CHECK_IN, ACTION, CANCELLED, EXPIRED, FINISHED }
    public enum Delivery { SILENT, BRIEFING, URGENT }

    public MessageDecision {
        Objects.requireNonNull(category);
        Objects.requireNonNull(delivery);
        Objects.requireNonNull(handler);
        Objects.requireNonNull(deadline);
        reasons = List.copyOf(reasons);
    }

    public Optional<Instant> dueAt() {
        return deadline.dueAt();
    }
}
