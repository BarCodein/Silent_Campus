package org.quietcampus.mooc;

import org.quietcampus.api.InputFailure;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Optional;
import java.util.regex.Pattern;

import static org.quietcampus.mooc.MoocConnector.require;

/** Only an explicit, complete interval can stand in for a missing term number. */
final class MoocTerm {
    private static final String DATE = "20[0-9]{2}(?:年[0-9]{1,2}月[0-9]{1,2}日"
            + "|-[0-9]{1,2}-[0-9]{1,2}|/[0-9]{1,2}/[0-9]{1,2}|\\.[0-9]{1,2}\\.[0-9]{1,2})";
    private static final Pattern RANGE = Pattern.compile("^(?:(?:开课时间|学期时间|课程时间|起止日期)\\s*[：:]?\\s*)?"
            + "(" + DATE + ")\\s*(?:至|到|[-~—–～])\\s*(" + DATE + ")$");
    private static final Pattern END = Pattern.compile(DATE);
    private static final Pattern END_STATUS = Pattern.compile("(?:" + DATE + ")\\s*学期结束");

    private MoocTerm() {}

    // The panel's status shows an end date. It can contradict an interval, never supply one.
    static Optional<LocalDate> displayedEnd(String status, boolean panel, String term, Clock clock) throws InputFailure {
        LocalDate value = null;
        for (String field : status.lines().toList()) {
            // Only the panel's status or a standalone labelled end date can be compared.
            if (!panel && !END_STATUS.matcher(field).matches()) continue;
            var end = END.matcher(field);
            if (!end.find()) continue;
            require(value == null);
            value = date(end.group());
            require(!end.find() && !value.isBefore(LocalDate.now(clock)));
            if (term.contains(" 至 ")) require(term.endsWith(" 至 " + value));
        }
        return Optional.ofNullable(value);
    }

    static String interval(String text, Clock clock) throws InputFailure {
        String result = "";
        for (String line : text.lines().toList()) {
            var match = RANGE.matcher(line.strip());
            if (!match.matches()) continue;
            require(result.isEmpty());
            LocalDate start = date(match.group(1));
            LocalDate end = date(match.group(2));
            LocalDate now = LocalDate.now(clock);
            require(start.isBefore(end) && !now.isBefore(start) && !now.isAfter(end));
            result = start + " 至 " + end;
        }
        return result;
    }

    private static LocalDate date(String text) throws InputFailure {
        String[] fields = text.split("[年/月日.\\-]");
        try {
            return LocalDate.of(Integer.parseInt(fields[0]), Integer.parseInt(fields[1]), Integer.parseInt(fields[2]));
        } catch (DateTimeException invalid) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
    }
}
