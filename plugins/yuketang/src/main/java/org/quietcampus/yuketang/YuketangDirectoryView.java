package org.quietcampus.yuketang;

import java.util.List;
import java.util.Objects;

/** Read-only snapshot of the "我听的课" directory. */
record YuketangDirectoryView(YuketangPageState state, String accountLabel, String deployment,
                             List<YuketangCourseCardView> cards) {
    YuketangDirectoryView {
        Objects.requireNonNull(state);
        Objects.requireNonNull(accountLabel);
        Objects.requireNonNull(deployment);
        cards = List.copyOf(Objects.requireNonNull(cards));
    }
}
