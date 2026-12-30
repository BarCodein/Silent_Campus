package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncService;
import org.quietcampus.dingtalk.DingTalkInput;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.SqliteInboxStore;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.dingtalk.HistoryReader.*;

/** Explicit assembly for offline testing. The sample app never activates a real transport. */
class DingTalkIntegrationTest {
    private static final SourceKey SOURCE = new SourceKey("dingtalk", "sample", "class");
    private static final Instant NOW = Instant.parse("2026-02-15T16:00:00Z");

    @TempDir Path dir;

    private SqliteInboxStore open() {
        return new SqliteInboxStore(dir.resolve("recovery.db"));
    }

    private SourceState sync(long seconds, HistoryReader transport) throws InterruptedException {
        var clock = Clock.fixed(NOW.plusSeconds(seconds), ZoneOffset.UTC);
        var plugin = new DingTalkInput(transport, Set.of(SOURCE), clock, CampusPlugin.Origin.DEMO);
        try (var catalog = new PluginCatalog(List.of(plugin))) {
            return new SyncService(catalog, open(), clock, CampusPlugin.Origin.DEMO).pullOnce(SOURCE);
        }
    }

    @Test
    void resumesFrozenPageAfterOutageAndReplaysLateUpdate() throws Exception {
        var message = new Message(SOURCE, "A", NOW.minusSeconds(60), Optional.empty(), Type.TEXT, "示例一");
        var earlier = new Message(SOURCE, "B", NOW.minusSeconds(65), Optional.empty(), Type.FILE, "");
        var first = sync(0, q -> new Batch(SOURCE, List.of(message), Coverage.MORE, Optional.of("sample-2")));
        assertEquals(SourceState.Status.MORE, first.status());

        var offline = sync(3, q -> { throw new InputFailure(InputFailure.Reason.UNAVAILABLE); });
        assertEquals(SourceState.Status.UNAVAILABLE, offline.status());
        assertEquals(first.cursor(), offline.cursor());
        assertEquals(first.lastSuccess(), offline.lastSuccess());
        assertEquals(1, open().items(SOURCE).size());

        var done = sync(8, q -> {
            assertEquals("sample-2", q.pageToken().orElseThrow());
            assertEquals(NOW, q.untilExclusive());
            return new Batch(SOURCE, List.of(message, earlier), Coverage.COMPLETE, Optional.empty());
        });
        assertEquals(SourceState.Status.CURRENT, done.status());
        assertEquals(2, open().items(SOURCE).size());

        var edited = new Message(SOURCE, "A", message.createdAt(), Optional.of(NOW.plusSeconds(9)),
                Type.TEXT, "修订");
        var replay = sync(10, q -> {
            assertTrue(q.pageToken().isEmpty());
            assertTrue(q.fromInclusive().isBefore(message.createdAt()));
            return new Batch(SOURCE, List.of(edited), Coverage.COMPLETE, Optional.empty());
        });
        assertEquals(4, replay.generation());
        sync(11, q -> new Batch(SOURCE, List.of(message), Coverage.COMPLETE, Optional.empty()));
        var saved = open().items(SOURCE);
        assertEquals(2, saved.size());
        assertEquals("修订", saved.stream().filter(r -> r.key().localId().equals("A"))
                .findFirst().orElseThrow().body());
    }

    @Test
    void conflictingCardWithoutRevisionRollsBackOtherMessagesAndResumesOnVerifiedUpdate() throws Exception {
        var original = new Message(SOURCE, "card", NOW.minusSeconds(100), Optional.empty(),
                Type.INTERACTIVE_CARD, "模拟进度甲");
        var ambiguous = new Message(SOURCE, "card", original.createdAt(), Optional.empty(),
                Type.INTERACTIVE_CARD, "模拟进度乙");
        var another = new Message(SOURCE, "text", NOW.minusSeconds(90), Optional.empty(), Type.TEXT, "同页样例");
        var first = sync(0, q -> new Batch(SOURCE, List.of(original), Coverage.MORE, Optional.of("continue")));
        var before = open().items(SOURCE);
        var failed = sync(1, q -> new Batch(SOURCE, List.of(another, ambiguous), Coverage.COMPLETE, Optional.empty()));
        assertEquals(SourceState.Status.INVALID_DATA, failed.status());
        assertEquals(first.cursor(), failed.cursor());
        assertEquals(first.lastSuccess(), failed.lastSuccess());
        assertEquals(before, open().items(SOURCE));

        var verified = new Message(SOURCE, "card", original.createdAt(), Optional.of(NOW.minusSeconds(10)),
                Type.INTERACTIVE_CARD, ambiguous.text());
        var resolved = sync(2, q -> {
            assertEquals(Optional.of("continue"), q.pageToken());
            assertEquals(NOW, q.untilExclusive());
            return new Batch(SOURCE, List.of(another, verified), Coverage.COMPLETE, Optional.empty());
        });
        assertEquals(SourceState.Status.CURRENT, resolved.status());
        assertEquals(2, open().items(SOURCE).size());
        assertEquals(ambiguous.text(), open().items(SOURCE).getFirst().body());
        var unchanged = sync(20, q -> new Batch(SOURCE, List.of(verified), Coverage.COMPLETE, Optional.empty()));
        assertEquals(SourceState.Status.CURRENT, unchanged.status());
        assertEquals(NOW.plusSeconds(2), open().items(SOURCE).getFirst().observedAt());
    }

    @Test
    void repeatedRevisionsInOnePageSettleToOneLatestRowPerCaseSensitiveKey() throws Exception {
        var old = new Message(SOURCE, "x", NOW.minusSeconds(50), Optional.empty(), Type.TEXT, "之前");
        var updated = new Message(SOURCE, "x", old.createdAt(), Optional.of(NOW.minusSeconds(1)),
                Type.INTERACTIVE_CARD, "新版");
        var other = new Message(SOURCE, "X", old.createdAt(), Optional.empty(), Type.TEXT, "独立");
        var result = sync(0, query -> new Batch(SOURCE, List.of(updated, old, other, updated, old),
                Coverage.COMPLETE, Optional.empty()));
        assertEquals(SourceState.Status.CURRENT, result.status());
        var rows = open().items(SOURCE);
        assertEquals(2, rows.size());
        assertEquals("独立", rows.getFirst().body());
        assertEquals("新版", rows.getLast().body());
        assertEquals(updated.updatedAt().orElseThrow().toEpochMilli(), rows.getLast().revision());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void newerRowInSamePageCannotHideConflictWithPersistedRevision(boolean newestFirst) throws Exception {
        var original = new Message(SOURCE, "card", NOW.minusSeconds(80), Optional.empty(),
                Type.INTERACTIVE_CARD, "原版本");
        var collision = new Message(SOURCE, "card", original.createdAt(), Optional.empty(),
                Type.INTERACTIVE_CARD, "同版内容不同");
        var updated = new Message(SOURCE, "card", original.createdAt(), Optional.of(NOW.minusSeconds(10)),
                Type.INTERACTIVE_CARD, "高版本");
        var other = new Message(SOURCE, "other", NOW.minusSeconds(1), Optional.empty(), Type.FILE, "");
        var first = sync(0, q -> new Batch(SOURCE, List.of(original), Coverage.MORE, Optional.of("page-two")));
        var before = open().items(SOURCE);
        var mixed = newestFirst ? List.of(other, updated, collision) : List.of(other, collision, updated);
        var failed = sync(1, q -> new Batch(SOURCE, mixed, Coverage.COMPLETE, Optional.empty()));
        assertEquals(SourceState.Status.INVALID_DATA, failed.status());
        assertEquals(first.lastSuccess(), failed.lastSuccess());
        assertEquals(first.cursor(), failed.cursor());
        assertEquals(before, open().items(SOURCE));
        var recovered = sync(2, q -> {
            assertEquals(Optional.of("page-two"), q.pageToken());
            return new Batch(SOURCE, List.of(other, updated, original), Coverage.COMPLETE, Optional.empty());
        });
        assertEquals(SourceState.Status.CURRENT, recovered.status());
        var saved = open().items(SOURCE);
        assertEquals(2, saved.size());
        assertEquals("高版本", saved.getFirst().body());
    }

    @Test
    void incompleteWindowStaysUncommittedUntilReRead() throws Exception {
        var row = new Message(SOURCE, "partial", NOW.minusSeconds(20), Optional.empty(), Type.IMAGE, "");
        var failed = sync(0, q -> new Batch(SOURCE, List.of(row), Coverage.PARTIAL, Optional.empty()));
        assertEquals(SourceState.Status.INVALID_DATA, failed.status());
        assertTrue(failed.cursor().isEmpty());
        assertTrue(failed.lastSuccess().isEmpty());
        assertTrue(open().items(SOURCE).isEmpty());
        var done = sync(5, q -> new Batch(SOURCE, List.of(row), Coverage.COMPLETE, Optional.empty()));
        assertEquals(SourceState.Status.CURRENT, done.status());
        assertEquals(1, open().items(SOURCE).size());
    }
}
