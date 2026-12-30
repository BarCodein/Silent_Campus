package org.quietcampus.yuketang;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Local, content-free audit evidence. Counts and categories only: no titles, names,
 * tokens, question text or raw wire payloads.
 */
public record Evidence(Kind kind, Instant at, Optional<LessonIdentity> lesson, Outcome outcome, int count) {
    public Evidence {
        Objects.requireNonNull(kind);
        Objects.requireNonNull(at);
        Objects.requireNonNull(lesson);
        Objects.requireNonNull(outcome);
        if (count < 0 || count > 1_000_000) {
            throw new IllegalArgumentException("Invalid evidence count");
        }
    }

    public enum Kind {
        HISTORY_LOG,
        HISTORY_END_MARKER,
        DISCOVERY,
        LESSON_STARTED,
        SELF_JOINED,
        ATTENDANCE,
        EVENT_RECEIVED,
        LESSON_ENDED,
        QUIZ_EVENT,
        CONNECTION_LOST,
        CONNECTION_RESTORED,
        QUIZ_CATALOG,
        QUIZ_UNPUBLISHED,
        QUIZ_READ,
        CONNECTOR_DIRECTORY,
        CONNECTOR_CLASSROOM_LOG,
        CONNECTOR_OPEN_NOTICE,
        CONNECTOR_TASKS
    }

    public enum Outcome {
        OK,
        FAILED,
        UNKNOWN,
        CONFIRMED,
        CONFLICT,
        REJECTED,
        DUPLICATE,
        STALE,
        UNSUPPORTED,
        UNPUBLISHED,
        IGNORED
    }

    @Override
    public String toString() {
        return "Evidence[kind=" + kind + ", outcome=" + outcome + ", count=" + count + "]";
    }
}
