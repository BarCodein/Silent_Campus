package org.quietcampus.yuketang;

import java.util.List;
import java.util.Objects;

/** Immutable view of local evidence for one lesson. It is not a platform receipt. */
public record LessonStateSnapshot(LessonIdentity lesson, long ordinal, boolean discoveredActive,
                                  boolean openedEvent, boolean started, boolean ended, boolean selfJoined,
                                  AttendanceStatus attendance, int receivedEvents, int duplicateEvents,
                                  int rejectedEvents, List<String> receivedQuizQuestions,
                                  boolean lessonReminderSent, int quizRemindersSent, boolean superseded,
                                  boolean current) {
    public LessonStateSnapshot {
        Objects.requireNonNull(lesson);
        Objects.requireNonNull(attendance);
        receivedQuizQuestions = List.copyOf(Objects.requireNonNull(receivedQuizQuestions));
    }

    public enum AttendanceStatus {
        NONE,
        CONFIRMED,
        FAILED,
        UNKNOWN,
        CONFLICT
    }
}
