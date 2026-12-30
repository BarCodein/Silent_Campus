package org.quietcampus.dingtalk;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Resolved by a trusted host for a single account and conversation, not from message text.
 * For a direct conversation the peer's open ID and the returned conversation ID are distinct.
 */
public record DwsBinding(String organizationId, String userId, Kind kind,
                         String targetId, String conversationId) {
    public enum Kind { GROUP, DIRECT }

    public DwsBinding {
        Objects.requireNonNull(kind);
        for (var id : List.of(organizationId, userId, targetId, conversationId)) {
            if (id.length() > 1024 || id.isBlank() || id.startsWith("-") || id.contains(",")
                    || !StandardCharsets.UTF_8.newEncoder().canEncode(id)
                    || id.chars().anyMatch(c -> Character.isISOControl(c) || Character.isWhitespace(c))) {
                throw new IllegalArgumentException("Invalid scope identifier");
            }
        }
        if (organizationId.contains(":") || userId.contains(":")) {
            throw new IllegalArgumentException("Invalid profile");
        }
        if (kind == Kind.GROUP && !targetId.equals(conversationId)) {
            throw new IllegalArgumentException("Group binding must use its conversation id");
        }
    }

    /** Local equality guard, not proof of identity. The fields cannot contain the NUL separator. */
    String tag(boolean exactConversation) {
        try {
            // Keep regular dt2 cursors stable. A one-off conversation poll must never inherit
            // a page token from a peer-ID query, even when they currently resolve to the same chat.
            var namespace = exactConversation ? "dws-conversation-v1" : "dws-history-v1";
            var value = String.join("\0", namespace, organizationId, userId, kind.name(), targetId, conversationId);
            var bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("Missing standard digest", unavailable);
        }
    }

    @Override
    public String toString() {
        return "DwsBinding[kind=" + kind + "]";
    }
}
