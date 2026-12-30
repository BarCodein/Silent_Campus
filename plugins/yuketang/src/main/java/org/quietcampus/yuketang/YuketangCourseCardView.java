package org.quietcampus.yuketang;

import java.util.Objects;

/** Limited fields extracted from one directory card; class text stays scoped to this card. */
record YuketangCourseCardView(String title, String classLabel, String noticeKey,
                              long noticeRevision, String openNotice, String classroomId) {
    YuketangCourseCardView(String title, String classLabel, String noticeKey,
                           long noticeRevision, String openNotice) {
        this(title, classLabel, noticeKey, noticeRevision, openNotice, "");
    }

    YuketangCourseCardView {
        Objects.requireNonNull(title);
        Objects.requireNonNull(classLabel);
        Objects.requireNonNull(noticeKey);
        Objects.requireNonNull(openNotice);
        Objects.requireNonNull(classroomId);
        if (noticeRevision < 0) {
            throw new IllegalArgumentException("Invalid notice revision");
        }
    }
}
