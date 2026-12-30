package org.quietcampus.teaching;

import org.quietcampus.domain.RawItem;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Locale;
import java.util.Optional;

public final class MoocInput extends TeachingInput {
    public static final String ID = "mooc";
    private static final DateTimeFormatter DEADLINE = DateTimeFormatter
            .ofPattern("uuuu/MM/dd HH:mm", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);

    public MoocInput(CourseBinding binding, TeachingReader reader, Clock clock) {
        super(ID, binding, reader, clock);
    }

    @Override
    Entry parse(TeachingReader.Row row, Instant observed) {
        String title = CourseBinding.label(row.title());
        boolean quiz = title.contains("测验") || title.contains("测试");
        require(quiz != title.contains("作业"));
        var kind = quiz ? RawItem.Kind.QUIZ : RawItem.Kind.ASSIGNMENT;
        Instant due = LocalDateTime.parse(row.time(), DEADLINE).atZone(BEIJING).toInstant();
        var progress = switch (row.status()) {
            case "已完成", "已提交" -> RawItem.Progress.DONE;
            case "未提交" -> RawItem.Progress.OPEN;
            default -> RawItem.Progress.UNKNOWN;
        };
        // 目前列表无可靠平台编号。改期保留两份证据，不在此处自动合并。
        return new Entry(kind, title, "提交截止时间（北京时间）" + row.time(),
                Optional.of(due), progress, due.toString());
    }
}
