package org.quietcampus.teaching;

import org.quietcampus.domain.RawItem;
import org.quietcampus.teaching.TeachingBatch.Entry;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.MonthDay;
import java.util.Optional;
import java.util.regex.Pattern;

public final class YuketangInput extends TeachingInput {
    public static final String ID = "yuketang";
    private static final Pattern SLOT = Pattern.compile(
            "(\\d{1,2})-(\\d{1,2}) 周([一二三四五六日天]) (\\d{2}:\\d{2})");
    private static final Duration LIVE_WINDOW = Duration.ofHours(3);
    private static final String START = "课堂开始（北京时间）";
    private static final String STATUS = "，日志状态为";
    private static final String LIVE = "正在上课";

    public YuketangInput(CourseBinding binding, TeachingReader reader, Clock clock) {
        super(ID, binding, reader, clock);
    }

    @Override
    Entry parse(TeachingReader.Row row, Instant observed) {
        var match = SLOT.matcher(row.time());
        require(match.matches());
        var monthDay = MonthDay.of(Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)));
        LocalDate today = observed.atZone(BEIJING).toLocalDate();
        int year = today.getYear() - (monthDay.isAfter(MonthDay.from(today)) ? 1 : 0);
        require(monthDay.isValidYear(year));
        var date = monthDay.atYear(year);
        require("一二三四五六日".charAt(date.getDayOfWeek().getValue() - 1)
                == match.group(3).replace('天', '日').charAt(0));
        var start = date.atTime(LocalTime.parse(match.group(4)));
        String status = switch (row.status()) {
            case "已签到", "未签到", "缺勤", "迟到", "早退", "请假", "正在上课" -> row.status();
            default -> "未知";
        };
        // 旧日志保留课程发生时间，但过时的实时标签不能在补拉后再次触发开课提醒。
        if (LIVE.equals(status)) {
            var began = start.atZone(BEIJING).toInstant();
            if (observed.isBefore(began) || !observed.isBefore(windowEnd(began))) status = "实时状态已过期";
        }
        String summary = START + start.toString().replace('T', ' ') + STATUS + status;
        return new Entry(RawItem.Kind.LESSON, CourseBinding.label(row.title()), summary,
                Optional.empty(), RawItem.Progress.UNKNOWN, start.toString());
    }

    static Instant windowEnd(Instant began) {
        var midnight = began.atZone(BEIJING).toLocalDate().plusDays(1).atStartOfDay(BEIJING).toInstant();
        var until = began.plus(LIVE_WINDOW);
        return midnight.isBefore(until) ? midnight : until;
    }

    // 仅识别当前适配器生成的独立状态字段，不对标题或任意正文做关键词搜索。
    static Optional<Instant> liveStart(RawItem item) {
        if (!ID.equals(item.key().source().pluginId()) || item.kind() != RawItem.Kind.LESSON
                || !item.body().startsWith(START) || !item.body().endsWith(STATUS + LIVE)) return Optional.empty();
        String stamp = item.body().substring(START.length(), item.body().length() - STATUS.length() - LIVE.length());
        return Optional.of(TeachingTime.deadline(stamp));
    }
}
