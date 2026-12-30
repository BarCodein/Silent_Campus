package org.quietcampus.teaching;

import org.quietcampus.domain.RawItem;
import org.quietcampus.teaching.TeachingBatch.Entry;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.regex.Pattern;

public final class MoocInput extends TeachingInput {
    public static final String ID = "mooc";
    static final Pattern TASK = Pattern.compile("作业|测验|测试|小测|随堂测");

    public MoocInput(CourseBinding binding, TeachingReader reader, Clock clock) {
        super(ID, binding, reader, clock);
    }

    @Override
    Entry parse(TeachingReader.Row row, Instant observed) {
        String title = CourseBinding.label(row.title());
        boolean quiz = title.contains("测验") || title.contains("测试") || title.contains("小测")
                || title.contains("随堂测");
        require(quiz != title.contains("作业"));
        var kind = quiz ? RawItem.Kind.QUIZ : RawItem.Kind.ASSIGNMENT;
        Instant due = TeachingTime.deadline(row.time());
        require(quiz || !row.status().equals("已交卷") && !row.status().equals("未交卷"));
        var progress = switch (row.status()) {
            case "已完成", "已提交", "已交卷" -> RawItem.Progress.DONE;
            case "未提交", "未交卷" -> RawItem.Progress.OPEN;
            default -> RawItem.Progress.UNKNOWN;
        };
        // 目前列表无可靠平台编号。改期保留两份证据，不在此处自动合并。
        String summary = "提交截止时间（北京时间）" + TeachingTime.display(due);
        if ("已截止".equals(row.status())) summary += "，列表显示已截止，本人进度待确认";
        return new Entry(kind, title, summary, Optional.of(due), progress, due.toString());
    }
}
