package org.quietcampus.dingtalk;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.dingtalk.HistoryReader.*;

class MetadataDeliveryTest {
    private static final SourceKey A = new SourceKey("dingtalk", "a", "group");
    private static final SourceKey B = new SourceKey("dingtalk", "b", "group");
    private static final Instant NOW = Instant.parse("2026-11-01T10:00:00Z");
    private static final Instant SENT = NOW.minusSeconds(15);
    private static final Metadata MINE = new Metadata(SENT, Optional.of(true), Optional.of(false),
            Optional.of("local-alias"));
    private static final Metadata MENTION = new Metadata(SENT, Optional.of(false), Optional.of(true),
            Optional.of("local-other"));

    private record Seen(ItemKey key, long revision, Metadata metadata) {}

    private static Message message(SourceKey source, Metadata metadata) {
        return new Message(source, "same", SENT, Optional.empty(), Type.TEXT, "我 @本人", metadata);
    }

    private static DingTalkInput input(HistoryReader reader, DingTalkInput.MetadataSink sink) {
        return new DingTalkInput(reader, Set.of(A, B), Clock.fixed(NOW, ZoneOffset.UTC),
                CampusPlugin.Origin.DEMO, NOW.minusSeconds(120), sink);
    }

    private static Batch complete(Message... messages) {
        return new Batch(A, List.of(messages), Coverage.COMPLETE, Optional.empty());
    }

    @Test void metadataUsesOriginalTimeExactRevisionAndAccountScopedKey() throws Exception {
        var observed = new ArrayList<Seen>();
        var edited = new Message(A, "same", SENT, Optional.of(NOW.minusSeconds(2)), Type.TEXT, "编辑", MINE);
        var input = input(q -> q.source().equals(A) ? complete(message(A, MINE), edited, edited)
                : new Batch(B, List.of(message(B, MENTION)), Coverage.COMPLETE, Optional.empty()),
                (key, revision, metadata) -> observed.add(new Seen(key, revision, metadata)));
        var page = input.pull(A, Optional.empty());
        var other = input.pull(B, Optional.empty());
        assertEquals(2, page.items().size());
        assertEquals(List.of(new Seen(new ItemKey(A, "same"), SENT.toEpochMilli(), MINE),
                new Seen(new ItemKey(A, "same"), edited.updatedAt().orElseThrow().toEpochMilli(), MINE),
                new Seen(new ItemKey(B, "same"), SENT.toEpochMilli(), MENTION)), observed);
        assertEquals(other.items().getFirst().key(), observed.getLast().key());
        assertFalse(MINE.toString().contains("local-alias"));
        assertFalse(edited.toString().contains("编辑"));
        assertFalse(page.items().getFirst().body().contains("local-alias"));
        assertThrows(IllegalArgumentException.class, () -> new Metadata(SENT,
                Optional.empty(), Optional.empty(), Optional.of("name @other")));
    }

    @Test void oldConstructorAndUnconfirmedHistoryClaimsNeverInferAnIdentityFromText() throws Exception {
        var expected = Metadata.unknown(SENT);
        assertEquals(expected, new Message(A, "id", SENT, Optional.empty(), Type.TEXT, "@我").metadata());
        var binding = new DwsBinding("org", "user", DwsBinding.Kind.GROUP, "scope", "scope");
        String json = """
                {"conversationId":"scope","corpId":"org","accountUserId":"user",
                 "hasMore":false,"complete":true,
                 "messages":[{"messageId":"same","messageType":"text","text":"我 @本人",
                  "isSelf":true,"senderId":"user","mentionedMe":true,"senderType":"user",
                  "sender_open_dingtalk_id":"user","createTime":"%s"}]}
                """.formatted(SENT);
        var reader = new DwsHistoryReader(java.util.Map.of(A, binding), c -> new DwsHistoryReader.Reply(0, json));
        var observed = new ArrayList<Metadata>();
        input(reader, (key, rev, metadata) -> observed.add(metadata)).pull(A, Optional.empty());
        assertEquals(List.of(expected), observed);
    }

    @Test void wholePageIncludingContinuationMustBeValidBeforeTheFirstCallback() {
        var observed = new AtomicInteger();
        var valid = message(A, MINE);
        for (var bad : List.of(complete(valid, message(B, MENTION)), complete(valid, message(A, MENTION)),
                complete(valid, message(A, Metadata.unknown(NOW))), complete(valid, message(A, null)),
                new Batch(A, List.of(valid), Coverage.MORE, Optional.empty()),
                new Batch(A, List.of(valid), Coverage.PARTIAL, Optional.empty()),
                new Batch(B, List.of(valid), Coverage.COMPLETE, Optional.empty()))) {
            var input = input(q -> bad, (key, revision, metadata) -> observed.incrementAndGet());
            assertEquals(InputFailure.Reason.INVALID_DATA, assertThrows(InputFailure.class,
                    () -> input.pull(A, Optional.empty())).reason());
        }
        assertEquals(0, observed.get());
    }

    @Test void storageFailureOrInterruptionCannotReturnACheckpointAndRetryIsIdempotent() throws Exception {
        var seen = new java.util.HashSet<Seen>();
        var attempt = new AtomicInteger();
        var input = input(q -> complete(message(A, MINE)), (key, revision, metadata) -> {
            seen.add(new Seen(key, revision, metadata));
            switch (attempt.incrementAndGet()) {
                case 1 -> throw new IllegalStateException("private diagnostic");
                case 2 -> throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                case 3 -> Thread.currentThread().interrupt();
            }
        });
        var failed = assertThrows(InputFailure.class, () -> input.pull(A, Optional.empty()));
        assertEquals(InputFailure.Reason.UNAVAILABLE, failed.reason());
        assertNull(failed.getCause());
        assertFalse(failed.toString().contains("private"));
        assertEquals(InputFailure.Reason.INVALID_DATA, assertThrows(InputFailure.class,
                () -> input.pull(A, Optional.empty())).reason());
        assertThrows(InterruptedException.class, () -> input.pull(A, Optional.empty()));
        assertTrue(input.pull(A, Optional.empty()).nextCursor().isPresent());
        assertEquals(4, attempt.get());
        assertEquals(1, seen.size());
    }
}
