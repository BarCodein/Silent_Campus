package org.quietcampus.core;

import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static org.quietcampus.core.TaskStore.Snapshot;

/** 紧急项立即放行，其他活跃任务进入简报。专注时 deferred 是暂缓展示的简报项。 */
public record ReminderPlan(List<Snapshot> urgent, List<Snapshot> deferred,
                           Map<Group, List<Snapshot>> briefing, Optional<Instant> nextEvaluation) {
    public enum Group { OVERDUE, TODAY, TOMORROW, LATER, UNDATED }

    public ReminderPlan {
        urgent = List.copyOf(urgent);
        deferred = List.copyOf(deferred);
        var groups = new EnumMap<Group, List<Snapshot>>(Group.class);
        for (var group : Group.values()) groups.put(group, List.copyOf(briefing.getOrDefault(group, List.of())));
        briefing = Collections.unmodifiableMap(groups);
        Objects.requireNonNull(nextEvaluation);
    }

    @Override
    public String toString() {
        return "ReminderPlan[urgent=" + urgent.size() + ", deferred=" + deferred.size() + "]";
    }
}
