package org.quietcampus.storage;

import org.quietcampus.domain.Task;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** 截止时间采用左闭右开区间。任一边界存在时排除无截止任务。 */
public record TaskQuery(Optional<Task.Status> status, Optional<Instant> fromInclusive,
                        Optional<Instant> untilExclusive) {
    public TaskQuery {
        Objects.requireNonNull(status);
        Objects.requireNonNull(fromInclusive);
        Objects.requireNonNull(untilExclusive);
        if (fromInclusive.isPresent() && untilExclusive.isPresent()
                && !fromInclusive.get().isBefore(untilExclusive.get())) {
            throw new IllegalArgumentException("Expected a non-empty deadline range");
        }
    }

    public static TaskQuery all() {
        return new TaskQuery(Optional.empty(), Optional.empty(), Optional.empty());
    }
}
