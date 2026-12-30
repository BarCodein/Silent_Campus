package org.quietcampus.desktop;

import java.util.List;

/** 宿主保存和应用规则。空关键词列表表示不追加自定义规则。 */
public record WorkspaceSettings(boolean remindersEnabled, boolean hideTitles, boolean closeToTray,
                                int snoozeMinutes, List<String> urgentKeywords, List<String> mutedKeywords,
                                boolean urgentPrivate, boolean urgentMention, boolean urgentImportant,
                                boolean collectUsage) {
    public WorkspaceSettings(boolean remindersEnabled, boolean hideTitles, boolean closeToTray,
                             int snoozeMinutes, List<String> urgentKeywords, List<String> mutedKeywords,
                             boolean urgentPrivate, boolean urgentMention, boolean urgentImportant) {
        this(remindersEnabled, hideTitles, closeToTray, snoozeMinutes, urgentKeywords, mutedKeywords,
                urgentPrivate, urgentMention, urgentImportant, false);
    }

    public WorkspaceSettings(boolean remindersEnabled, boolean hideTitles, boolean closeToTray,
                             int snoozeMinutes, List<String> urgentKeywords) {
        this(remindersEnabled, hideTitles, closeToTray, snoozeMinutes, urgentKeywords, List.of(), true, true, true);
    }

    public WorkspaceSettings {
        if (snoozeMinutes < 1 || snoozeMinutes > 1440) {
            throw new IllegalArgumentException("Invalid snooze duration");
        }
        urgentKeywords = keywords(urgentKeywords);
        mutedKeywords = keywords(mutedKeywords);
    }

    private static List<String> keywords(List<String> words) {
        var values = words.stream().map(String::strip).filter(s -> !s.isEmpty()).distinct().toList();
        if (values.stream().anyMatch(s -> s.contains("\r") || s.contains("\n"))) {
            throw new IllegalArgumentException("Expected one keyword per line");
        }
        return values;
    }

    public static WorkspaceSettings defaults() {
        return new WorkspaceSettings(true, true, false, 10, List.of());
    }

    @Override
    public String toString() {
        return "WorkspaceSettings[keywords=" + urgentKeywords.size() + "]";
    }
}
