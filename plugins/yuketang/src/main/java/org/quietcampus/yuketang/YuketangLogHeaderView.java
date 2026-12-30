package org.quietcampus.yuketang;

import java.util.Objects;

/** Limited evidence from the selected course's study-log page before any lesson is opened. */
record YuketangLogHeaderView(YuketangPageState state, String accountLabel, String deployment,
                             String courseTitle, String classLabel, boolean classroomEntryPresent,
                             YuketangTaskAvailability taskAvailability) {
    YuketangLogHeaderView {
        Objects.requireNonNull(state);
        Objects.requireNonNull(accountLabel);
        Objects.requireNonNull(deployment);
        Objects.requireNonNull(courseTitle);
        Objects.requireNonNull(classLabel);
        Objects.requireNonNull(taskAvailability);
    }
}
