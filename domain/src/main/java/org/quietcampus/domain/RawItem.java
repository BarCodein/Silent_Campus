package org.quietcampus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** 同一条记录只接受更高的修订号。observedAt 是采集时刻，不能当作截止时间。 */
public record RawItem(ItemKey key, long revision, Kind kind, String title, String body,
                      Instant observedAt, Optional<Instant> dueAt, Progress progress) {
    public enum Kind { MESSAGE, ANNOUNCEMENT, ASSIGNMENT, QUIZ, CHECK_IN, LESSON, OTHER }
    public enum Progress { UNKNOWN, OPEN, DONE }

    public RawItem {
        Objects.requireNonNull(key);
        if (revision < 0) {
            throw new IllegalArgumentException("Negative revision");
        }
        Objects.requireNonNull(kind);
        SourceKey.required(title);
        Objects.requireNonNull(body);
        Objects.requireNonNull(observedAt);
        Objects.requireNonNull(dueAt);
        Objects.requireNonNull(progress);
    }

    @Override
    public String toString() {
        return "RawItem[kind=" + kind + ", revision=" + revision + "]";
    }
}
