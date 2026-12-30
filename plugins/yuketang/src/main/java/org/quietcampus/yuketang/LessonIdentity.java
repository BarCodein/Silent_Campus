package org.quietcampus.yuketang;

/** Metadata-only lesson identity. No learner name, token or page content belongs here. */
public record LessonIdentity(String deployment, String account, String classId, String lessonId) {
    public LessonIdentity {
        Identifiers.require(deployment, "deployment");
        Identifiers.require(account, "account");
        Identifiers.require(classId, "class id");
        Identifiers.require(lessonId, "lesson id");
    }

    @Override
    public String toString() {
        return "LessonIdentity[redacted]";
    }
}
