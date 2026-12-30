package org.quietcampus.dingtalk;

import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One bounded history read. The transport must bind the requested aliases to the actual
 * authorized account and conversation, and never return credentials or a raw response.
 */
@FunctionalInterface
public interface HistoryReader {
    Batch read(Query query) throws InputFailure, InterruptedException;

    /** A production reader must not be enabled by a catalog running in demonstration mode. */
    default boolean requiresLiveAccount() { return false; }

    /** Stable non-credential tag for the resolved remote identity, when the transport knows it. */
    default Optional<String> bindingTag(SourceKey source) throws InputFailure { return Optional.empty(); }

    record Query(SourceKey source, Instant fromInclusive, Instant untilExclusive,
                 Optional<String> pageToken) {
        @Override
        public String toString() {
            return "Query[continuation=" + pageToken.isPresent() + "]";
        }
    }

    /** The transport must distinguish a partial window from a complete, empty result. */
    enum Coverage { MORE, COMPLETE, PARTIAL }

    record Batch(SourceKey source, List<Message> messages, Coverage coverage, Optional<String> nextToken) {
        public Batch {
            messages = List.copyOf(messages);
        }

        @Override
        public String toString() {
            return "Batch[size=" + messages.size() + ", coverage=" + coverage + "]";
        }
    }

    enum Type { TEXT, IMAGE, FILE, INTERACTIVE_CARD, UNKNOWN }

    /**
     * A trusted reader may supply facts proven for this account and message. Empty means unknown,
     * including when a sender identifier belongs to a different namespace than the signed-in user.
     * senderAlias is an opaque local pseudonym, never a display name or platform identifier.
     */
    record Metadata(Instant createdAt, Optional<Boolean> sentByMe, Optional<Boolean> mentionedMe,
                    Optional<String> senderAlias) {
        public Metadata {
            Objects.requireNonNull(createdAt);
            Objects.requireNonNull(sentByMe);
            Objects.requireNonNull(mentionedMe);
            senderAlias.ifPresent(alias -> {
                if (!alias.matches("[A-Za-z0-9_-]{1,128}")) {
                    throw new IllegalArgumentException("Invalid sender alias");
                }
            });
        }

        public static Metadata unknown(Instant createdAt) {
            return new Metadata(createdAt, Optional.empty(), Optional.empty(), Optional.empty());
        }

        @Override public String toString() { return "Metadata[redacted]"; }
    }

    /** updatedAt is a source timestamp, never the local fetch time. */
    record Message(SourceKey source, String id, Instant createdAt, Optional<Instant> updatedAt,
                   Type type, String text, Metadata metadata) {
        public Message(SourceKey source, String id, Instant createdAt, Optional<Instant> updatedAt,
                       Type type, String text) {
            this(source, id, createdAt, updatedAt, type, text,
                    createdAt == null ? null : Metadata.unknown(createdAt));
        }

        @Override
        public String toString() {
            return "Message[type=" + type + "]";
        }
    }
}
