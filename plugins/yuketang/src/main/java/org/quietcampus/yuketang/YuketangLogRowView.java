package org.quietcampus.yuketang;

import java.util.Objects;

/** One visible classroom-log row. The title is never treated as quiz content. */
record YuketangLogRowView(String lessonKey, long revision, String title, String body) {
    YuketangLogRowView {
        Objects.requireNonNull(lessonKey);
        Objects.requireNonNull(title);
        Objects.requireNonNull(body);
        if (revision < 0) {
            throw new IllegalArgumentException("Invalid log revision");
        }
    }
}
