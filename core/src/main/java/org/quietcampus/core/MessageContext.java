package org.quietcampus.core;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** 由已授权适配器或用户配置提供。标识须为跨来源已核实的本机映射，不能从正文猜测。 */
public record MessageContext(boolean privateChat, boolean mentioned, boolean teacher, boolean importantContact,
                             Optional<String> courseId, Optional<Instant> sentAt, Optional<String> trustedTaskId) {
    public MessageContext {
        courseId = identifier(courseId);
        Objects.requireNonNull(sentAt);
        trustedTaskId = identifier(trustedTaskId);
    }

    public static MessageContext empty() {
        return new MessageContext(false, false, false, false,
                Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static Optional<String> identifier(Optional<String> value) {
        return value.map(id -> {
            if (id.isBlank()) {
                throw new IllegalArgumentException("Empty context identifier");
            }
            return id;
        });
    }

    @Override
    public String toString() {
        return "MessageContext[redacted]";
    }
}
