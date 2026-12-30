package org.quietcampus.yuketang;

import org.quietcampus.domain.SourceKey;

import java.util.Objects;

/**
 * Binds one host-visible source alias to one deployment, account and class.
 * The synthetic wire protocol uses the platform-side identifiers in this binding;
 * they are aliases and must never carry login material.
 */
public record SourceBinding(SourceKey source, String deployment, String account, String classId) {
    public SourceBinding {
        Objects.requireNonNull(source);
        if (!YuketangPlugin.ID.equals(source.pluginId())) {
            throw new IllegalArgumentException("Unsupported plugin id");
        }
        Identifiers.require(deployment, "deployment");
        Identifiers.require(account, "account");
        Identifiers.require(classId, "class id");
    }

    LessonIdentity lesson(String lessonId) {
        return new LessonIdentity(deployment, account, classId, lessonId);
    }

    boolean covers(LessonIdentity identity) {
        return deployment.equals(identity.deployment())
                && account.equals(identity.account())
                && classId.equals(identity.classId());
    }

    @Override
    public String toString() {
        return "SourceBinding[redacted]";
    }
}
