package org.quietcampus.dingtalk;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.dingtalk.HistoryReader.*;

class DingTalkInputTest {
    private static final Instant NOW = Instant.parse("2026-01-04T12:00:00Z");
    private static final SourceKey A = new SourceKey("dingtalk", "演示:账号", "group-a");
    private static final SourceKey B = new SourceKey("dingtalk", "演示:账号", "group-b");
    private static final Optional<String> START = Optional.empty();

    private static DingTalkInput input(HistoryReader reader, Instant time) {
        return new DingTalkInput(reader, Set.of(A, B), Clock.fixed(time, ZoneOffset.UTC), CampusPlugin.Origin.DEMO);
    }

    private static Message message(String id, Instant time, String body) {
        return new Message(A, id, time, Optional.empty(), Type.TEXT, body);
    }

    private static Batch complete(Message... messages) {
        return new Batch(A, List.of(messages), Coverage.COMPLETE, Optional.empty());
    }

    @Test
    void interveningNewerVersionCannotHideContradictoryCopies() {
        var one = message("A", NOW.minusSeconds(20), "原始");
        var two = message("A", NOW.minusSeconds(10), "新版本");
        var collision = message("A", one.createdAt(), "冲突");
        var plugin = input(query -> complete(one, two, collision), NOW);
        assertEquals(InputFailure.Reason.INVALID_DATA, assertThrows(InputFailure.class,
                () -> plugin.pull(A, START)).reason());
    }

    @Test
    void unsafeOrLossyTokensNeverBecomeACheckpoint() {
        for (var token : List.of("abc\nxyz", "a\u0000", "\uD800", "例".repeat(1500))) {
            var plugin = input(query -> new Batch(A, List.of(), Coverage.MORE, Optional.of(token)), NOW);
            assertEquals(InputFailure.Reason.INVALID_DATA, assertThrows(InputFailure.class,
                    () -> plugin.pull(A, START)).reason());
        }
    }

    @Test
    void emptyShortPageStillContinuesInSameWindowAfterRestart() throws Exception {
        var queries = new ArrayList<Query>();
        HistoryReader fake = q -> {
            queries.add(q);
            return q.pageToken().isEmpty()
                    ? new Batch(A, List.of(), Coverage.MORE, Optional.of("a:/+样例=="))
                    : complete(message("1", NOW.minusSeconds(1), "合成正文"));
        };
        var first = input(fake, NOW).pull(A, START);
        assertTrue(first.items().isEmpty());
        assertTrue(first.hasMore());
        var last = input(fake, NOW.plusSeconds(30)).pull(A, first.nextCursor());
        assertFalse(last.hasMore());
        assertEquals(1, last.items().size());
        assertEquals(queries.getFirst().fromInclusive(), queries.getLast().fromInclusive());
        assertEquals(NOW, queries.getLast().untilExclusive());
        assertEquals("a:/+样例==", queries.getLast().pageToken().orElseThrow());
        assertFalse(queries.getLast().toString().contains("样例"));
        assertFalse(last.toString().contains("正文"));
    }

    @Test
    void longShutdownUsesContiguousWindowsAndAConstantHorizon() throws Exception {
        var queries = new ArrayList<Query>();
        HistoryReader fake = q -> { queries.add(q); return complete(); };
        var cursor = input(fake, NOW).pull(A, START).nextCursor();
        Instant wake = NOW.plus(Duration.ofHours(60));
        for (int i = 0; i < 3; i++) {
            var page = input(fake, wake.plusSeconds(i)).pull(A, cursor);
            assertEquals(i < 2, page.hasMore());
            cursor = page.nextCursor();
        }
        assertEquals(NOW.minus(Duration.ofMinutes(10)), queries.get(1).fromInclusive());
        assertEquals(wake, queries.getLast().untilExclusive());
        for (int i = 2; i < queries.size(); i++) {
            assertEquals(queries.get(i - 1).untilExclusive(), queries.get(i).fromInclusive());
        }
        for (var q : queries) {
            assertTrue(Duration.between(q.fromInclusive(), q.untilExclusive()).compareTo(Duration.ofDays(1)) <= 0);
        }
    }

    @Test
    void removesIdenticalCopiesButKeepsEachDistinctRevisionForTheStore() throws Exception {
        var old = message("x", NOW.minusSeconds(50), "旧");
        var edited = new Message(A, "x", old.createdAt(), Optional.of(NOW.minusSeconds(2)),
                Type.INTERACTIVE_CARD, "chatCheckin 示例");
        var distinct = message("X", NOW.minusSeconds(50), "其他");
        var page = input(q -> complete(old, edited, old, edited, distinct), NOW).pull(A, START);
        assertEquals(List.of(old.text(), edited.text(), distinct.text()),
                page.items().stream().map(RawItem::body).toList());
        assertEquals(2L, page.items().stream().map(RawItem::key).distinct().count());
        assertEquals(old.createdAt().toEpochMilli(), page.items().getFirst().revision());
        var update = page.items().get(1);
        assertEquals(RawItem.Kind.MESSAGE, update.kind());
        assertEquals(RawItem.Progress.UNKNOWN, update.progress());
        assertEquals(edited.updatedAt().orElseThrow().toEpochMilli(), update.revision());
        assertEquals(NOW, update.observedAt());
        assertFalse(edited.toString().contains("chatCheckin"));
    }

    @Test
    void corruptOrForeignCursorNeverReachesTransport() throws Exception {
        var saved = input(q -> complete(), NOW).pull(A, START).nextCursor();
        var calls = new AtomicInteger();
        var adapter = input(q -> { calls.incrementAndGet(); return complete(); }, NOW);
        assertThrows(InputFailure.class, () -> adapter.pull(B, saved));
        var outside = new SourceKey("dingtalk", "another", "group-a");
        assertThrows(InputFailure.class, () -> adapter.pull(outside, START));
        for (var cursor : List.of("bad", saved.orElseThrow() + "1", "x".repeat(20000))) {
            assertThrows(InputFailure.class, () -> adapter.pull(A, Optional.of(cursor)));
        }
        assertEquals(0, calls.get());
    }

    @Test
    void rejectsPartialOrContradictoryPagination() throws Exception {
        for (var batch : List.of(
                new Batch(A, List.of(), Coverage.MORE, Optional.empty()),
                new Batch(A, List.of(), Coverage.MORE, Optional.of(" ")),
                new Batch(A, List.of(), Coverage.PARTIAL, Optional.empty()),
                new Batch(A, List.of(), Coverage.COMPLETE, Optional.of("extra")),
                new Batch(B, List.of(), Coverage.COMPLETE, Optional.empty()))) {
            var error = assertThrows(InputFailure.class, () -> input(q -> batch, NOW).pull(A, START));
            assertEquals(InputFailure.Reason.INVALID_DATA, error.reason());
        }
        var stuck = input(q -> new Batch(A, List.of(), Coverage.MORE, Optional.of("same")), NOW);
        var cursor = stuck.pull(A, START).nextCursor();
        assertThrows(InputFailure.class, () -> stuck.pull(A, cursor));
    }

    @Test
    void rejectsCrossScopeAndAmbiguousRevisions() {
        var old = message("x", NOW.minusSeconds(1), "old");
        var foreign = new Message(B, "x", old.createdAt(), Optional.empty(), Type.IMAGE, "");
        for (var bad : List.of(foreign, message("x", old.createdAt(), "changed"),
                message(" ", old.createdAt(), "missing id"),
                message("x", NOW.minus(Duration.ofDays(2)), "outside window"),
                message("y", NOW, "exclusive end"))) {
            assertThrows(InputFailure.class, () -> input(q -> complete(old, bad), NOW).pull(A, START));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"LOGIN_REQUIRED", "UNAVAILABLE", "INVALID_DATA"})
    void propagatesFailureCategory(String category) {
        var reason = InputFailure.Reason.valueOf(category);
        var plugin = input(q -> { throw new InputFailure(reason); }, NOW);
        assertEquals(reason, assertThrows(InputFailure.class, () -> plugin.pull(A, START)).reason());
    }

    @Test
    void cancellationDoesNotPublishPartialResults() {
        var plugin = input(q -> {
            Thread.currentThread().interrupt();
            return complete();
        }, NOW);
        assertThrows(InterruptedException.class, () -> plugin.pull(A, START));
    }

    @Test
    void wrappedLiveReaderCannotStageOversizedPagesEvenWithDuplicateMessages() {
        var row = message("one", NOW.minusSeconds(1), "duplicate");
        var calls = new AtomicInteger();
        var reader = (HistoryReader) query -> new Batch(A, java.util.Collections.nCopies(51, row),
                Coverage.COMPLETE, Optional.empty());
        var live = new DingTalkInput(reader, Set.of(A), Clock.fixed(NOW, ZoneOffset.UTC),
                CampusPlugin.Origin.LIVE, NOW.minusSeconds(60), (key, revision, data) -> calls.incrementAndGet());
        assertEquals(InputFailure.Reason.INVALID_DATA, assertThrows(InputFailure.class,
                () -> live.pull(A, START)).reason());
        assertEquals(0, calls.get());
    }
}
