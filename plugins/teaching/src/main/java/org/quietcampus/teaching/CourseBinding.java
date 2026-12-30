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
        if (value == null || value.isBlank() || value.length() > 256 || value.codePoints().anyMatch(c ->
                Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                        || Character.getType(c) == Character.SURROGATE || Character.getType(c) == Character.LINE_SEPARATOR
                        || Character.getType(c) == Character.PARAGRAPH_SEPARATOR)) {
            throw new IllegalArgumentException("Invalid label");
        }
        return value.strip();
    }

    @Override
    public String toString() {
        return "CourseBinding[redacted]";
    }
}
