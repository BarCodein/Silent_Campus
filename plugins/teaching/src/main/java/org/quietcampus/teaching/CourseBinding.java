package org.quietcampus.teaching;

import org.quietcampus.domain.SourceKey;

import java.util.Objects;

/** 仅在本机配置。scope 是本地别名，group 是页面上的期次或班级。 */
public record CourseBinding(SourceKey source, String accountLabel, String course, String group) {
    public CourseBinding {
        Objects.requireNonNull(source);
        accountLabel = label(accountLabel);
        course = label(course);
        group = label(group);
        if (course.equals(group) || accountLabel.equals(course) || accountLabel.equals(group)) {
            throw new IllegalArgumentException("Ambiguous binding");
        }
    }

    static String label(String value) {
        if (value == null || value.isBlank() || value.length() > 256 || value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid label");
        }
        return value.strip();
    }

    @Override
    public String toString() {
        return "CourseBinding[redacted]";
    }
}
