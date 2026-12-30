package org.quietcampus.desktop;

import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** 只对内存快照做投影。搜索、日期切换均不重新读取来源。 */
final class Agenda {
    enum Section { TODAY, RECORDS, TASKS }

    static final SourceKey DEMO = new SourceKey("demo", "offline", "class");

    private final Map<ItemKey, RawItem> records;
    private final List<AgendaEntry> entries;
    private final List<SourceHealth> sources;
    private final Map<SourceKey, String> names;
    private final Map<ItemKey, List<Integer>> linked;
    private final Map<UUID, Integer> taskIndex;

    static Agenda single(List<RawItem> items, SourceState state) {
        SourceKey key = items.isEmpty() ? DEMO : items.getFirst().key().source();
        if (items.stream().anyMatch(item -> !item.key().source().equals(key))) {
            throw new IllegalArgumentException("Expected a single source snapshot");
        }
        return new Agenda(items, List.of(), Map.of(key, state));
    }

    Agenda(List<RawItem> items, List<Task> tasks, Map<SourceKey, SourceState> states) {
        this(indexItems(items), tasks, states, Map.of(), Map.of());
    }

    Agenda(WorkspaceSnapshot data) {
        this(indexItems(data.items()), data.tasks(), data.states(), data.activity(), data.flags());
    }

    private static Map<ItemKey, RawItem> indexItems(List<RawItem> items) {
        var unique = new LinkedHashMap<ItemKey, RawItem>();
        for (var item : items) {
            unique.merge(item.key(), item, (previous, incoming) ->
                    incoming.revision() > previous.revision() ? incoming : previous);
        }
        return Collections.unmodifiableMap(unique);
    }

    private Agenda(Map<ItemKey, RawItem> items, List<Task> tasks, Map<SourceKey, SourceState> states,
                   Map<SourceKey, SourceActivity> activity, Map<ItemKey, MessageFlags> flags) {
        this(items, tasks, health(items, tasks, states, activity), flags, null);
    }

    private static List<SourceHealth> health(Map<ItemKey, RawItem> items, List<Task> tasks,
                                             Map<SourceKey, SourceState> states, Map<SourceKey, SourceActivity> activity) {
        var counts = new LinkedHashMap<SourceKey, Integer>();
        var snapshot = Map.copyOf(states);
        snapshot.keySet().forEach(key -> counts.put(key, 0));
        tasks.forEach(task -> task.evidence().forEach(key -> counts.putIfAbsent(key.source(), 0)));
        items.keySet().forEach(key -> counts.merge(key.source(), 1, Integer::sum));
        return counts.entrySet().stream()
                .map(pair -> new SourceHealth(pair.getKey(), Optional.ofNullable(snapshot.get(pair.getKey())), pair.getValue(),
                        snapshot.containsKey(pair.getKey()) ? activity.getOrDefault(pair.getKey(), SourceHealth.READ_ONLY)
                                : SourceHealth.READ_ONLY))
                .sorted(Comparator.comparingInt(SourceHealth::priority).thenComparing(SourceHealth::name))
                .toList();
    }

    private Agenda(Map<ItemKey, RawItem> records, List<Task> tasks, List<SourceHealth> sources,
                   Map<ItemKey, MessageFlags> flags, List<AgendaEntry> originalRows) {
        this.records = records;
        this.sources = sources;
        names = sources.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(SourceHealth::key, SourceHealth::name));
        var all = new ArrayList<AgendaEntry>();
        var links = new LinkedHashMap<ItemKey, List<Integer>>();
        var indices = new LinkedHashMap<UUID, Integer>();
        for (var task : tasks) {
            int index = all.size();
            if (indices.putIfAbsent(task.id(), index) != null) {
                throw new IllegalArgumentException("Expected one snapshot per task");
            }
            task.evidence().stream().distinct().forEach(key ->
                    links.computeIfAbsent(key, ignored -> new ArrayList<>()).add(index));
            all.add(taskEntry(task));
        }
        taskIndex = Map.copyOf(indices);
        links.replaceAll((key, list) -> List.copyOf(list));
        linked = Map.copyOf(links);
        if (originalRows != null) {
            all.addAll(originalRows);
        } else {
            records.values().forEach(item -> all.add(AgendaEntry.from(item,
                    Optional.ofNullable(flags.get(item.key())), sourceName(item.key().source()))));
        }
        entries = List.copyOf(all);
    }

    // 只替换本地任务及其关联，来源记录和同步状态来自窗口启动时的快照。
    Agenda withTasks(List<Task> tasks) {
        return new Agenda(records, tasks, sources, Map.of(), entries.subList(taskCount(), entries.size()));
    }

    // 回执仅允许状态变化。复用记录、来源和关联索引，不在界面线程重新处理所有原文。
    private Agenda(Agenda original, int index, Task saved) {
        this.records = original.records;
        this.sources = original.sources;
        this.names = original.names;
        this.linked = original.linked;
        this.taskIndex = original.taskIndex;
        var updated = new ArrayList<>(original.entries);
        updated.set(index, taskEntry(saved));
        this.entries = List.copyOf(updated);
    }

    private AgendaEntry taskEntry(Task task) {
        return AgendaEntry.from(task, task.evidence().stream().map(records::get)
                .filter(Objects::nonNull).toList(), this::sourceName);
    }

    String sourceName(SourceKey key) {
        return names.containsKey(key) ? names.get(key) : SourceHealth.name(key);
    }

    Optional<RawItem> evidence(ItemKey key) {
        return Optional.ofNullable(records.get(key));
    }

    List<AgendaEntry> linkedTasks(ItemKey key) {
        return linked.getOrDefault(key, List.of()).stream().map(entries::get).toList();
    }

    int recordCount() {
        return records.size();
    }

    int taskCount() {
        return taskIndex.size();
    }

    Agenda replace(Task saved) {
        Integer index = taskIndex.get(saved.id());
        if (index == null || !entries.get(index).evidence().equals(saved.evidence())) {
            throw new IllegalArgumentException("Unexpected task identity or evidence");
        }
        return new Agenda(this, index, saved);
    }

    List<SourceHealth> sources() {
        return sources;
    }

    /** 显示快照中的分歧，操作提示以核对为先，绝不推断某一方已经完成。 */
    Optional<String> caution(AgendaEntry entry) {
        for (var key : entry.evidence()) {
            var item = records.get(key);
            if (item == null) {
                return Optional.of("缺少部分来源依据，请核对原始要求。");
            }
            for (var source : sources) {
                if (source.key().equals(key.source()) && !source.current()) {
                    return Optional.of(source.status() + "，请在原平台核对最新安排。");
                }
            }
            if (entry.localTask()) {
                if (!entry.due().equals(item.dueAt())) {
                    return Optional.of("本地任务与来源的截止信息不同，请先核对。");
                }
                if (!entry.closed() && item.progress() == RawItem.Progress.DONE) {
                    return Optional.of("来源已标记完成，请核对本地任务是否仍需处理。");
                }
            } else {
                var related = linkedTasks(key);
                if (item.progress() != RawItem.Progress.DONE && related.stream().anyMatch(AgendaEntry::closed)) {
                    return Optional.of("有关联任务已结束，请先核对来源进度，避免重复处理。");
                }
                if (related.stream().anyMatch(task -> !task.due().equals(item.dueAt()))) {
                    return Optional.of("本地任务与来源的截止信息不同，请先核对。");
                }
            }
        }
        return Optional.empty();
    }

    String summary() {
        if (sources.isEmpty()) {
            return "未配置数据源";
        }
        if (sources.size() == 1) {
            return sources.getFirst().summary();
        }
        long incomplete = sources.stream().filter(source -> !source.current()).count();
        return incomplete == 0 ? sources.size() + " 个来源本轮已同步"
                : incomplete + " 个来源未同步完成，请核对";
    }

    String empty(Section section, boolean filtered) {
        if (section == Section.TASKS && taskCount() == 0) {
            return "暂无本地任务";
        }
        if (records.isEmpty() && (section == Section.RECORDS || entries.isEmpty())) {
            if (sources.size() > 1 && sources.stream().allMatch(SourceHealth::current)) {
                return "所有来源均已同步，暂无记录";
            }
            return summary();
        }
        if (filtered) {
            return "没有匹配的事项，试试清空筛选";
        }
        return section == Section.TODAY ? "今日暂无优先事项，可查看收件箱" : "暂无事项";
    }

    boolean timeChanged(ZonedDateTime before, ZonedDateTime after) {
        if (!after.toLocalDate().equals(before.toLocalDate())) {
            return true;
        }
        // 当前未命中的条目也可能跨过截止时间，随后命中“已过截止”搜索。
        var start = before.toInstant();
        var end = after.toInstant();
        for (var entry : entries) {
            if (entry.due().isPresent() && !entry.closed()) {
                var time = entry.due().get();
                if (time.isAfter(start) != time.isAfter(end)) {
                    return true;
                }
            }
        }
        return false;
    }

    List<AgendaEntry> select(ZonedDateTime now, Section section, String query, boolean deadlinesOnly) {
        return select(now, section, query, deadlinesOnly, Optional.empty());
    }

    /** 简报不受今日窗口限制。已纳入任务的依据仍可在收件箱单独核对。 */
    List<AgendaEntry> briefing(ZonedDateTime now, String query, boolean deadlinesOnly) {
        var conversations = new HashSet<ItemKey>();
        for (var row : entries) {
            if (row.flags().filter(MessageFlags::conversationRule).isPresent()) conversations.addAll(row.evidence());
        }
        var terms = query.toLowerCase(Locale.ROOT).strip().split("(?U)\\s+");
        return entries.stream()
                .filter(entry -> !entry.silent())
                .filter(entry -> {
                    if (entry.flags().filter(MessageFlags::conversationRule).isPresent()) return true;
                    if (entry.rank(now) != AgendaEntry.Rank.BRIEFING) return false;
                    return entry.localTask() ? entry.evidence().stream().noneMatch(conversations::contains)
                            : !linked.containsKey(entry.evidence().getFirst());
                })
                .filter(entry -> (!deadlinesOnly || entry.due().isPresent()) && entry.matches(terms, now))
                .sorted(Comparator.comparing((AgendaEntry entry) -> entry.due().orElse(Instant.MAX))
                        .thenComparing(entry -> entry.observed().orElse(Instant.MIN), Comparator.reverseOrder())
                        .thenComparing(AgendaEntry::title))
                .toList();
    }

    List<AgendaEntry> select(ZonedDateTime now, Section section, String query, boolean deadlinesOnly,
                             Optional<SourceKey> source) {
        if (source.isPresent() && section != Section.RECORDS) {
            throw new IllegalArgumentException("Source selection is for records only");
        }
        var terms = query.toLowerCase(Locale.ROOT).strip().split("(?U)\\s+");
        var order = Comparator.comparing((AgendaEntry entry) -> entry.rank(now))
                .thenComparing((left, right) -> {
                    var a = left.due().orElse(Instant.MAX);
                    var b = right.due().orElse(Instant.MAX);
                    // 已过截止时先看最近错过的，避免积压记录淹没当日事项。
                    return left.rank(now) == AgendaEntry.Rank.OVERDUE ? b.compareTo(a) : a.compareTo(b);
                })
                .thenComparing(entry -> entry.observed().orElse(Instant.MIN), Comparator.reverseOrder())
                .thenComparing(AgendaEntry::title);
        // 今日把依据合入任务。若任务未注明或晚于原始截止，仍单列原始记录，以免漏看。
        var covered = new HashSet<ItemKey>();
        var result = new ArrayList<AgendaEntry>();
        for (var entry : entries) {
            if (section == Section.TODAY && entry.localTask()
                    && entry.task().get().status() == Task.Status.COMPLETED) {
                // 同一截止的原文不应在完成任务后又变成待办。收件箱保留原始来源进度。
                for (var key : entry.evidence()) {
                    var item = records.get(key);
                    if (item != null && entry.due().equals(item.dueAt())) {
                        covered.add(key);
                    }
                }
            }
            boolean eligible = switch (section) {
                case TODAY -> entry.inToday(now);
                case TASKS -> entry.localTask();
                case RECORDS -> !entry.localTask() && (source.isEmpty()
                        || source.get().equals(entry.evidence().getFirst().source()));
            };
            if (!eligible || deadlinesOnly && entry.due().isEmpty()) {
                continue;
            }
            if (!entry.matches(terms, now)) {
                continue;
            }
            if (section == Section.TODAY) {
                if (entry.localTask()) {
                    for (var key : entry.evidence()) {
                        RawItem original = records.get(key);
                        if (original != null && !original.dueAt().orElse(Instant.MAX)
                                .isBefore(entry.due().orElse(Instant.MAX))) {
                            covered.add(key);
                        }
                    }
                } else if (covered.contains(entry.evidence().getFirst())) {
                    continue;
                }
            }
            result.add(entry);
        }
        if (section == Section.RECORDS) {
            order = Comparator.comparing((AgendaEntry entry) -> entry.observed().orElseThrow(),
                    Comparator.reverseOrder()).thenComparing(order);
        }
        result.sort(order);
        return List.copyOf(result);
    }
}
