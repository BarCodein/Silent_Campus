package org.quietcampus.teaching;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

import static org.quietcampus.teaching.TeachingInput.BEIJING;
import static org.quietcampus.teaching.TeachingInput.require;

/** 单次只读验收和本地核对。不写仓储、不推进宿主游标、不投递或执行任务。 */
public final class TeachingReview {
    public enum Timing { OVERDUE, TODAY, LATER, UNDATED, FINISHED }

    /** 本人是否提交以 item.progress() 为准。时间分类用于本次核对，不改变进度。 */
    public record TaskInfo(RawItem item, Timing timing) {}

    /** 仅供提醒。期限取本次观察后两分钟、开课后三小时和北京当日结束的最早值。 */
    public record LessonHint(RawItem item, Instant startedAt, Instant validUntil) {
        @Override public String toString() { return "LessonHint[redacted]"; }
    }

    public record Counts(int assignments, int quizzes, int lessons, int done, int open, int unknown,
                         int overdue, int today, int undated) {}

    /** 缺项只代表本次清单未观察到该记录。 */
    public record Comparison(int added, int changed, int unchanged, int absent) {}

    private static final Duration FRESHNESS = Duration.ofMinutes(2);
    private final CourseBinding binding;
    private final PullInput.Page page;
    private final Clock clock;
    private final List<TaskInfo> tasks;
    private final Counts counts;

    TeachingReview(CourseBinding binding, PullInput.Page page, Clock clock) {
        this.binding = binding;
        this.page = page;
        this.clock = clock;
        var work = new ArrayList<TaskInfo>();
        var now = clock.instant();
        int assignments = 0, quizzes = 0, lessons = 0;
        int done = 0, open = 0, unknown = 0, overdue = 0, today = 0, undated = 0;
        for (var item : page.items()) {
            require(binding.source().equals(item.key().source()));
            switch (item.kind()) {
                case ASSIGNMENT -> assignments++;
                case QUIZ -> quizzes++;
                case LESSON -> {
                    lessons++;
                    continue;
                }
                default -> throw new IllegalArgumentException("Unknown teaching item");
            }
            switch (item.progress()) {
                case DONE -> done++;
                case OPEN -> open++;
                case UNKNOWN -> unknown++;
            }
            var timing = timing(item, now);
            switch (timing) {
                case OVERDUE -> overdue++;
                case TODAY -> today++;
                case UNDATED -> undated++;
                default -> { }
            }
            work.add(new TaskInfo(item, timing));
        }
        work.sort(Comparator.comparing(TaskInfo::timing)
                .thenComparing(task -> task.item().dueAt().orElse(Instant.MAX))
                .thenComparing(task -> task.item().key().localId()));
        tasks = List.copyOf(work);
        counts = new Counts(assignments, quizzes, lessons, done, open, unknown, overdue, today, undated);
    }

    /** 必须在后台线程调用。失败按输入契约抛出，不返回伪空视图。 */
    public static TeachingReview read(CourseBinding binding, TeachingReader reader, Clock clock,
                                      Optional<String> cursor) throws InputFailure, InterruptedException {
        PullInput input = switch (binding.source().pluginId()) {
            case MoocInput.ID -> new MoocInput(binding, reader, clock);
            case YuketangInput.ID -> new YuketangInput(binding, reader, clock);
            default -> throw new IllegalArgumentException("Unknown teaching source");
        };
        return new TeachingReview(binding, input.pull(binding.source(), cursor), clock);
    }

    /** 含敏感字段和候选游标。只有宿主确认写入成功后才可沿用该游标。 */
    public PullInput.Page page() { return page; }

    public List<TaskInfo> tasks() { return tasks; }

    public Counts counts() { return counts; }

    /** 只在本次采集新鲜且唯一课次仍有效时给出线索。旧结果不得用于入课或判断签到。 */
    public Optional<LessonHint> currentLesson() {
        if (Thread.currentThread().isInterrupted()) return Optional.empty();
        var now = clock.instant();
        LessonHint candidate = null;
        for (var item : page.items()) {
            var live = YuketangInput.liveStart(item);
            if (live.isEmpty()) continue;
            if (candidate != null || now.isBefore(item.observedAt())) return Optional.empty();
            var start = live.orElseThrow();
            var stale = item.observedAt().plus(FRESHNESS);
            var end = YuketangInput.windowEnd(start);
            var until = stale.isBefore(end) ? stale : end;
            if (!now.isBefore(until) || item.observedAt().isBefore(start)) return Optional.empty();
            candidate = new LessonHint(item, start, until);
        }
        return Optional.ofNullable(candidate);
    }

    /** 只比较同一绑定的两次读取。任务更名或改期无稳定平台编号，保留新增和未观察到两项。 */
    public Comparison compareWith(TeachingReview previous) {
        require(binding.equals(previous.binding));
        var before = new HashMap<ItemKey, RawItem>();
        for (var item : previous.page.items()) before.put(item.key(), item);
        int added = 0, changed = 0, unchanged = 0;
        for (var item : page.items()) {
            var earlier = before.remove(item.key());
            if (earlier == null) {
                added++;
            } else if (item.kind() == earlier.kind() && item.title().equals(earlier.title())
                    && item.body().equals(earlier.body()) && item.progress() == earlier.progress()
                    && item.dueAt().equals(earlier.dueAt())) {
                unchanged++;
            } else {
                changed++;
            }
        }
        return new Comparison(added, changed, unchanged, before.size());
    }

    private static Timing timing(RawItem item, Instant now) {
        if (item.progress() == RawItem.Progress.DONE) return Timing.FINISHED;
        if (item.dueAt().isEmpty()) return Timing.UNDATED;
        var due = item.dueAt().orElseThrow();
        if (!due.isAfter(now)) return Timing.OVERDUE;
        return due.atZone(BEIJING).toLocalDate().equals(now.atZone(BEIJING).toLocalDate())
                ? Timing.TODAY : Timing.LATER;
    }

    @Override public String toString() { return "TeachingReview[" + counts + "]"; }
}
