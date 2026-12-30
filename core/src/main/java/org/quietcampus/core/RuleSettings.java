package org.quietcampus.core;

import java.text.Normalizer;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** 自定义词按字面包含匹配，不接受脚本或正则。可委托仅为候选。 */
public record RuleSettings(Duration urgentWindow, Duration checkInLifetime,
                           boolean urgentPrivate, boolean urgentMention, boolean urgentImportant,
                           Set<String> urgentKeywords, Set<String> actionKeywords,
                           Set<String> mutedKeywords, Set<String> delegateKeywords) {
    public RuleSettings {
        if (!urgentWindow.isPositive() || !checkInLifetime.isPositive()) {
            throw new IllegalArgumentException("Expected positive rule durations");
        }
        urgentKeywords = normalize(urgentKeywords);
        actionKeywords = normalize(actionKeywords);
        mutedKeywords = normalize(mutedKeywords);
        delegateKeywords = normalize(delegateKeywords);
    }

    public static RuleSettings defaults() {
        return new RuleSettings(Duration.ofHours(2), Duration.ofMinutes(30), true, true, true,
                Set.of("紧急", "立即", "马上", "速回", "尽快", "临时调课", "临时换教室"),
                Set.of(), Set.of(), Set.of("整理资料", "整理笔记", "汇总", "下载课件", "归档", "生成提纲"));
    }

    private static Set<String> normalize(Set<String> words) {
        return words.stream().map(word -> {
            var value = Normalizer.normalize(word, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
            if (value.isEmpty()) {
                throw new IllegalArgumentException("Empty rule keyword");
            }
            return value;
        }).collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public String toString() {
        return "RuleSettings[redacted]";
    }
}
