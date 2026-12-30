package org.quietcampus.core;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static org.quietcampus.core.ReminderPlan.Group;
import static org.quietcampus.core.TaskStore.Snapshot;
import static org.quietcampus.domain.Task.Status.*;

/** 无轮询及弹窗副作用。仅处理已提交任务，按当前时刻重算临期，不长期复用消息刚到时的紧急标志。 */
public final class ReminderPlanner {
    private static final Comparator<Snapshot> ORDER = Comparator
            .comparing((Snapshot s) -> s.task().dueAt().orElse(null), Comparator.nullsLast(Instant::compareTo))
            .thenComparing(s -> s.task().id().toString());
    private final Clock clock;
    private final Duration lead;

    public ReminderPlanner(Clock clock) {
        this(clock, RuleSettings.defaults().urgentWindow());
    }

    public ReminderPlanner(Clock clock, Duration lead) {
        this.clock = Objects.requireNonNull(clock);
        if (!lead.isPositive()) throw new IllegalArgumentException("Expected a positive reminder window");
        this.lead = lead;
    }

    /** 后台分页读取。版本变化、游标失效、读取异常均上抛，不返回部分结果。 */
    public ReminderPlan plan(TaskStore store, boolean focus) {
        var snapshots = new ArrayList<Snapshot>();
        var seen = new HashSet<TaskStore.Cursor>();
        var cursor = Optional.<TaskStore.Cursor>empty();
        do {
            var page = store.page(TaskStore.Query.all(), cursor, 100);
            snapshots.addAll(page.entries());
            cursor = page.next();
            if (cursor.isPresent() && (page.entries().isEmpty() || !seen.add(cursor.get()))) {
                throw new IllegalStateException("Invalid task page progression");
            }
        } while (cursor.isPresent());
        return plan(snapshots, focus);
    }

    /** 传入同一任务的多个版本时只采用最新提交。相同版本内容不同则拒绝整批。 */
    public ReminderPlan plan(Collection<Snapshot> snapshots, boolean focus) {
        var latest = new HashMap<UUID, Snapshot>();
        for (var snapshot : snapshots) {
            latest.merge(snapshot.task().id(), snapshot, (previous, next) -> {
                if (previous.version() == next.version() && !previous.equals(next)) {
                    throw new ConcurrentModificationException("Different tasks with same version");
                }
                return previous.version() > next.version() ? previous : next;
            });
        }
        var urgent = new ArrayList<Snapshot>();
        var deferred = new ArrayList<Snapshot>();
        var groups = new EnumMap<Group, List<Snapshot>>(Group.class);
        var now = clock.instant();
        var today = now.atZone(clock.getZone()).toLocalDate();
        var tomorrow = today.plusDays(1);
        var midnight = tomorrow.atStartOfDay(clock.getZone()).toInstant();
        Instant next = null;
        for (var row : latest.values().stream().sorted(ORDER).toList()) {
            var task = row.task();
            if (task.status() != OPEN && task.status() != NEEDS_CONFIRMATION) continue;
            var due = task.dueAt().orElse(null);
            Group group;
            if (due == null) {
                group = Group.UNDATED;
            } else if (!due.isAfter(now)) {
                group = Group.OVERDUE;
            } else if (Duration.between(now, due).compareTo(lead) <= 0) {
                urgent.add(row);
                next = earlier(next, due);
                continue;
            } else {
                next = earlier(next, due.minus(lead));
                var date = due.atZone(clock.getZone()).toLocalDate();
                group = date.equals(today) ? Group.TODAY : date.equals(tomorrow) ? Group.TOMORROW : Group.LATER;
                if (group != Group.TODAY) next = earlier(next, midnight);
            }
            groups.computeIfAbsent(group, ignored -> new ArrayList<>()).add(row);
            if (focus) deferred.add(row);
        }
        return new ReminderPlan(urgent, deferred, groups, Optional.ofNullable(next));
    }

    private static Instant earlier(Instant left, Instant right) {
        return left == null || right.isBefore(left) ? right : left;
    }
}
