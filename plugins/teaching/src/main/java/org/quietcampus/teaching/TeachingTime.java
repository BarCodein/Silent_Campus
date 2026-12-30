package org.quietcampus.teaching;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;

import static org.quietcampus.teaching.TeachingInput.BEIJING;
import static org.quietcampus.teaching.TeachingInput.require;

/** 只处理有明确年份的北京时间。日期与完整时刻由调用方分开使用。 */
final class TeachingTime {
    private static final Pattern DATE = Pattern.compile(
            "(\\d{4})(?:([-/])(\\d{1,2})\\2(\\d{1,2})|年(\\d{1,2})月(\\d{1,2})日)");
    private static final Pattern DATE_TIME = Pattern.compile(
            "(\\S+)\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?:\\s*[(（]北京时间[)）])?");
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("uuuu/MM/dd HH:mm", Locale.ROOT);

    private TeachingTime() {}

    static LocalDate date(String value) {
        var match = DATE.matcher(value);
        require(match.matches());
        int year = Integer.parseInt(match.group(1));
        require(year > 0);
        int month = match.group(2) == null ? 5 : 3;
        return LocalDate.of(year, Integer.parseInt(match.group(month)), Integer.parseInt(match.group(month + 1)));
    }

    static Instant deadline(String value) {
        var match = DATE_TIME.matcher(value.strip());
        require(match.matches());
        try {
            var time = LocalTime.of(Integer.parseInt(match.group(2)), Integer.parseInt(match.group(3)),
                    match.group(4) == null ? 0 : Integer.parseInt(match.group(4)));
            var stamp = LocalDateTime.of(date(match.group(1)), time);
            var offsets = BEIJING.getRules().getValidOffsets(stamp);
            require(offsets.size() == 1);
            return stamp.toInstant(offsets.getFirst());
        } catch (DateTimeException invalid) {
            throw new IllegalArgumentException("Invalid teaching deadline");
        }
    }

    static String display(Instant instant) {
        var local = instant.atZone(BEIJING);
        String stamp = DISPLAY.format(local);
        return local.getSecond() == 0 ? stamp : stamp + String.format(Locale.ROOT, ":%02d", local.getSecond());
    }
}
