package org.quietcampus.desktop;

import org.quietcampus.core.MessageDecision;

import java.util.Objects;

/** 只含可信分类和本地规则的最终投递决定，不传入联系人身份。 */
public record MessageFlags(boolean privateChat, boolean mentioned, boolean importantContact,
                           MessageDecision.Delivery delivery) {
    public MessageFlags {
        Objects.requireNonNull(delivery);
    }

    @Override
    public String toString() { return "MessageFlags[redacted]"; }
}
