package org.quietcampus.yuketang;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Result of applying one local synthetic classroom event. */
public record ClassroomEventResult(Status status, Optional<LessonIdentity> lesson,
                                   List<Reminder> emittedReminders) {
    public ClassroomEventResult {
        Objects.requireNonNull(status);
        Objects.requireNonNull(lesson);
        emittedReminders = List.copyOf(Objects.requireNonNull(emittedReminders));
    }

    public enum Status {
        APPLIED,
        DUPLICATE,
        REJECTED,
        UNSUPPORTED,
        STALE,
        IGNORED,
        CONFLICT
    }
}
