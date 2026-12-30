package org.quietcampus.desktop;

import org.quietcampus.core.MessageDecision;

import java.util.Objects;

/** 只含可信分类和本地规则的最终投递决定，不传入联系人身份。 */
public record MessageFlags(boolean privateChat, boolean mentioned, boolean importantContact,
                           MessageDecision.Delivery delivery, CardHint card, boolean conversationRule,
                           java.util.Optional<java.time.Instant> sentAt) {
    public MessageFlags(boolean privateChat, boolean mentioned, boolean importantContact,
                        MessageDecision.Delivery delivery, CardHint card) {
        this(privateChat, mentioned, importantContact, delivery, card, false, java.util.Optional.empty());
    }
    /** A display hint only. It never establishes an active session or a personal result. */
    public enum CardHint { NONE, ATTENDANCE_SUMMARY, MEMBER_RECEIPT }

    public MessageFlags(boolean privateChat, boolean mentioned, boolean importantContact,
                        MessageDecision.Delivery delivery) {
        this(privateChat, mentioned, importantContact, delivery, CardHint.NONE);
    }

    public MessageFlags {
        Objects.requireNonNull(delivery);
        Objects.requireNonNull(sentAt);
        Objects.requireNonNull(card);
        if (privateChat && card != CardHint.NONE) throw new IllegalArgumentException("Group card in direct chat");
    }

    @Override
    public String toString() { return "MessageFlags[redacted]"; }
}
