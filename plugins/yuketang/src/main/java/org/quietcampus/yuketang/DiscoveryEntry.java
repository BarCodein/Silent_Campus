package org.quietcampus.yuketang;

import java.util.Objects;

/** One fully scoped synthetic discovery candidate. */
record DiscoveryEntry(LessonIdentity lesson, Status status, long ordinal, long revision, String title) {
    DiscoveryEntry {
        Objects.requireNonNull(lesson);
        Objects.requireNonNull(status);
        if (ordinal < 0 || revision < 0 || title == null || title.isBlank()) {
            throw new IllegalArgumentException("Invalid discovery entry");
        }
    }

    enum Status {
        ACTIVE,
        ENDED
    }
}
