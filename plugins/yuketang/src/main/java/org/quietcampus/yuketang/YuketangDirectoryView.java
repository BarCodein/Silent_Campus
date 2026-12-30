package org.quietcampus.yuketang;

import java.util.List;
import java.util.Objects;

/** Read-only snapshot of the "我听的课" directory. */
record YuketangDirectoryView(YuketangPageState state, String accountLabel, String deployment,
                             List<YuketangCourseCardView> cards,
                             List<YuketangOfficialDirectory.Course> officialCourses) {
    YuketangDirectoryView(YuketangPageState state, String accountLabel, String deployment,
                          List<YuketangCourseCardView> cards) {
        this(state, accountLabel, deployment, cards, List.of());
    }

    YuketangDirectoryView {
        Objects.requireNonNull(state);
        Objects.requireNonNull(accountLabel);
        Objects.requireNonNull(deployment);
        cards = List.copyOf(Objects.requireNonNull(cards));
        officialCourses = List.copyOf(Objects.requireNonNull(officialCourses));
    }
}
