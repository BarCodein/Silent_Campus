package org.quietcampus.core;

import org.quietcampus.domain.RawItem;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

import static org.quietcampus.core.Deadline.Issue;

/** 只认截止提示附近的时刻。相对日期以实际发送时间为锚，禁止用采集时刻替代。 */
public final class DeadlineParser {
    private static final String NUMBER = "[0-9]{1,2}|[零〇一二两三四五六七八九十]{1,3}";
    private static final String DATE = "(?:[0-9]{4}[年./-])?[0-9]{1,2}[月./-][0-9]{1,2}[日号]?"
            + "|今天|今日|今晚|明天|明日|明晚|后天|后日|(?:本|这|下)?(?:周|星期)[一二三四五六日天]";
    private static final String PERIOD = "凌晨|早上|上午|中午|下午|傍晚|晚上";
    private static final String TIME = "(?:" + PERIOD + ")?\\s{0,6}(?:" + NUMBER + ")"
            + "(?::[0-9]{1,2}(?::[0-9]{1,2})?|[点时](?:半|一刻|三刻|(?:" + NUMBER + ")分?)?)";
    private static final Pattern STAMP = Pattern.compile("(?<![0-9])(?:(" + DATE + ")(?:[ T]*(" + TIME
            + "))?|(" + TIME + "))(Z|[+-][0-9]{2}:[0-9]{2})?(?![0-9])");
    private static final Pattern DURATION = Pattern.compile("(?<![0-9])(" + NUMBER + ")(分钟|小时)(?:之)?内");
    private static final Pattern PREFIX = Pattern.compile(
            "(?:截止|截至|最晚|最迟|不晚于|限时|交至|到期|延至|延期至|延长至|DDL|DEADLINE)"
                    + "(?:提交|日期|时间|时刻)?(?:(?:已|现)?(?:改到|改至|调整为|改为|更正为|提前至|推迟到|延至|延期至))?"
                    + "[\\s:为至到是于]*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PREVIOUS = Pattern.compile("(?:原|之前|此前|原先)(?:定)?(?:截止|截至)(?:时间|日期)?[:为至到\\s]*$");
    private static final Pattern REPLACED = Pattern.compile("^\\s*[,，、;；]?\\s*(?:现|已|现已)?(?:改到|改至|调整为|改为|更正为|提前至|推迟到|延至|延期至)");
    private static final Pattern OBSOLETE = Pattern.compile("^\\s*(?:已|时间|的时间)?(?:作废|取消|失效)");
    private static final Pattern SUFFIX = Pattern.compile("^\\s*(?:之?前|截止|到期|结束提交|交齐|收作业)");
    private static final Pattern ACTION = Pattern.compile("^\\s*(?:提交|交作业|交报告|完成|上交|填写|上传|报名|反馈|签到)");
    private static final Pattern DATE_PARTS = Pattern.compile("[年月./-]");
    private static final Pattern CLOCK = Pattern.compile("(" + PERIOD + ")?\\s*(" + NUMBER
            + ")(?::([0-9]{1,2})(?::([0-9]{1,2}))?|[点时](半|一刻|三刻|" + NUMBER + ")?分?)");

    private final ZoneId zone;

    public DeadlineParser(ZoneId zone) {
        this.zone = Objects.requireNonNull(zone);
    }

    public Deadline parse(RawItem item, MessageContext context) {
        var parsed = parse(item.title() + "\n" + item.body(), context.sentAt());
        if (item.dueAt().isEmpty()) {
            return parsed;
        }
        var candidates = new ArrayList<>(parsed.candidates());
        candidates.add(item.dueAt().orElseThrow());
        return new Deadline(candidates, parsed.issues());
    }

    public Deadline parse(String text, Optional<Instant> sentAt) {
        Objects.requireNonNull(sentAt);
        String input = Normalizer.normalize(text, Normalizer.Form.NFKC);
        var times = new ArrayList<Instant>();
        var issues = EnumSet.noneOf(Issue.class);
        var stamps = STAMP.matcher(input);
        while (stamps.find()) {
            String before = input.substring(Math.max(0, stamps.start() - 18), stamps.start());
            String after = input.substring(stamps.end(), Math.min(input.length(), stamps.end() + 14));
            if (OBSOLETE.matcher(after).find()
                    || PREVIOUS.matcher(before).find() && REPLACED.matcher(after).find()) continue;
            boolean explicit = PREFIX.matcher(before).find() || SUFFIX.matcher(after).find()
                    || REPLACED.matcher(before.substring(Math.max(0, before.lastIndexOf(',') + 1))).find()
                    && (before.contains("截止") || before.contains("截至"));
            if (!explicit && !ACTION.matcher(after).find()) {
                continue;
            }
            String date = stamps.group(1);
            String time = date == null ? stamps.group(3) : stamps.group(2);
            if (date == null || time == null) {
                issues.add(date == null ? Issue.MISSING_DATE : Issue.MISSING_TIME);
                continue;
            }
            try {
                var day = date(date, sentAt, issues);
                if (day.isEmpty()) {
                    continue;
                }
                var local = localTime(day.get(), date, time);
                if (stamps.group(4) != null) {
                    times.add(local.toInstant(ZoneOffset.of(stamps.group(4))));
                } else {
                    var offsets = zone.getRules().getValidOffsets(local);
                    if (offsets.size() != 1) {
                        issues.add(Issue.AMBIGUOUS_ZONE);
                    } else {
                        times.add(local.toInstant(offsets.getFirst()));
                    }
                }
            } catch (DateTimeException | NumberFormatException invalid) {
                issues.add(Issue.INVALID_DATE_TIME);
            }
        }
        var window = DURATION.matcher(input);
        while (window.find()) {
            String tail = input.substring(window.end(), Math.min(input.length(), window.end() + 14));
            if (!ACTION.matcher(tail).find()) {
                continue;
            }
            if (sentAt.isEmpty()) {
                issues.add(Issue.MISSING_SENT_AT);
                continue;
            }
            try {
                int count = number(window.group(1));
                if (count == 0) {
                    throw new DateTimeException("Empty deadline window");
                }
                Duration duration = window.group(2).equals("小时") ? Duration.ofHours(count) : Duration.ofMinutes(count);
                times.add(sentAt.get().plus(duration));
            } catch (DateTimeException | NumberFormatException invalid) {
                issues.add(Issue.INVALID_DATE_TIME);
            }
        }
        return new Deadline(times, issues);
    }

    private Optional<LocalDate> date(String date, Optional<Instant> sentAt, EnumSet<Issue> issues) {
        if (Character.isDigit(date.charAt(0))) {
            var fields = DATE_PARTS.split(date.replace("日", "").replace("号", ""));
            if (fields.length != 3) {
                issues.add(Issue.MISSING_YEAR);
                return Optional.empty();
            }
            return Optional.of(LocalDate.of(Integer.parseInt(fields[0]),
                    Integer.parseInt(fields[1]), Integer.parseInt(fields[2])));
        }
        if (sentAt.isEmpty()) {
            issues.add(Issue.MISSING_SENT_AT);
            return Optional.empty();
        }
        LocalDate anchor = sentAt.get().atZone(zone).toLocalDate();
        return Optional.of(switch (date.charAt(0)) {
            case '今' -> anchor;
            case '明' -> anchor.plusDays(1);
            case '后' -> anchor.plusDays(2);
            default -> {
                int day = "一二三四五六日天".indexOf(date.charAt(date.length() - 1)) + 1;
                DayOfWeek weekday = DayOfWeek.of(Math.min(7, day));
                if (date.startsWith("星期") || date.startsWith("周")) {
                    yield anchor.with(TemporalAdjusters.nextOrSame(weekday));
                }
                yield anchor.plusWeeks(date.startsWith("下") ? 1 : 0).with(weekday);
            }
        });
    }

    private static LocalDateTime localTime(LocalDate date, String day, String value) {
        var match = CLOCK.matcher(value.strip());
        if (!match.matches()) {
            throw new DateTimeException("Invalid clock");
        }
        String period = match.group(1);
        if (period == null && day.endsWith("晚")) {
            period = "晚上";
        }
        int hour = number(match.group(2));
        int minute = match.group(3) == null ? 0 : number(match.group(3));
        int second = match.group(4) == null ? 0 : number(match.group(4));
        if (match.group(5) != null) {
            minute = switch (match.group(5)) {
                case "半" -> 30;
                case "一刻" -> 15;
                case "三刻" -> 45;
                default -> number(match.group(5));
            };
        }
        if (period != null) {
            hour = switch (period) {
                case "下午", "晚上", "傍晚" -> hour < 12 ? hour + 12 : hour;
                case "中午" -> hour <= 2 ? hour + 12 : hour;
                case "凌晨" -> hour == 12 ? 0 : hour;
                default -> hour;
            };
        }
        if (hour == 24 && minute == 0 && second == 0) {
            return date.plusDays(1).atStartOfDay();
        }
        return date.atTime(LocalTime.of(hour, minute, second));
    }

    private static int number(String value) {
        if (Character.isDigit(value.charAt(0))) {
            return Integer.parseInt(value);
        }
        String word = value.replace('两', '二').replace('〇', '零');
        int ten = word.indexOf('十');
        if (ten < 0) {
            return digit(word);
        }
        int tens = ten == 0 ? 1 : digit(word.substring(0, ten));
        int ones = ten == word.length() - 1 ? 0 : digit(word.substring(ten + 1));
        return tens * 10 + ones;
    }

    private static int digit(String word) {
        int value = "零一二三四五六七八九".indexOf(word);
        if (word.length() != 1 || value < 0) {
            throw new NumberFormatException("Invalid Chinese numeral");
        }
        return value;
    }
}
