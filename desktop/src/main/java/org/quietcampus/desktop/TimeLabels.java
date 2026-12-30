package org.quietcampus.desktop;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;

final class TimeLabels {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M 月 d 日   EEEE", Locale.CHINA);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.CHINA);
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("M 月 d 日  HH:mm", Locale.CHINA);
    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.CHINA);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA);

    private TimeLabels() {}

    static String day(ZonedDateTime now) {
        return DAY.format(now);
    }

    static String full(Instant value, ZoneId zone) {
        return DATE.format(value.atZone(zone));
    }

    static String collected(Instant value, ZonedDateTime now) {
        return "采集  " + shortTime(value, now);
    }

    static String shortTime(Instant value, ZonedDateTime now) {
        var local = value.atZone(now.getZone());
        if (local.toLocalDate().equals(now.toLocalDate())) {
            return TIME.format(local);
        }
        return (now.getYear() == local.getYear() ? MONTH_DAY : DATE).format(local);
    }

    static String due(Optional<Instant> due, ZonedDateTime now) {
        if (due.isEmpty()) {
            return "截止时间未知";
        }
        var local = due.get().atZone(now.getZone());
        if (local.toLocalDate().equals(now.toLocalDate())) {
            return "今天  " + TIME.format(local) + " 截止";
        }
        if (local.toLocalDate().equals(now.toLocalDate().plusDays(1))) {
            return "明天  " + TIME.format(local) + " 截止";
        }
        return (local.getYear() == now.getYear() ? SHORT_DATE : DATE).format(local) + " 截止";
    }
}
