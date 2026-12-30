package org.quietcampus.yuketang;

import java.util.Objects;

/**
 * Validated synthetic classroom event. The classroom token value is deliberately not
 * retained; only its presence is recorded and it never proves attendance.
 */
record ClassroomEvent(String frameId, LessonIdentity lesson, long lessonOrdinal, long sequence, Kind kind,
                      boolean success, int businessCode, String receiptId, boolean classroomTokenPresent,
                      String questionId) {
    ClassroomEvent {
        Objects.requireNonNull(frameId);
        Objects.requireNonNull(lesson);
        Objects.requireNonNull(kind);
        Objects.requireNonNull(receiptId);
        Objects.requireNonNull(questionId);
        if (lessonOrdinal < 0 || sequence < 0) {
            throw new IllegalArgumentException("Invalid event ordering");
        }
    }

    String fingerprint() {
        return kind.name() + "|" + lessonOrdinal + "|" + sequence + "|" + success + "|" + businessCode + "|"
                + receiptId + "|" + classroomTokenPresent + "|" + questionId;
    }

    enum Kind {
        LESSON_OPENED,
        LESSON_ENDED,
        SELF_JOINED,
        ATTENDANCE_RESULT,
        ATTENDANCE_CALL,
        QUIZ,
        UNSUPPORTED
    }
}
