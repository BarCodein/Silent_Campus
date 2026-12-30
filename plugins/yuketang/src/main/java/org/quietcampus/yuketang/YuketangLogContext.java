package org.quietcampus.yuketang;

import java.time.DateTimeException;
import java.time.LocalTime;
import java.time.MonthDay;
import java.util.ArrayList;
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

    record Row(String key, String title) {
    }

    static List<Row> parse(String snapshot, List<String> titles) {
        if (snapshot == null || titles == null || titles.isEmpty()) {
            throw new IllegalStateException("Incomplete log context");
        }
        List<MatchResult> headings = HEADING.matcher(snapshot).results().toList();
        if (headings.size() != titles.size()) {
            throw new IllegalStateException("Incomplete log context");
        }
        List<Row> rows = new ArrayList<>();
        String day = null;
        for (int index = 0; index < headings.size(); index++) {
            MatchResult heading = headings.get(index);
            String title = titles.get(index);
            if (title == null || title.isBlank() || !heading.group().contains(title)) {
                throw new IllegalStateException("Incomplete log context");
            }
            int left = index == 0 ? 0 : headings.get(index - 1).end();
            int right = index + 1 == headings.size() ? snapshot.length() : headings.get(index + 1).start();
            String before = snapshot.substring(left, heading.start());
            List<MatchResult> dates = DAY.matcher(before).results().toList();
            List<MatchResult> clocks = CLOCK.matcher(before).results().toList();
            if (dates.size() == 1) {
                MatchResult date = dates.getFirst();
                try {
                    MonthDay monthDay = MonthDay.of(Integer.parseInt(date.group(1)),
                            Integer.parseInt(date.group(2)));
                    day = monthDay + "周" + date.group(3);
                } catch (DateTimeException invalid) {
                    throw new IllegalStateException("Incomplete log context");
                }
            } else if (!dates.isEmpty() || day == null) {
                throw new IllegalStateException("Incomplete log context");
            }
            if (clocks.size() != 1) {
                throw new IllegalStateException("Incomplete log context");
            }
            MatchResult clock = clocks.getFirst();
            if (!dates.isEmpty() && clock.start() < dates.getLast().end()) {
                throw new IllegalStateException("Incomplete log context");
            }
            LocalTime time;
            try {
                time = LocalTime.of(Integer.parseInt(clock.group(1)), Integer.parseInt(clock.group(2)));
            } catch (DateTimeException invalid) {
                throw new IllegalStateException("Incomplete log context");
            }
            String key = "logctx-" + YuketangLiveKeys.sha256(day + "|" + time + "|" + title);
            rows.add(new Row(key, title));
        }
        return List.copyOf(rows);
    }
}
