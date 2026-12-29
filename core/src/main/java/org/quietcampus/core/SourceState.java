package org.quietcampus.core;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** generation 是存储端乐观锁，与来源游标和内容修订号相互独立。 */
public record SourceState(long generation, Optional<String> cursor, Status status,
                          Optional<Instant> lastSuccess) {
    public enum Status { NEVER, MORE, CURRENT, LOGIN_REQUIRED, UNAVAILABLE, INVALID_DATA }

    public SourceState {
        Objects.requireNonNull(cursor);
        Objects.requireNonNull(status);
        Objects.requireNonNull(lastSuccess);
    }

    public static SourceState initial() {
        return new SourceState(0, Optional.empty(), Status.NEVER, Optional.empty());
    }

    @Override
    public String toString() {
        return "SourceState[generation=" + generation + ", status=" + status + "]";
    }
}
