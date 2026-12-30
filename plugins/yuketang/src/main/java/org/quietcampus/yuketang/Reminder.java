package org.quietcampus.yuketang;

import java.time.Instant;
import java.util.Objects;

/** A local reminder candidate. It is never dispatched outside the process by this plugin. */
public record Reminder(Kind kind, LessonIdentity lesson, String reference, Instant at) {
    public Reminder {
        Objects.requireNonNull(kind);
        Objects.requireNonNull(lesson);
        Objects.requireNonNull(reference);
        Objects.requireNonNull(at);
        if (kind == Kind.QUIZ_AVAILABLE) {
            Identifiers.require(reference, "question id");
        } else if (!reference.isEmpty()) {
            throw new IllegalArgumentException("Unexpected reminder reference");
        }
    }

    public enum Kind {
        LESSON_STARTED,
        QUIZ_AVAILABLE
    }

    @Override
    public String toString() {
        return "Reminder[kind=" + kind + "]";
    }
}
