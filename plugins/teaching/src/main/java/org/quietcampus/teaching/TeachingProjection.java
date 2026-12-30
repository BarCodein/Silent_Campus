package org.quietcampus.teaching;

import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.quietcampus.teaching.TeachingInput.require;

/**
 * 在单个已授权来源的完整已提交收件箱中选择可以交给任务规则的证据。
 * 教学列表没有可靠的跨改期标识。同名同类型出现多个键时整组交人工核对，
 * 不据此创建第二项、合并、撤销原任务或用旧截止时间继续发提醒。
 */
public final class TeachingProjection {
    private record Label(RawItem.Kind kind, String title) {}

    private final List<RawItem> ready;
    private final Set<ItemKey> readyKeys;
    private final List<List<RawItem>> conflicts;
    private final List<RawItem> lessons;

    private TeachingProjection(List<RawItem> ready, List<List<RawItem>> conflicts, List<RawItem> lessons) {
        this.ready = List.copyOf(ready);
        readyKeys = ready.stream().map(RawItem::key).collect(Collectors.toUnmodifiableSet());
        this.conflicts = List.copyOf(conflicts);
        this.lessons = List.copyOf(lessons);
    }

    /** 传入该来源所有当前修订，每个键恰有一条。只传最后一页无法可靠识别改期。 */
    public static TeachingProjection select(SourceKey source, Collection<RawItem> committed) {
        boolean log = switch (source.pluginId()) {
            case YuketangInput.ID -> true;
            case MoocInput.ID, VisibleTaskImport.MOOC, VisibleTaskImport.SPOC, VisibleTaskImport.YUKETANG -> false;
            default -> throw new IllegalArgumentException("Unknown teaching source");
        };
        var seen = new HashSet<ItemKey>();
        var groups = new LinkedHashMap<Label, List<RawItem>>();
        var lessons = new ArrayList<RawItem>();
        for (var item : List.copyOf(committed)) {
            require(source.equals(item.key().source()) && seen.add(item.key()));
            if (log) {
                require(item.kind() == RawItem.Kind.LESSON);
                lessons.add(item);
            } else {
                require(item.kind() == RawItem.Kind.QUIZ || item.kind() == RawItem.Kind.ASSIGNMENT);
                groups.computeIfAbsent(new Label(item.kind(), item.title()), ignored -> new ArrayList<>()).add(item);
            }
        }
        var ready = new ArrayList<RawItem>();
        var conflicts = new ArrayList<List<RawItem>>();
        for (var group : groups.values()) {
            if (group.size() == 1) ready.add(group.getFirst());
            else conflicts.add(List.copyOf(group));
        }
        return new TeachingProjection(ready, conflicts, lessons);
    }

    /** 可以投影的完整记录，包括后来明确已交、已关闭的修订。 */
    public List<RawItem> ready() { return ready; }

    /** 用于筛选本来源可参与自动提醒的任务证据。其他来源和无证据的手工任务另行处理。 */
    public Set<ItemKey> readyKeys() { return readyKeys; }

    /** 每组保留全部原始记录，标题相同不能证明是同一项。 */
    public List<List<RawItem>> conflicts() { return conflicts; }

    /** 仅供查看课堂日志，实时提示另取最新成功读取的 TeachingReview.currentLesson()。 */
    public List<RawItem> lessons() { return lessons; }
}
