package org.quietcampus.core;

import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.text.Normalizer;
import java.util.Collection;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.quietcampus.core.TaskStore.Snapshot;

/**
 * 用户选中某一项后才进行只读核对。只比较同账号、同可靠课程的活跃任务。
 * 不写库、不修改可信映射、不改变 TaskProcessor 自动合并条件。
 */
public final class DuplicateReview {
    public enum Reason {
        SAME_TRUSTED_COURSE, SAME_TITLE, SIMILAR_TITLE, DIFFERENT_SOURCES,
        SAME_DEADLINE, DEADLINE_CONFLICT, MISSING_DEADLINE, NEEDS_CONFIRMATION
    }

    public record Evidence(RawItem item, MessageContext context) {
        public Evidence {
            Objects.requireNonNull(item);
            Objects.requireNonNull(context);
        }

        @Override
        public String toString() {
            return "ReviewEvidence[redacted]";
        }
    }

    public record Suggestion(Snapshot selected, Snapshot candidate, int similarityPercent, Set<Reason> reasons) {
        public Suggestion {
            Objects.requireNonNull(selected);
            Objects.requireNonNull(candidate);
            reasons = Set.copyOf(reasons);
            if (similarityPercent < 0 || similarityPercent > 100) throw new IllegalArgumentException();
        }

        @Override
        public String toString() {
            return "DuplicateSuggestion[similarity=" + similarityPercent + ", reasons=" + reasons + "]";
        }
    }

    private record Identity(String account, String course, Optional<String> trustedTask) {}
    private record Title(String text, List<String> numbers, Set<Long> pairs) {}

    private static final Pattern RECEIPT = Pattern.compile(
            "签到|回执|已(?:经)?(?:上交|交了|提交|完成|上传)|提交成功|交完了|我交了|我做完了|仅供参考|示例消息");
    private static final Pattern NUMBERS = Pattern.compile("[0-9]+|(?:第|实验|作业|报告|任务|练习)[零〇一二两三四五六七八九十百]+");
    private static final Pattern NOISE = Pattern.compile("^(?:作业通知|作业提醒|课程通知|课程作业|提交作业|作业提交|请完成作业|群消息|通知|消息)$");
    private static final Comparator<Suggestion> BEST = Comparator.comparingInt(Suggestion::similarityPercent)
            .reversed().thenComparing(s -> s.candidate().task().id().toString());
    private final CampusRules rules;

    public DuplicateReview(CampusRules rules) {
        this.rules = Objects.requireNonNull(rules);
    }

    /**
     * 每项只核对一次，保留前 limit 条。输入必须来自同一次已提交的任务与收件箱读取。
     * 存在互相矛盾的任务快照时应刷新，不把不同版本拼成一份建议。
     */
    public List<Suggestion> suggest(Snapshot selected, Collection<Snapshot> snapshots,
                                    Map<ItemKey, Evidence> evidenceByKey, int limit) {
        if (limit < 1 || limit > 200) throw new IllegalArgumentException("Expected 1 to 200 suggestions");
        Objects.requireNonNull(snapshots);
        Objects.requireNonNull(evidenceByKey);
        var anchor = selected.task();
        var title = title(anchor.title());
        if (title.isEmpty() || !active(anchor)) return List.of();
        var identity = identity(anchor, title.get(), evidenceByKey);
        if (identity.isEmpty()) return List.of();
        var seen = new HashMap<UUID, Snapshot>();
        seen.put(anchor.id(), selected);
        var best = new PriorityQueue<Suggestion>(limit, BEST.reversed());
        for (var other : snapshots) {
            var candidate = other.task();
            var previous = seen.putIfAbsent(candidate.id(), other);
            if (previous != null) {
                if (!previous.equals(other)) throw new ConcurrentModificationException("Inconsistent review snapshots");
                continue;
            }
            if (!active(candidate) || candidate.evidence().stream()
                    .anyMatch(key -> !key.source().account().equals(identity.get().account()))) continue;
            var otherTitle = title(candidate.title());
            if (otherTitle.isEmpty()) continue;
            int score = similarity(title.get(), otherTitle.get());
            if (score < 75) continue;
            var otherId = identity(candidate, otherTitle.get(), evidenceByKey);
            if (otherId.isEmpty() || !compatible(identity.get(), otherId.get())) continue;
            var reasons = reasons(anchor, candidate, title.get().text().equals(otherTitle.get().text()));
            best.add(new Suggestion(selected, other, score, reasons));
            if (best.size() > limit) best.remove();
        }
        return best.stream().sorted(BEST).toList();
    }

    private static boolean active(Task task) {
        return !task.evidence().isEmpty()
                && (task.status() == Task.Status.OPEN || task.status() == Task.Status.NEEDS_CONFIRMATION);
    }

    private Optional<Identity> identity(Task task, Title title, Map<ItemKey, Evidence> evidenceByKey) {
        String account = task.evidence().getFirst().source().account();
        String course = null;
        Optional<String> trustedTask = Optional.empty();
        boolean matchingTitle = false;
        for (var key : task.evidence()) {
            var evidence = evidenceByKey.get(key);
            if (evidence == null || !evidence.item().key().equals(key) || !account.equals(key.source().account())) {
                return Optional.empty();
            }
            var item = evidence.item();
            var ctx = evidence.context();
            if (ctx.courseId().isEmpty()) return Optional.empty();
            if (course != null && !course.equals(ctx.courseId().get())) return Optional.empty();
            course = ctx.courseId().get();
            if (ctx.trustedTaskId().isPresent()) {
                if (trustedTask.isPresent() && !trustedTask.equals(ctx.trustedTaskId())) return Optional.empty();
                trustedTask = ctx.trustedTaskId();
            }
            boolean structured = item.kind() == RawItem.Kind.ASSIGNMENT || item.kind() == RawItem.Kind.QUIZ;
            if (!structured && !ctx.teacher()) return Optional.empty();
            if (RECEIPT.matcher(item.title()).find() || RECEIPT.matcher(item.body()).find()) return Optional.empty();
            var decision = rules.evaluate(item, ctx);
            if (!decision.createTask() || decision.category() == MessageDecision.Category.CHECK_IN) return Optional.empty();
            matchingTitle |= title.text().equals(normalize(item.title()));
        }
        return matchingTitle ? Optional.of(new Identity(account, course, trustedTask)) : Optional.empty();
    }

    private static boolean compatible(Identity first, Identity second) {
        return first.account().equals(second.account()) && first.course().equals(second.course())
                && (first.trustedTask().isEmpty() || second.trustedTask().isEmpty()
                || first.trustedTask().equals(second.trustedTask()));
    }

    private static String normalize(String title) {
        var text = Normalizer.normalize(title, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        var result = new StringBuilder();
        text.codePoints().filter(Character::isLetterOrDigit).forEach(result::appendCodePoint);
        return result.toString();
    }

    private static Optional<Title> title(String value) {
        String text = normalize(value);
        var points = text.codePoints().toArray();
        if (points.length < 4 || NOISE.matcher(text).matches()) return Optional.empty();
        var numbers = NUMBERS.matcher(text).results().map(match -> match.group()).toList();
        var pairs = new HashSet<Long>();
        for (int i = 1; i < points.length; i++) {
            pairs.add(((long) points[i - 1] << 21) | points[i]);
        }
        return Optional.of(new Title(text, numbers, pairs));
    }

    /** 归一化标题完全相同优先。章节和次数不同不建议，其他按相邻双字组合的 Dice 系数评分。 */
    private static int similarity(Title first, Title second) {
        if (!first.numbers().equals(second.numbers())) return 0;
        if (first.text().equals(second.text())) return 100;
        int overlap = 0;
        for (var pair : first.pairs()) {
            if (second.pairs().contains(pair)) overlap++;
        }
        return Math.min(99, 200 * overlap / (first.pairs().size() + second.pairs().size()));
    }

    private static Set<Reason> reasons(Task selected, Task other, boolean exactTitle) {
        var reasons = EnumSet.of(Reason.SAME_TRUSTED_COURSE, exactTitle ? Reason.SAME_TITLE : Reason.SIMILAR_TITLE);
        if (!selected.evidence().getFirst().source().equals(other.evidence().getFirst().source())) {
            reasons.add(Reason.DIFFERENT_SOURCES);
        }
        if (selected.dueAt().isEmpty() || other.dueAt().isEmpty()) {
            reasons.add(Reason.MISSING_DEADLINE);
        } else {
            reasons.add(selected.dueAt().equals(other.dueAt()) ? Reason.SAME_DEADLINE : Reason.DEADLINE_CONFLICT);
        }
        if (selected.status() == Task.Status.NEEDS_CONFIRMATION || other.status() == Task.Status.NEEDS_CONFIRMATION) {
            reasons.add(Reason.NEEDS_CONFIRMATION);
        }
        return reasons;
    }
}
