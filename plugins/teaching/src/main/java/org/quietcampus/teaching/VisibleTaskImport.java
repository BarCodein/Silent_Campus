package org.quietcampus.teaching;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.RawItem.Kind;
import org.quietcampus.domain.RawItem.Progress;
import org.quietcampus.teaching.TeachingBatch.Entry;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import static org.quietcampus.teaching.TeachingInput.checkInterrupted;
import static org.quietcampus.teaching.TeachingInput.require;

/**
 * 本人明确选择的可见清单，仅解析传入的四列表格文本。首行为平台、账号显示名、课程、期次或班级。
 * 之后各行为类型、标题、北京时间截止、本人状态。单元格用制表符隔开，未知字段用问号。
 * 不访问文件、剪贴板、网站或工作区，不作为实时来源注册。
 */
public final class VisibleTaskImport {
    public static final String MOOC = "mooc.visible";
    public static final String SPOC = "spoc.visible";
    public static final String YUKETANG = "yuketang.visible";

    private static final Set<String> UNKNOWN = Set.of("?", "？", "未知", "待确认");
    private static final Pattern CLASSROOM = Pattern.compile(
            "正在上课|进入课堂|进入教室|随堂答题|课堂互动|课堂考试|签到|直播中|开课提醒");
    private final CourseBinding binding;
    private final String platform;
    private final Clock clock;

    public VisibleTaskImport(CourseBinding binding, Clock clock) {
        this.binding = Objects.requireNonNull(binding);
        this.clock = Objects.requireNonNull(clock);
        platform = switch (binding.source().pluginId()) {
            case MOOC -> "MOOC";
            case SPOC -> "SPOC";
            case YUKETANG -> "雨课堂";
            default -> throw new IllegalArgumentException("Expected a separate visible list source");
        };
    }

    /** 同一专用来源使用上一次成功保存的游标。失败整批拒绝，未列出的历史任务不推定取消。 */
    public PullInput.Page parse(String table, Optional<String> cursor) throws InputFailure, InterruptedException {
        checkInterrupted();
        try {
            require(table.length() <= 262144);
            var lines = table.lines().limit(TeachingInput.MAX_ROWS + 2L).toList();
            require(lines.size() >= 2 && lines.size() <= TeachingInput.MAX_ROWS + 1);
            var header = columns(lines.getFirst());
            require(platform.equals(header[0]) && binding.accountLabel().equals(header[1])
                    && binding.course().equals(header[2]) && binding.group().equals(header[3]));
            var batch = new TeachingBatch(binding, cursor);
            for (int index = 1; index < lines.size(); index++) {
                checkInterrupted();
                var row = columns(lines.get(index));
                batch.add(task(row[0], row[1], row[2], row[3]));
            }
            return batch.page(clock.instant());
        } catch (RuntimeException invalid) {
            checkInterrupted();
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
    }

    /** 与浏览器读取使用相同的本地核对视图，但不标为自动同步。 */
    public TeachingReview review(String table, Optional<String> cursor) throws InputFailure, InterruptedException {
        return new TeachingReview(binding, parse(table, cursor), clock);
    }

    private static String[] columns(String line) {
        String[] values = line.split("\t", 5);
        require(values.length == 4);
        for (int i = 0; i < values.length; i++) values[i] = CourseBinding.label(values[i]);
        return values;
    }

    private Entry task(String type, String title, String deadline, String status) {
        require(!CLASSROOM.matcher(title).find());
        boolean peer = type.equals("互评");
        require(!peer || !platform.equals("雨课堂"));
        Kind kind = switch (type) {
            case "作业", "课后作业", "互评" -> Kind.ASSIGNMENT;
            case "测验", "测试", "小测", "课后试卷" -> Kind.QUIZ;
            default -> throw new IllegalArgumentException("Unsupported activity");
        };
        String label = peer ? "作业互评" : kind == Kind.ASSIGNMENT ? "作业" : "小测";
        var progress = progress(kind, peer, status);
        String stage = peer ? "互评" : "提交";
        String summary = platform + " 可见清单，" + stage + "截止";
        Optional<Instant> due = Optional.empty();
        String slot;
        if (UNKNOWN.contains(deadline)) {
            summary += "待确认";
            slot = "?";
        } else if (!deadline.contains(":")) {
            var date = TeachingTime.date(deadline);
            summary += "日期 " + date + "（北京时间），具体时刻待确认";
            slot = date.toString();
        } else {
            var instant = TeachingTime.deadline(deadline);
            summary += "时间（北京时间）" + TeachingTime.display(instant);
            slot = instant.toString();
            due = Optional.of(instant);
        }
        if ("已截止".equals(status)) summary += "，列表显示已截止";
        summary += switch (progress) {
            case DONE, OPEN -> "，本人" + status;
            case UNKNOWN -> "，本人进度待确认";
        };
        return new Entry(kind, "【" + label + "】" + title, summary, due, progress, stage + ":" + slot);
    }

    private static Progress progress(Kind kind, boolean peer, String status) {
        if (UNKNOWN.contains(status) || status.equals("已截止")) return Progress.UNKNOWN;
        if (peer) {
            return switch (status) {
                case "已互评" -> Progress.DONE;
                case "未互评" -> Progress.OPEN;
                case "互评阶段" -> Progress.UNKNOWN;
                default -> throw new IllegalArgumentException("Unknown review status");
            };
        }
        if (kind == Kind.QUIZ) {
            if (status.equals("已交卷")) return Progress.DONE;
            if (status.equals("未交卷")) return Progress.OPEN;
        }
        return switch (status) {
            case "已提交", "已完成" -> Progress.DONE;
            case "未提交" -> Progress.OPEN;
            case "提交阶段", "前往作答", "开始作答", "可作答" -> Progress.UNKNOWN;
            default -> throw new IllegalArgumentException("Unknown submission status");
        };
    }
}
