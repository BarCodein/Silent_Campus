package org.quietcampus.app;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.InputFailure;
import org.quietcampus.core.SourceState;
import org.quietcampus.desktop.*;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.app.ChatFixture.*;
import static org.quietcampus.core.MessageDecision.Delivery.*;
import static org.quietcampus.desktop.GroupMode.*;

final class DingTalkCenterTest implements PersonalHost.Screen {
    @TempDir Path root;
    ChatFixture f;
    final List<ItemKey> alerts = new CopyOnWriteArrayList<>();
    final List<String> ids = new CopyOnWriteArrayList<>();
    final List<UUID> tasks = new CopyOnWriteArrayList<>();
    final BlockingQueue<WorkspaceSnapshot> screens = new LinkedBlockingQueue<>();
    public void publish(WorkspaceSnapshot snap) { screens.add(snap); }
    public void task(String id, UUID task) { tasks.add(task); }
    public void message(String id, ItemKey key) { ids.add(id); alerts.add(key); }
    @BeforeEach void setup() { f = new ChatFixture(root); }

    private static <T> T get(CompletionStage<T> stage) throws Exception {
        return stage.toCompletableFuture().get(8, TimeUnit.SECONDS);
    }

    private WorkspaceSnapshot settled(PersonalHost host) throws Exception {
        for (int i = 0; i < 16; i++) {
            var snap = screens.poll(6, TimeUnit.SECONDS);
            assertNotNull(snap);
            if (snap.activity().values().stream().noneMatch(SourceActivity::syncing)) {
                get(host.workspaceHealth());
                return snap;
            }
        }
        throw new AssertionError("Still syncing");
    }

    private WorkspaceSnapshot refresh(PersonalHost host) throws Exception {
        screens.clear();
        get(host.execute(new WorkspaceCommand.Refresh()));
        return settled(host);
    }

    private WorkspaceSnapshot open(PersonalHost host) throws Exception {
        screens.clear();
        get(host.attach(this));
        return settled(host);
    }

    @Test void directOrdinaryOwnWhiteAndMutedOverrideKeywordsFocusAndAutomaticTasks() throws Exception {
        f.add(DIRECT, "dm", "收到", null);
        f.add(DIRECT, "me", "非常紧急", true);
        f.add(GROUP, "normal", "非常紧急！请在今天 23:59 前提交作业", false);
        try (var host = f.host()) {
            get(host.execute(new WorkspaceCommand.Settings(new WorkspaceSettings(true, true, false, 10,
                    List.of("紧急"), List.of("收到"), false, false, false))));
            get(host.execute(new WorkspaceCommand.Focus(25)));
            var snap = open(host);
            assertEquals(URGENT, snap.flags().get(new ItemKey(DIRECT, "dm")).delivery());
            assertEquals(SILENT, snap.flags().get(new ItemKey(DIRECT, "me")).delivery());
            assertEquals(BRIEFING, snap.flags().get(new ItemKey(GROUP, "normal")).delivery());
            assertEquals(List.of(new ItemKey(DIRECT, "dm")), alerts);
            assertTrue(tasks.isEmpty());
            var api = host.chats().orElseThrow();
            assertThrows(ExecutionException.class, () -> get(api.setGroupMode(DIRECT, NORMAL, IMPORTANT)));
            get(api.setGroupMode(GROUP, NORMAL, IMPORTANT));
            assertThrows(ExecutionException.class, () -> get(api.setGroupMode(GROUP, NORMAL, MUTED)));
            assertEquals(1, alerts.size());
            f.advance(10);
            f.add(GROUP, "important", "收到", false);
            f.add(GROUP, "own", "立刻回复", true);
            snap = refresh(host);
            assertEquals(URGENT, snap.flags().get(new ItemKey(GROUP, "important")).delivery());
            assertEquals(SILENT, snap.flags().get(new ItemKey(GROUP, "own")).delivery());
            assertEquals(List.of(new ItemKey(DIRECT, "dm"), new ItemKey(GROUP, "important")), alerts);
            get(api.setGroupMode(GROUP, IMPORTANT, MUTED));
            f.advance(10);
            f.add(GROUP, "quiet", "非常紧急，马上交作业！今天 23:59 截止", null);
            snap = refresh(host);
            assertEquals(6, snap.items().size());
            assertEquals(SILENT, snap.flags().get(new ItemKey(GROUP, "quiet")).delivery());
            assertEquals(2, alerts.size());
            assertTrue(tasks.isEmpty());
        }
    }

    @Test void restartOverlappingDeliveryMidnightAndReadReceipts() throws Exception {
        f.add(DIRECT, "visit", "立即回复", false);
        f.rows.add(f.rows.getFirst());
        try (var host = f.host()) {
            var snap = open(host);
            assertEquals(1, snap.items().size());
            get(host.execute(new WorkspaceCommand.Reminder(ids.getFirst(), Optional.empty())));
            var item = snap.items().getFirst();
            get(host.updateInbox(item, snap.inbox().get(item.key()), true, false));
            get(host.chats().orElseThrow().setGroupMode(GROUP, NORMAL, IMPORTANT));
            f.advance(300);
            assertEquals(1, refresh(host).items().size());
        }
        try (var host = f.host()) {
            var snap = open(host);
            assertTrue(snap.inbox().get(new ItemKey(DIRECT, "visit")).read());
            assertEquals(IMPORTANT, snap.activity().get(GROUP).groupMode().orElseThrow());
            assertEquals(1, alerts.size());
            f.advance(90000);
            refresh(host);
            assertFalse(f.queries.get(GROUP).fromInclusive().isBefore(f.now.minusSeconds(86400)));
        }
    }

    @Test void failureCancelExpiredTicketAndAccountSwitchNeverChangeScope() throws Exception {
        try (var host = f.host()) {
            var original = open(host).states().keySet();
            var api = host.chats().orElseThrow();
            assertEquals(0, f.loads.get());
            var add = get(api.load());
            api.discard();
            assertThrows(ExecutionException.class, () -> get(api.change(original, Set.of(GROUP), add)));
            var forged = new WorkspaceChats.Choice(f.extra.id(), "同名", false);
            get(api.load());
            assertThrows(ExecutionException.class, () -> get(api.change(original, Set.of(), List.of(forged))));
            get(api.load());
            f.advance(181);
            assertThrows(ExecutionException.class, () -> get(api.change(original, Set.of(GROUP), add)));
            f.resolved = new DwsBinding("other", "me", DwsBinding.Kind.GROUP, "x", "x");
            get(api.load());
            assertThrows(ExecutionException.class, () -> get(api.change(original, Set.of(GROUP), add)));
            assertEquals(original, refresh(host).states().keySet());
        }
        try (var db = f.database()) { assertTrue(db.metadata(ChatScope.KEY).isEmpty()); }
    }

    @Test void newConsentFloorDistinctSameNameAndStopAllSurviveReopen() throws Exception {
        f.add(GROUP, "old", "原群记录", false);
        try (var host = f.host()) {
            var snap = open(host);
            var label = new SourcePreferences(f.extra.name(), false, false);
            get(host.configureSource(GROUP, SourcePreferences.defaults(), label));
            var api = host.chats().orElseThrow();
            var changed = get(api.change(snap.states().keySet(), Set.of(), get(api.load())));
            var next = changed.states().keySet().stream().filter(k -> !snap.states().containsKey(k)).findFirst().orElseThrow();
            assertEquals(label, changed.activity().get(next).preferences());
            var start = f.now;
            f.add(next, "before", "不允许补拉", false);
            f.advance(5);
            f.add(next, "after", "新增", false);
            get(api.setGroupMode(next, NORMAL, IMPORTANT));
            var refreshed = refresh(host);
            assertEquals(start, f.queries.get(next).fromInclusive());
            assertEquals(NORMAL, refreshed.activity().get(GROUP).groupMode().orElseThrow());
            assertEquals(2, refreshed.items().size());
            assertFalse(refreshed.flags().containsKey(new ItemKey(next, "before")));
            var keys = refreshed.states().keySet();
            var empty = get(api.change(keys, keys, List.of()));
            assertTrue(empty.items().isEmpty() && empty.flags().isEmpty() && empty.inbox().isEmpty());
            assertThrows(ExecutionException.class, () -> get(api.change(keys, keys, List.of())));
        }
        f.queries.clear();
        try (var host = f.host()) {
            assertTrue(open(host).states().isEmpty());
            assertTrue(f.queries.isEmpty());
        }
        try (var db = f.database()) { assertEquals(1, db.inbox().items(GROUP).size()); }
    }

    @Test void networkFailureAndLoginPreserveCacheAndCheckpoints() throws Exception {
        f.add(GROUP, "one", "待办", false);
        try (var host = f.host()) {
            var ok = open(host).states().get(GROUP);
            f.advance(5);
            for (var cause : List.of(InputFailure.Reason.LOGIN_REQUIRED, InputFailure.Reason.UNAVAILABLE)) {
                f.unavailable = cause;
                var snap = refresh(host);
                assertEquals(1, snap.items().size());
                assertEquals(cause.name(), snap.states().get(GROUP).status().name());
                assertEquals(ok.cursor(), snap.states().get(GROUP).cursor());
                assertEquals(ok.lastSuccess(), snap.states().get(GROUP).lastSuccess());
            }
            f.unavailable = null;
            assertEquals(SourceState.Status.CURRENT, refresh(host).states().get(GROUP).status());
        }
    }

    @Test void stoppedSourceRejectsLateCommitAndFailedChangeKeepsTransport() throws Exception {
        try (var db = f.database()) {
            var scope = ChatScope.read(db, f.profile);
            var inbox = new DingTalkInbox(db);
            var port = new ManagedChatInput(scope, ignored -> f.reader, f, inbox);
            var empty = new ChatScope(Map.of());
            assertThrows(IllegalStateException.class, () -> port.replace(empty, () -> { throw new IllegalStateException(); }));
            assertSame(scope, port.scope());
            var state = inbox.state(GROUP);
            port.replace(empty, () -> {});
            assertThrows(CancellationException.class, () -> inbox.commit(GROUP, state, List.of()));
            assertThrows(InputFailure.class, () -> port.pull(GROUP, Optional.empty()));
            assertEquals(state, db.inbox().state(GROUP));
        }
    }

    @Test void disabledAlertsDoNotFloodWhenReenabledAndLegacyHistoryDoesNotRing() throws Exception {
        f.add(DIRECT, "one", "收到", null);
        try (var host = f.host()) {
            get(host.execute(new WorkspaceCommand.Settings(new WorkspaceSettings(false, true, false, 10, List.of()))));
            open(host);
            get(host.execute(new WorkspaceCommand.Settings(WorkspaceSettings.defaults())));
            assertTrue(alerts.isEmpty());
            get(host.setPaused(DIRECT, true));
            f.queries.clear();
            refresh(host);
            assertFalse(f.queries.containsKey(DIRECT));
        }
        try (var host = f.host()) {
            assertTrue(open(host).activity().get(DIRECT).paused());
            get(host.setPaused(DIRECT, false));
            assertEquals(1, refresh(host).items().size());
            assertTrue(alerts.isEmpty());
        }
    }

    @Test void corruptSavedScopeCannotFallBackToInitialAccount() {
        try (var db = f.database()) {
            db.putMetadata(ChatScope.KEY, "bad");
            assertThrows(IllegalStateException.class, () -> ChatScope.read(db, f.profile));
        }
    }

    @Test void limitUsesCurrentSetAndAllowsNoDuplicateConversation() {
        var rows = new java.util.HashMap<SourceKey, ChatScope.Entry>();
        for (int i = 0; i < 64; i++) {
            String id = "room-" + i;
            var binding = new DwsBinding("org", "me", DwsBinding.Kind.GROUP, id, id);
            rows.put(new SourceKey("dingtalk", "school", id), new ChatScope.Entry(binding, 1000L));
        }
        var full = new ChatScope(rows);
        var selected = new WorkspaceChats.Choice(f.extra.id(), f.extra.name(), false);
        var added = List.of(selected);
        var result = Map.of(f.extra.id(), f.resolved);
        assertThrows(IllegalArgumentException.class, () -> full.change(PEER, Set.of(), added, result, f.now));
        var one = rows.keySet().iterator().next();
        assertEquals(64, full.change(PEER, Set.of(one), added, result, f.now).next().entries().size());
        assertThrows(IllegalArgumentException.class, () -> full.change(PEER, Set.of(one), added,
                Map.of(selected.id(), rows.get(one).binding()), f.now));
    }

    @Test void detachedReadCannotResurrectHiddenMessageOrNotification() throws Exception {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        f.add(DIRECT, "late", "延迟返回", false);
        f.reader = query -> {
            if (query.source().equals(DIRECT)) {
                started.countDown();
                try { release.await(5, TimeUnit.SECONDS); }
                catch (InterruptedException ignored) { /* emulate a transport that still returns a late page */ }
            }
            return f.read(query);
        };
        try (var host = f.host()) {
            var initial = get(host.attach(this));
            assertTrue(started.await(4, TimeUnit.SECONDS));
            var snap = get(host.chats().orElseThrow().change(initial.states().keySet(), Set.of(DIRECT), List.of()));
            release.countDown();
            assertFalse(snap.activity().containsKey(DIRECT));
            assertTrue(refresh(host).items().isEmpty());
            assertTrue(alerts.isEmpty());
        } finally {
            release.countDown();
        }
        try (var db = f.database()) { assertTrue(db.inbox().items(DIRECT).isEmpty()); }
    }
}
