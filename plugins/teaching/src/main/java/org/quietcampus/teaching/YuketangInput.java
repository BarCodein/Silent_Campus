package org.quietcampus.teaching;

import org.quietcampus.domain.RawItem;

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
        if ("正在上课".equals(status)) {
            var age = Duration.between(start.atZone(BEIJING).toInstant(), observed);
            if (age.isNegative() || age.compareTo(LIVE_WINDOW) >= 0 || !date.equals(today)) {
                status = "实时状态已过期";
            }
        }
        String summary = "课堂开始（北京时间）" + start.toString().replace('T', ' ') + "，日志状态为" + status;
        return new Entry(RawItem.Kind.LESSON, CourseBinding.label(row.title()), summary,
                Optional.empty(), RawItem.Progress.UNKNOWN, start.toString());
    }
}
