package org.quietcampus.yuketang;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PullInputHistoryTest {
    private final SourceBinding binding = TestWire.binding("d1", "sample", "class-a");
    private final SourceKey source = binding.source();

    @Test
    void twentyThenElevenLogsWithExplicitEndMarker() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        List<String> firstPage = new ArrayList<>();
        List<String> secondPage = new ArrayList<>();
        for (int index = 1; index <= 20; index++) {
            firstPage.add(record("r" + index, index, "日志 " + index));
        }
        for (int index = 21; index <= 31; index++) {
            secondPage.add(record("r" + index, index, "日志 " + index));
        }
        transport.history = request -> {
            String token = request.pageToken().orElse("");
            return switch (token) {
                case "" -> new YuketangTransport.HistoryPage(firstPage, Optional.of("p2"), true, false, false);
                case "p2" -> new YuketangTransport.HistoryPage(secondPage, Optional.of("done"), false, true, false);
                case "done" -> new YuketangTransport.HistoryPage(List.of(), Optional.empty(), false, true, false);
                default -> throw new AssertionError("Unexpected token");
            };
        };
        YuketangPlugin plugin = TestWire.plugin(transport, binding);

        PullInput.Page page1 = plugin.pull(source, Optional.empty());
        assertEquals(20, page1.items().size());
        assertTrue(page1.hasMore());
        assertTrue(page1.nextCursor().isPresent());
        assertFalse(page1.nextCursor().orElseThrow().equals("p2"));
        assertTrue(page1.items().stream().allMatch(item -> item.kind() == RawItem.Kind.LESSON));
        assertEquals("日志 1", page1.items().getFirst().title());
        assertEquals("日志 20", page1.items().getLast().title());
        assertEquals(TestWire.NOW, page1.items().getFirst().observedAt());
        assertTrue(page1.items().getFirst().key().localId().equals("lesson/d1/class-a/L1/log/r1"));
        assertEquals(RawItem.Progress.UNKNOWN, page1.items().getFirst().progress());

        PullInput.Page page2 = plugin.pull(source, page1.nextCursor());
        assertEquals(11, page2.items().size());
        assertFalse(page2.hasMore());
        assertTrue(page2.nextCursor().isPresent());
        assertTrue(page2.items().stream().allMatch(item -> item.kind() == RawItem.Kind.LESSON));
        assertEquals("日志 21", page2.items().getFirst().title());
        assertEquals("日志 31", page2.items().getLast().title());

        PullInput.Page tail = plugin.pull(source, page2.nextCursor());
        assertTrue(tail.items().isEmpty());
        assertFalse(tail.hasMore());
        assertTrue(tail.nextCursor().isEmpty());

        List<RawItem> all = new ArrayList<>(page1.items());
        all.addAll(page2.items());
        assertEquals(31, all.stream().map(RawItem::key).distinct().count());
        assertEquals(31, all.stream().map(RawItem::revision).distinct().count());
        assertEquals(List.of(Optional.empty(), Optional.of("p2"), Optional.of("done")),
                transport.historyRequests.stream().map(YuketangTransport.HistoryRequest::pageToken).toList());
        List<Evidence> logs = plugin.evidence().stream()
                .filter(item -> item.kind() == Evidence.Kind.HISTORY_LOG && item.outcome() == Evidence.Outcome.OK)
                .toList();
        assertEquals(List.of(20, 11, 0), logs.stream().map(Evidence::count).toList());
        assertTrue(plugin.evidence().stream().anyMatch(item -> item.kind() == Evidence.Kind.HISTORY_END_MARKER
                && item.outcome() == Evidence.Outcome.OK));
    }

    @Test
    void missingEndMarkerIsRejectedAndNotReportedAsEmpty() {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.history = request -> new YuketangTransport.HistoryPage(List.of(record("r1", 1, "日志 1")),
                Optional.empty(), false, false, false);
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        InputFailure failure = assertThrows(InputFailure.class, () -> plugin.pull(source, Optional.empty()));
        assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        assertTrue(plugin.evidence().stream().anyMatch(item -> item.kind() == Evidence.Kind.HISTORY_LOG
                && item.outcome() == Evidence.Outcome.REJECTED));
    }

    @Test
    void invalidPaginationEvidenceCombinationsAreRejected() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        List<YuketangTransport.HistoryPage> invalidPages = List.of(
                new YuketangTransport.HistoryPage(List.of(record("r1", 1, "日志 1")),
                        Optional.of("p2"), true, true, false),
                new YuketangTransport.HistoryPage(List.of(record("r1", 1, "日志 1")),
                        Optional.empty(), true, false, false),
                new YuketangTransport.HistoryPage(List.of(record("r1", 1, "日志 1")),
                        Optional.of("  "), true, false, false));
        for (YuketangTransport.HistoryPage page : invalidPages) {
            transport.history = request -> page;
            InputFailure failure = assertThrows(InputFailure.class, () -> plugin.pull(source, Optional.empty()));
            assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        }

        transport.history = request -> new YuketangTransport.HistoryPage(List.of(record("r1", 1, "日志 1")),
                Optional.of("same"), true, false, false);
        PullInput.Page first = plugin.pull(source, Optional.empty());
        assertTrue(first.hasMore());
        // A provider that echoes the request token makes no progress and must be rejected.
        transport.history = request -> new YuketangTransport.HistoryPage(List.of(record("r2", 2, "日志 2")),
                request.pageToken(), true, false, false);
        InputFailure stuck = assertThrows(InputFailure.class, () -> plugin.pull(source, first.nextCursor()));
        assertEquals(InputFailure.Reason.INVALID_DATA, stuck.reason());
    }

    @Test
    void duplicateRowsAreCollapsedAndConflictsAreRejected() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.history = request -> new YuketangTransport.HistoryPage(
                List.of(record("r1", 1, "日志 1"), record("r1", 1, "日志 1")),
                Optional.empty(), false, true, false);
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        PullInput.Page page = plugin.pull(source, Optional.empty());
        assertEquals(1, page.items().size());
        assertEquals("日志 1", page.items().getFirst().title());

        transport.history = request -> new YuketangTransport.HistoryPage(
                List.of(record("r1", 1, "日志 1"), record("r1", 1, "日志 不同")),
                Optional.empty(), false, true, false);
        InputFailure conflict = assertThrows(InputFailure.class, () -> plugin.pull(source, Optional.empty()));
        assertEquals(InputFailure.Reason.INVALID_DATA, conflict.reason());

        transport.history = request -> new YuketangTransport.HistoryPage(
                List.of(record("r1", 1, "日志 1"), record("r1", 2, "日志 1")),
                Optional.empty(), false, true, false);
        InputFailure revisionConflict = assertThrows(InputFailure.class, () -> plugin.pull(source, Optional.empty()));
        assertEquals(InputFailure.Reason.INVALID_DATA, revisionConflict.reason());
    }

    @Test
    void overlappingPageRowsAreStableAndHostDeduplicates() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        List<String> firstPage = new ArrayList<>();
        List<String> secondPage = new ArrayList<>();
        for (int index = 1; index <= 20; index++) {
            firstPage.add(record("r" + index, index, "日志 " + index));
        }
        for (int index = 18; index <= 28; index++) {
            secondPage.add(record("r" + index, index, "日志 " + index));
        }
        transport.history = request -> request.pageToken().isEmpty()
                ? new YuketangTransport.HistoryPage(firstPage, Optional.of("p2"), true, false, false)
                : new YuketangTransport.HistoryPage(secondPage, Optional.empty(), false, true, false);
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        PullInput.Page page1 = plugin.pull(source, Optional.empty());
        PullInput.Page page2 = plugin.pull(source, page1.nextCursor());
        assertEquals(11, page2.items().size());
        Map<ItemKey, RawItem> committed = new LinkedHashMap<>();
        for (RawItem item : page1.items()) {
            committed.put(item.key(), item);
        }
        for (RawItem item : page2.items()) {
            RawItem previous = committed.get(item.key());
            if (previous == null || item.revision() > previous.revision()) {
                committed.put(item.key(), item);
            }
        }
        assertEquals(28, committed.size());
        assertEquals(3, page2.items().stream().filter(item -> page1.items().stream()
                .anyMatch(old -> old.key().equals(item.key()))).count());
    }

    @Test
    void replayKeepsKeysRevisionsAndCursorStable() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        List<String> firstPage = IntStreamRecords.records(binding, "L1", 1, 20);
        List<String> secondPage = IntStreamRecords.records(binding, "L1", 21, 31);
        transport.history = request -> request.pageToken().isEmpty()
                ? new YuketangTransport.HistoryPage(firstPage, Optional.of("p2"), true, false, false)
                : new YuketangTransport.HistoryPage(secondPage, Optional.of("done"), false, true, false);
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        PullInput.Page first = plugin.pull(source, Optional.empty());
        PullInput.Page firstReplay = plugin.pull(source, Optional.empty());
        assertEquals(first, firstReplay);
        PullInput.Page second = plugin.pull(source, first.nextCursor());
        PullInput.Page secondReplay = plugin.pull(source, first.nextCursor());
        assertEquals(second, secondReplay);
        assertEquals(11, second.items().size());
        assertEquals(first.nextCursor(), firstReplay.nextCursor());
        assertEquals(second.nextCursor(), secondReplay.nextCursor());
    }

    @Test
    void loadFailureRetryAndExpiredSessionKeepHostCursor() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        List<String> firstPage = IntStreamRecords.records(binding, "L1", 1, 20);
        List<String> secondPage = IntStreamRecords.records(binding, "L1", 21, 31);
        boolean[] failOnce = {true};
        transport.history = request -> {
            String token = request.pageToken().orElse("");
            if (token.isEmpty()) {
                return new YuketangTransport.HistoryPage(firstPage, Optional.of("p2"), true, false, false);
            }
            if (token.equals("p2")) {
                if (failOnce[0]) {
                    failOnce[0] = false;
                    throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
                }
                return new YuketangTransport.HistoryPage(secondPage, Optional.of("done"), false, true, false);
            }
            throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        };
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        PullInput.Page page1 = plugin.pull(source, Optional.empty());
        Optional<String> stored = page1.nextCursor();
        InputFailure unavailable = assertThrows(InputFailure.class, () -> plugin.pull(source, stored));
        assertEquals(InputFailure.Reason.UNAVAILABLE, unavailable.reason());
        assertEquals(Optional.of("p2"),
                transport.historyRequests.getLast().pageToken());
        // Host keeps its previous cursor after the failed page.
        PullInput.Page retry = plugin.pull(source, stored);
        assertEquals(11, retry.items().size());
        assertEquals(31, page1.items().size() + retry.items().size());

        Optional<String> oldCursor = retry.nextCursor();
        InputFailure expired = assertThrows(InputFailure.class, () -> plugin.pull(source, oldCursor));
        assertEquals(InputFailure.Reason.LOGIN_REQUIRED, expired.reason());
        assertEquals(Optional.of("done"), transport.historyRequests.getLast().pageToken());
    }

    @Test
    void expiredCursorIsNotSilentlyRestarted() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.history = request -> {
            String token = request.pageToken().orElse("");
            if (token.isEmpty()) {
                return new YuketangTransport.HistoryPage(List.of(record("r1", 1, "日志 1")),
                        Optional.of("expired"), true, false, false);
            }
            if (token.equals("expired")) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            throw new AssertionError("Cursor was silently restarted");
        };
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        PullInput.Page page = plugin.pull(source, Optional.empty());
        InputFailure failure = assertThrows(InputFailure.class, () -> plugin.pull(source, page.nextCursor()));
        assertEquals(InputFailure.Reason.UNAVAILABLE, failure.reason());
        assertEquals(2, transport.historyCalls);
        assertEquals(Optional.of("expired"), transport.historyRequests.getLast().pageToken());
    }

    @Test
    void cursorCannotBeReplayedAgainstAnotherBinding() throws Exception {
        SourceBinding other = TestWire.binding("d2", "sample", "class-a", "class-a-d2");
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.history = request -> request.binding().equals(binding)
                ? new YuketangTransport.HistoryPage(List.of(record("r1", 1, "日志 1")),
                Optional.of("shared"), true, false, false)
                : new YuketangTransport.HistoryPage(List.of(), Optional.empty(), false, true, false);
        YuketangPlugin plugin = TestWire.plugin(transport, binding, other);
        PullInput.Page page = plugin.pull(source, Optional.empty());
        int calls = transport.historyCalls;
        InputFailure failure = assertThrows(InputFailure.class,
                () -> plugin.pull(other.source(), page.nextCursor()));
        assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        assertEquals(calls, transport.historyCalls);
        InputFailure malformed = assertThrows(InputFailure.class,
                () -> plugin.pull(source, Optional.of("not-a-cursor")));
        assertEquals(InputFailure.Reason.INVALID_DATA, malformed.reason());
        assertEquals(calls, transport.historyCalls);
    }

    @Test
    void pagesAndLocalKeysIsolateDeploymentAccountClassAndLesson() throws Exception {
        SourceBinding byDeployment = TestWire.binding("d2", "sample", "class-a", "class-a-d2");
        SourceBinding byAccount = TestWire.binding("d1", "other", "class-a");
        SourceBinding byClass = TestWire.binding("d1", "sample", "class-b");
        List<SourceBinding> bindings = List.of(binding, byDeployment, byAccount, byClass);
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.history = request -> {
            SourceBinding b = request.binding();
            String title = b.deployment() + "/" + b.account() + "/" + b.classId();
            return new YuketangTransport.HistoryPage(
                    List.of(TestWire.historyRecord(b, "L1", "r1", 1, title, "正文", "UNKNOWN")),
                    Optional.empty(), false, true, false);
        };
        YuketangPlugin plugin = TestWire.plugin(transport, bindings.toArray(SourceBinding[]::new));
        Map<SourceKey, RawItem> items = new LinkedHashMap<>();
        for (SourceBinding b : bindings) {
            PullInput.Page page = plugin.pull(b.source(), Optional.empty());
            assertEquals(1, page.items().size());
            RawItem item = page.items().getFirst();
            assertEquals(b.source(), item.key().source());
            items.put(b.source(), item);
        }
        assertEquals(4, items.size());
        assertEquals("lesson/d1/class-a/L1/log/r1", items.get(binding.source()).key().localId());
        assertEquals("lesson/d2/class-a/L1/log/r1", items.get(byDeployment.source()).key().localId());
        assertEquals("lesson/d1/class-a/L1/log/r1", items.get(byAccount.source()).key().localId());
        assertEquals("lesson/d1/class-b/L1/log/r1", items.get(byClass.source()).key().localId());
        assertEquals("d1/sample/class-a", items.get(binding.source()).title());
        assertEquals("d2/sample/class-a", items.get(byDeployment.source()).title());
        assertEquals("d1/other/class-a", items.get(byAccount.source()).title());
        assertEquals("d1/sample/class-b", items.get(byClass.source()).title());
    }

    @Test
    void lessonAndRecordIdsArePartOfStableLocalKey() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.history = request -> new YuketangTransport.HistoryPage(
                List.of(TestWire.historyRecord(binding, "L1", "r1", 1, "L1 r1", "正文", "UNKNOWN"),
                        TestWire.historyRecord(binding, "L2", "r1", 1, "L2 r1", "正文", "UNKNOWN"),
                        TestWire.historyRecord(binding, "L1", "r2", 1, "L1 r2", "正文", "UNKNOWN")),
                Optional.empty(), false, true, false);
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        PullInput.Page page = plugin.pull(source, Optional.empty());
        assertEquals(3, page.items().size());
        assertEquals(List.of("lesson/d1/class-a/L1/log/r1", "lesson/d1/class-a/L2/log/r1",
                        "lesson/d1/class-a/L1/log/r2"),
                page.items().stream().map(item -> item.key().localId()).toList());
        assertEquals(3, page.items().stream().map(RawItem::key).distinct().count());
    }

    @Test
    void recordFromAnotherScopeIsRejected() {
        SourceBinding other = TestWire.binding("d2", "sample", "class-a", "class-a-d2");
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.history = request -> new YuketangTransport.HistoryPage(
                List.of(TestWire.historyRecord(other, "L1", "r1", 1, "别的域", "正文", "UNKNOWN")),
                Optional.empty(), false, true, false);
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        InputFailure failure = assertThrows(InputFailure.class, () -> plugin.pull(source, Optional.empty()));
        assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        assertTrue(plugin.evidence().stream().anyMatch(item -> item.kind() == Evidence.Kind.HISTORY_LOG
                && item.outcome() == Evidence.Outcome.REJECTED));
    }

    @Test
    void duplicateSourceAliasCannotMapToTwoBindings() {
        SourceBinding other = new SourceBinding(binding.source(), "d2", "sample", "class-a");
        assertThrows(IllegalArgumentException.class, () ->
                new YuketangPlugin(new TestWire.FakeTransport(), List.of(binding, other),
                        TestWire.fixedClock(), TestWire.ZONE));
    }

    @Test
    void restartFromCommittedCursorKeepsKeysAndRevisions() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        List<String> firstPage = IntStreamRecords.records(binding, "L1", 1, 20);
        List<String> secondPage = IntStreamRecords.records(binding, "L1", 21, 31);
        transport.history = request -> request.pageToken().isEmpty()
                ? new YuketangTransport.HistoryPage(firstPage, Optional.of("p2"), true, false, false)
                : new YuketangTransport.HistoryPage(secondPage, Optional.of("done"), false, true, false);
        YuketangPlugin first = TestWire.plugin(transport, binding);
        PullInput.Page page1 = first.pull(source, Optional.empty());
        List<String> expected = first.pull(source, page1.nextCursor()).items().stream()
                .map(item -> item.key() + ":" + item.revision()).toList();
        YuketangPlugin restarted = TestWire.plugin(transport, binding);
        PullInput.Page recovered = restarted.pull(source, page1.nextCursor());
        assertEquals(expected, recovered.items().stream()
                .map(item -> item.key() + ":" + item.revision()).toList());
        assertEquals(11, recovered.items().size());
    }

    @Test
    void explicitUnpublishedIsDistinctFromEmptyAndFailure() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.history = request -> new YuketangTransport.HistoryPage(
                List.of(), Optional.empty(), false, false, true);
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        PullInput.Page page = plugin.pull(source, Optional.empty());
        assertTrue(page.items().isEmpty());
        assertFalse(page.hasMore());
        assertTrue(page.nextCursor().isEmpty());
        assertTrue(plugin.evidence().stream().anyMatch(item -> item.kind() == Evidence.Kind.HISTORY_LOG
                && item.outcome() == Evidence.Outcome.UNPUBLISHED));

        transport.history = request -> new YuketangTransport.HistoryPage(
                List.of(record("r1", 1, "日志 1")), Optional.empty(), false, false, true);
        assertThrows(InputFailure.class, () -> plugin.pull(source, Optional.empty()));
        transport.history = request -> new YuketangTransport.HistoryPage(
                List.of(), Optional.of("p2"), true, false, true);
        assertThrows(InputFailure.class, () -> plugin.pull(source, Optional.empty()));
    }

    @Test
    void historyRowsCanOnlyBecomeLessonClues() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.history = request -> new YuketangTransport.HistoryPage(
                List.of(record("r1", 1, "随堂测验 quiz-7 回顾")),
                Optional.empty(), false, true, false);
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        PullInput.Page page = plugin.pull(source, Optional.empty());
        assertEquals(1, page.items().size());
        assertEquals(RawItem.Kind.LESSON, page.items().getFirst().kind());

        Map<String, Object> forged = TestWire.historyFields(binding, "L1", "r2", 1, "日志", "正文", "UNKNOWN");
        forged.put("kind", "QUIZ");
        transport.history = request -> new YuketangTransport.HistoryPage(
                List.of(TestWire.json(forged)), Optional.empty(), false, true, false);
        InputFailure failure = assertThrows(InputFailure.class, () -> plugin.pull(source, Optional.empty()));
        assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
    }

    @Test
    void interruptedPullDoesNotCallTransport() {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> plugin.pull(source, Optional.empty()));
            assertEquals(0, transport.historyCalls);
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void closeIsIdempotentAndStopsPull() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.history = request -> new YuketangTransport.HistoryPage(
                List.of(record("r1", 1, "日志 1")), Optional.empty(), false, true, false);
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        assertEquals(1, plugin.pull(source, Optional.empty()).items().size());
        plugin.close();
        plugin.close();
        assertEquals(1, transport.closeCalls);
        assertThrows(IllegalStateException.class, () -> plugin.pull(source, Optional.empty()));
    }

    private String record(String recordId, long revision, String title) {
        return TestWire.historyRecord(binding, "L1", recordId, revision, title, "合成正文", "UNKNOWN");
    }

    private static final class IntStreamRecords {
        private static List<String> records(SourceBinding binding, String lessonId, int fromInclusive,
                                            int toInclusive) {
            List<String> records = new ArrayList<>();
            for (int index = fromInclusive; index <= toInclusive; index++) {
                records.add(TestWire.historyRecord(binding, lessonId, "r" + index, index,
                        "日志 " + index, "合成正文 " + index, "UNKNOWN"));
            }
            return records;
        }
    }
}
