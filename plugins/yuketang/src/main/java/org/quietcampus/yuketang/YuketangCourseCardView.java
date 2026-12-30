package org.quietcampus.yuketang;

import java.util.Objects;

/** Limited fields extracted from one directory card; class text stays scoped to this card. */
record YuketangCourseCardView(String title, String classLabel, String noticeKey,
                              long noticeRevision, String openNotice) {
    YuketangCourseCardView {
        Objects.requireNonNull(title);
        Objects.requireNonNull(classLabel);
        Objects.requireNonNull(noticeKey);
        Objects.requireNonNull(openNotice);
        if (noticeRevision < 0) {
            throw new IllegalArgumentException("Invalid notice revision");
        }
    }
}
