package org.quietcampus.yuketang;

import java.time.DateTimeException;
import java.time.LocalTime;
import java.time.MonthDay;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

/**
 * Derives stable keys for heading-based classroom log rows from the bounded panel's
 * accessibility tree. The visible date/time/title context is hashed; no page text or
 * personal value is retained or exposed.
 */
final class YuketangLogContext {
    private static final Pattern HEADING = Pattern.compile(
            "(?m)^\\s*- heading [^\\r\\n]*\\[level=2\\][^\\r\\n]*$");
    private static final Pattern DAY = Pattern.compile(
            "(?<!\\d)(\\d{1,2})-(\\d{1,2})\\s*周([一二三四五六日天])");
    private static final Pattern CLOCK = Pattern.compile(
            "(?<!\\d)([01]\\d|2[0-3]):([0-5]\\d)(?!\\d)");

    private YuketangLogContext() {
    }

    static void fillMissingKeys(String snapshot, List<YuketangLogRowView> rows) {
        List<MatchResult> headings = HEADING.matcher(snapshot).results().toList();
        if (headings.size() != rows.size()) {
            throw new IllegalStateException("Incomplete log context");
        }
        String day = null;
        for (int index = 0; index < headings.size(); index++) {
            MatchResult heading = headings.get(index);
            var row = rows.get(index);
            String title = row.title();
            if (!heading.group().contains(title)) {
                throw new IllegalStateException("Incomplete log context");
            }
            int left = index == 0 ? 0 : headings.get(index - 1).end();
            String before = snapshot.substring(left, heading.start());
            List<MatchResult> dates = DAY.matcher(before).results().toList();
            if (dates.size() == 1) {
                MatchResult date = dates.getFirst();
                try {
                    MonthDay monthDay = MonthDay.of(Integer.parseInt(date.group(1)),
                            Integer.parseInt(date.group(2)));
                    day = monthDay + "周" + date.group(3);
                } catch (DateTimeException invalid) {
                    day = null;
                }
            } else if (!dates.isEmpty()) {
                day = null;
            }
            if (!row.lessonKey().isEmpty()) {
                continue;
            }
            List<MatchResult> clocks = CLOCK.matcher(before).results().toList();
            if (day == null || clocks.size() != 1
                    || !dates.isEmpty() && clocks.getFirst().start() < dates.getFirst().end()) {
                throw new IllegalStateException("Incomplete log context");
            }
            LocalTime time = LocalTime.parse(clocks.getFirst().group());
            String key = "logctx-" + YuketangLiveKeys.sha256(day + "|" + time + "|" + title);
            rows.set(index, new YuketangLogRowView(key, row.revision(), title, row.body()));
        }
    }
}
