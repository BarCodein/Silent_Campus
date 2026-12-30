package org.quietcampus.desktop;

import java.util.Objects;

/** 用户保存的来源级本地标记。显示名不参与范围匹配，空值恢复原名。 */
public record SourcePreferences(String displayName, boolean importantContact, boolean teacher) {
    public SourcePreferences {
        displayName = Objects.requireNonNull(displayName).strip();
        if (displayName.length() > 128 || displayName.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Single line label required");
        }
    }

    public static SourcePreferences defaults() { return new SourcePreferences("", false, false); }

    @Override
    public String toString() { return "SourcePreferences[redacted]"; }
}
