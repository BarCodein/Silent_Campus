package org.quietcampus.dingtalk;

import org.quietcampus.domain.RawItem;

import java.util.regex.Pattern;

/**
 * Local display hints for already-authorized group history. A card can be old, edited, forwarded
 * or written by someone else. No result proves a task, a deadline or the viewer's attendance.
 */
public enum AttendanceCard {
    GROUP_SUMMARY_CANDIDATE,
    MEMBER_RECEIPT_CANDIDATE,
    UNCLASSIFIED;

    private static final Pattern LINK = Pattern.compile(
            "\\b[a-zA-Z][a-zA-Z0-9+.-]{0,31}://[^\\s<>\"'()\\[\\]，。；、]+");
    private static final Pattern ATTENDANCE = Pattern.compile("(?i)/attendance(?:[/#?&]|$)");
    private static final Pattern ROUTE = Pattern.compile(
            "(?<![a-zA-Z0-9_])(chatCheckin|chatDistribution|chatLike)(?![a-zA-Z0-9_])");
    private static final String LABEL = "(已签到?|未签到?|\\bnot\\h{1,4}checked[ -]in\\b|\\bchecked[ -]in\\b)";
    private static final Pattern TOTAL = Pattern.compile("(?i)" + LABEL + "[\\h:：]{0,8}[0-9]{1,7}(?![0-9:：])"
            + "|(?<![0-9:：])[0-9]{1,7}\\h{0,4}(?:人|members?)\\h{0,4}" + LABEL);
    private static final Pattern CHECK_IN = Pattern.compile("(?i)\\bcheck[ -]?in\\b");
    private static final Pattern TIME = Pattern.compile("(?i)\\btime\\b");
    private static final Pattern PLACE = Pattern.compile("(?i)\\b(?:location|place|address)\\b");
    private static final Pattern CLOCK = Pattern.compile("(?<!\\d)(?:[01]?\\d|2[0-3]):[0-5]\\d(?!\\d)");

    /** Supply the conversation kind from the host's binding for this exact source. */
    public static AttendanceCard classify(RawItem item, DwsBinding.Kind conversation) {
        // The adapter assigns this fixed title from messageType. Do not retitle persisted
        // records: the store correctly rejects a changed title at the same source revision.
        if (conversation != DwsBinding.Kind.GROUP || !DingTalkInput.ID.equals(item.key().source().pluginId())
                || item.kind() != RawItem.Kind.MESSAGE || !DingTalkInput.CARD_TITLE.equals(item.title())) {
            return UNCLASSIFIED;
        }
        boolean entry = false;
        boolean results = false;
        boolean like = false;
        var links = LINK.matcher(item.body());
        while (links.find()) {
            // Examine marker text only. Do not follow links or return URLs or location data.
            var link = links.group();
            int path = link.indexOf('/', link.indexOf("://") + 3);
            if (path < 0 || !ATTENDANCE.matcher(link).region(path, link.length()).find()) continue;
            var routes = ROUTE.matcher(link).region(path, link.length());
            if (!routes.find()) continue;
            String route = routes.group();
            if (routes.find()) return UNCLASSIFIED;
            switch (route) {
                case "chatCheckin" -> entry = true;
                case "chatDistribution" -> results = true;
                case "chatLike" -> like = true;
            }
        }
        if (entry && results && !like && hasBothTotals(links.replaceAll(" "))) {
            return GROUP_SUMMARY_CANDIDATE;
        }
        if (like && !entry && !results && hasReceiptLabels(links.replaceAll(" "))) {
            return MEMBER_RECEIPT_CANDIDATE;
        }
        return UNCLASSIFIED;
    }

    private static boolean hasBothTotals(String text) {
        var totals = TOTAL.matcher(text);
        boolean checked = false;
        boolean missing = false;
        while (totals.find()) {
            String label = totals.group(1) != null ? totals.group(1) : totals.group(2);
            if (label.startsWith("未") || label.regionMatches(true, 0, "not", 0, 3)) missing = true;
            else checked = true;
        }
        return checked && missing;
    }

    private static boolean hasReceiptLabels(String text) {
        return text.contains("签到时间") && text.contains("签到地点")
                || CHECK_IN.matcher(text).find() && TIME.matcher(text).find() && PLACE.matcher(text).find()
                || (text.contains("체크인") || text.contains("출석"))
                    && text.contains("시간") && CLOCK.matcher(text).find();
    }
}
