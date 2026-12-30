package org.quietcampus.yuketang;

import java.util.List;
import java.util.Objects;

/** One bounded scroll read of the classroom filter. */
record YuketangLogBatchView(YuketangPageState state, List<YuketangLogRowView> rows, boolean endMarkerSeen) {
    YuketangLogBatchView {
        Objects.requireNonNull(state);
        rows = List.copyOf(Objects.requireNonNull(rows));
    }
}
