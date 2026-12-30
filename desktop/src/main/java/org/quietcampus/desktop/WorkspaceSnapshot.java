package org.quietcampus.desktop;

import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 一个工作区的完整读模型。revision 在此窗口生命周期内单调递增。
 * 同步失败时宿主仍须附上有权读取的缓存，移除的来源和任务不会从旧版本复活。
 */
public record WorkspaceSnapshot(long revision, List<RawItem> items, List<Task> tasks,
                                Map<SourceKey, SourceState> states, WorkspaceSettings settings, FocusStats focus,
                                Map<SourceKey, SourceActivity> activity, Map<ItemKey, MessageFlags> flags,
                                Map<UUID, List<Instant>> deadlineCandidates, Map<ItemKey, InboxMark> inbox) {
    public WorkspaceSnapshot(long revision, List<RawItem> items, List<Task> tasks, Map<SourceKey, SourceState> states,
                             WorkspaceSettings settings, FocusStats focus, Map<SourceKey, SourceActivity> activity,
                             Map<ItemKey, MessageFlags> flags, Map<UUID, List<Instant>> deadlineCandidates) {
        this(revision, items, tasks, states, settings, focus, activity, flags, deadlineCandidates, Map.of());
    }

    public WorkspaceSnapshot(long revision, List<RawItem> items, List<Task> tasks, Map<SourceKey, SourceState> states) {
        this(revision, items, tasks, states, WorkspaceSettings.defaults(), FocusStats.empty());
    }

    public WorkspaceSnapshot(long revision, List<RawItem> items, List<Task> tasks, Map<SourceKey, SourceState> states,
                             WorkspaceSettings settings, FocusStats focus) {
        this(revision, items, tasks, states, settings, focus, Map.of(), Map.of());
    }

    public WorkspaceSnapshot(long revision, List<RawItem> items, List<Task> tasks, Map<SourceKey, SourceState> states,
                             WorkspaceSettings settings, FocusStats focus, Map<SourceKey, SourceActivity> activity,
                             Map<ItemKey, MessageFlags> flags) {
        this(revision, items, tasks, states, settings, focus, activity, flags, Map.of());
    }

    public WorkspaceSnapshot {
        items = List.copyOf(items);
        tasks = List.copyOf(tasks);
        states = Map.copyOf(states);
        activity = Map.copyOf(activity);
        flags = Map.copyOf(flags);
        inbox = Map.copyOf(inbox);
        deadlineCandidates = deadlineCandidates.entrySet().stream().collect(Collectors.toUnmodifiableMap(
                Map.Entry::getKey, entry -> List.copyOf(entry.getValue())));
        Objects.requireNonNull(settings);
        Objects.requireNonNull(focus);
        if (tasks.stream().map(Task::id).distinct().count() != tasks.size()) {
            throw new IllegalArgumentException("Duplicate task");
        }
    }

    @Override
    public String toString() {
        return "WorkspaceSnapshot[revision=" + revision + ", items=" + items.size() + ", tasks=" + tasks.size() + "]";
    }
}
