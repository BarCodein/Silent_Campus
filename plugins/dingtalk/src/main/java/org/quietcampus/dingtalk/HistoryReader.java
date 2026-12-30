package org.quietcampus.dingtalk;

import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.time.Instant;
import java.util.List;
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

    /** updatedAt is a source timestamp, never the local fetch time. */
    record Message(SourceKey source, String id, Instant createdAt, Optional<Instant> updatedAt,
                   Type type, String text) {
        @Override
        public String toString() {
            return "Message[type=" + type + "]";
        }
    }
}
