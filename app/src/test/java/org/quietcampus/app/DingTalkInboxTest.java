package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.core.MessageDecision.Delivery;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncService;
import org.quietcampus.desktop.FocusStats;
import org.quietcampus.desktop.MessageFlags.CardHint;
import org.quietcampus.desktop.WorkspaceSettings;
import org.quietcampus.desktop.WorkspaceSnapshot;
import org.quietcampus.dingtalk.DingTalkInput;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.PrivateMessageStore;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.spec.SecretKeySpec;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.dingtalk.HistoryReader.*;

class DingTalkInboxTest {
    @TempDir Path dir;
    private final SecretKeySpec secret = new SecretKeySpec(new byte[32], "AES");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T16:04:00Z"), ZoneId.of("Asia/Shanghai"));
    private static final Instant SENT = Instant.parse("2026-12-30T15:59:00Z");
    private static final Instant EDIT = Instant.parse("2026-12-30T16:02:00Z");
    private static final String WORK = "请提交物理实验作业，明天 18:00 截止。";
    private static final Map<SourceKey, DwsBinding> SOURCES = WorkspaceApplication.samples();
    private static final SourceKey GROUP = key(DwsBinding.Kind.GROUP);
    private static final SourceKey DIRECT = key(DwsBinding.Kind.DIRECT);

    private static SourceKey key(DwsBinding.Kind kind) {
        return SOURCES.entrySet().stream().filter(e -> e.getValue().kind() == kind).findFirst().orElseThrow().getKey();
    }

    private static WorkspaceSnapshot display(PersonalTimeline timeline) {
        return timeline.snapshot(Set.of(), Set.of(), FocusStats.empty(), Map.of());
    }

    private static SourceState pull(PrivateWorkspace db, SourceKey source, HistoryReader reader) throws Exception {
        var inbox = new DingTalkInbox(db);
        var input = new DingTalkInput(reader, SOURCES.keySet(), CLOCK, CampusPlugin.Origin.DEMO, null, inbox);
        try (var catalog = new PluginCatalog(List.of(input))) {
            return new SyncService(catalog, inbox, CLOCK, CampusPlugin.Origin.DEMO).pullOnce(source);
        }
    }

    private static Batch page(SourceKey source, Message... messages) {
        return new Batch(source, List.of(messages), Coverage.COMPLETE, Optional.empty());
    }

    @Test void cardHintsAreBoundToGroupsAndCurrentRevisionsAndNeverDeclareAttendance() throws Exception {
        var file = dir.resolve("sample-card.qc");
        var link = "https://example.invalid/attendance/";
        var summary = "已签 2 未签 3 " + link + "chatCheckin " + link + "chatDistribution";
        var receipt = "签到时间 10:15 签到地点 样例 " + link + "chatLike";
        try (var db = new PrivateWorkspace(file, secret)) {
            for (var source : List.of(GROUP, DIRECT)) {
                assertEquals(SourceState.Status.CURRENT, pull(db, source, q -> page(source,
                        new Message(source, "a", SENT, Optional.empty(), Type.INTERACTIVE_CARD, summary),
                        new Message(source, "b", SENT, Optional.empty(), Type.INTERACTIVE_CARD, receipt))).status());
            }
        }
        try (var db = PrivateWorkspace.openExisting(file, secret)) {
            var timeline = new PersonalTimeline(db, SOURCES, CLOCK);
            var data = display(timeline);
            assertEquals(CardHint.ATTENDANCE_SUMMARY, data.flags().get(new ItemKey(GROUP, "a")).card());
            assertEquals(CardHint.MEMBER_RECEIPT, data.flags().get(new ItemKey(GROUP, "b")).card());
            assertEquals(CardHint.NONE, data.flags().get(new ItemKey(DIRECT, "a")).card());
            assertEquals(CardHint.NONE, data.flags().get(new ItemKey(DIRECT, "b")).card());
            assertTrue(data.tasks().isEmpty());
            assertTrue(data.items().stream().allMatch(i -> i.progress() == RawItem.Progress.UNKNOWN));
            assertEquals(SourceState.Status.CURRENT, pull(db, GROUP, q -> page(GROUP,
                    new Message(GROUP, "a", SENT, Optional.of(EDIT), Type.INTERACTIVE_CARD, "普通卡片"))).status());
            assertEquals(CardHint.NONE, display(timeline).flags().get(new ItemKey(GROUP, "a")).card());
        }
    }

    @Test void midnightEditUsesOriginalDayEvenWhenFirstSeenAfterMidnightAndAfterRestart() throws Exception {
        var file = dir.resolve("sealed.qc");
        var edit = new Message(GROUP, "a", SENT, Optional.of(EDIT), Type.TEXT, WORK);
        var old = new Message(GROUP, "a", SENT, Optional.empty(), Type.TEXT, "通知");
        try (var db = new PrivateWorkspace(file, secret)) {
            assertEquals(SourceState.Status.CURRENT, pull(db, GROUP, q -> page(GROUP, edit, old)).status());
            var snapshot = display(new PersonalTimeline(db, SOURCES, CLOCK));
            assertEquals(1, snapshot.tasks().size());
            assertEquals(Instant.parse("2026-12-31T10:00:00Z"), snapshot.tasks().getFirst().dueAt().orElseThrow());
            assertEquals(EDIT.toEpochMilli(), snapshot.items().getFirst().revision());
        }
        try (var db = PrivateWorkspace.openExisting(file, secret)) {
            assertEquals(SourceState.Status.CURRENT, pull(db, GROUP, q -> page(GROUP, old)).status());
            var timeline = new PersonalTimeline(db, SOURCES, CLOCK);
            var data = display(timeline);
            assertEquals(1, data.tasks().size());
            assertEquals(Instant.parse("2026-12-31T10:00:00Z"), data.tasks().getFirst().dueAt().orElseThrow());
            assertEquals(SENT, new PrivateMessageStore(db).history(GROUP).facts().get(new ItemKey(GROUP, "a")).sentAt());
        }
    }

    @Test void parallelSourcesDoNotMixFlagsAndOutgoingMessagesRemainSilentInPreview() throws Exception {
        HistoryReader reader = query -> {
            boolean direct = query.source().equals(DIRECT);
            var facts = new Metadata(SENT, Optional.of(direct), Optional.of(!direct), Optional.of("sample"));
            return page(query.source(), new Message(query.source(), "same", SENT, Optional.empty(), Type.TEXT,
                    direct ? WORK : "请联系我", facts));
        };
        try (var db = new PrivateWorkspace(dir.resolve("concurrent.qc"), secret);
             var sync = PersonalSync.messages(reader, SOURCES.keySet(), db, CLOCK, CampusPlugin.Origin.DEMO, null, null)) {
            SOURCES.keySet().forEach(s -> sync.setEnabled(s, true));
            var a = sync.request(GROUP);
            var b = sync.request(DIRECT);
            a.toCompletableFuture().get(8, TimeUnit.SECONDS);
            b.toCompletableFuture().get(8, TimeUnit.SECONDS);
            var timeline = new PersonalTimeline(db, SOURCES, CLOCK);
            var view = display(timeline);
            assertEquals(2, view.items().size());
            assertTrue(view.tasks().isEmpty());
            var mentioned = view.flags().get(new ItemKey(GROUP, "same"));
            assertTrue(mentioned.mentioned());
            assertEquals(Delivery.URGENT, mentioned.delivery());
            assertEquals(Delivery.SILENT, view.flags().get(new ItemKey(DIRECT, "same")).delivery());
            var trial = timeline.preview(new WorkspaceSettings(true, true, false, 10, List.of("物理实验")));
            assertEquals(1, trial.silentAfter());
            assertEquals(0, trial.changed());
        }
    }

    @Test void editingAnExistingAssignmentAfterMidnightUpdatesTheTimeWithoutCreatingAnotherTask() throws Exception {
        try (var db = new PrivateWorkspace(dir.resolve("edit.qc"), secret)) {
            var first = new Message(GROUP, "assignment", SENT, Optional.empty(), Type.TEXT, WORK);
            var edit = new Message(GROUP, "assignment", SENT, Optional.of(EDIT), Type.TEXT,
                    WORK.replace("18:00", "20:00"));
            var timeline = new PersonalTimeline(db, SOURCES, CLOCK);
            pull(db, GROUP, q -> page(GROUP, first));
            var before = display(timeline).tasks().getFirst();
            assertEquals(Instant.parse("2026-12-31T10:00:00Z"), before.dueAt().orElseThrow());
            pull(db, GROUP, q -> page(GROUP, edit));
            var updated = display(timeline);
            assertEquals(1, updated.tasks().size());
            assertEquals(before.id(), updated.tasks().getFirst().id());
            assertEquals(Instant.parse("2026-12-31T12:00:00Z"), updated.tasks().getFirst().dueAt().orElseThrow());
        }
    }

    @Test void olderPrivateRowsCannotSupplyASendTimeBasedOnlyOnRevision() {
        try (var db = new PrivateWorkspace(dir.resolve("no-facts.qc"), secret)) {
            var original = new RawItem(new ItemKey(GROUP, "a"), EDIT.toEpochMilli(),
                    RawItem.Kind.MESSAGE, "通知", WORK, CLOCK.instant(), Optional.empty(),
                    RawItem.Progress.UNKNOWN);
            db.inbox().commit(GROUP, new SourceState(1, Optional.empty(), SourceState.Status.CURRENT,
                    Optional.of(CLOCK.instant())), List.of(original));
            var data = display(new PersonalTimeline(db, SOURCES, CLOCK));
            assertEquals(1, data.tasks().size());
            assertTrue(data.tasks().getFirst().dueAt().isEmpty());
        }
    }

    @Test void badSameRevisionLeavesOriginalFactsAndCursorAndCanRecoverAfterOutage() throws Exception {
        try (var db = new PrivateWorkspace(dir.resolve("cursor.qc"), secret)) {
            var first = new Message(GROUP, "x", SENT, Optional.of(EDIT), Type.TEXT, WORK);
            var start = pull(db, GROUP, q -> page(GROUP, first));
            var conflict = new Message(GROUP, "x", SENT.plusSeconds(1), Optional.of(EDIT), Type.TEXT, WORK);
            var other = new Message(GROUP, "y", SENT, Optional.empty(), Type.TEXT, "另一条");
            var invalid = pull(db, GROUP, q -> page(GROUP, other, conflict));
            assertEquals(SourceState.Status.INVALID_DATA, invalid.status());
            assertEquals(start.cursor(), invalid.cursor());
            assertEquals(1, new PrivateMessageStore(db).history(GROUP).facts().size());
            var outage = pull(db, GROUP, q -> { throw new InputFailure(InputFailure.Reason.UNAVAILABLE); });
            assertEquals(start.lastSuccess(), outage.lastSuccess());
            assertEquals(SourceState.Status.CURRENT, pull(db, GROUP, q -> page(GROUP, first, other)).status());
            assertEquals(2, new PrivateMessageStore(db).history(GROUP).facts().size());
        }
    }

    @Test void interruptedPageCannotLeakFactsToAnotherSourceOrLaterAttempt() throws Exception {
        try (var db = new PrivateWorkspace(dir.resolve("interrupted.qc"), secret)) {
            var staging = new DingTalkInbox(db);
            staging.state(GROUP);
            var key = new ItemKey(GROUP, "x");
            staging.accept(key, EDIT.toEpochMilli(), Metadata.unknown(SENT));
            staging.state(DIRECT);
            assertThrows(InputFailure.class, () -> staging.accept(key, EDIT.toEpochMilli(), Metadata.unknown(SENT)));
            staging.state(GROUP);
            assertEquals(SourceState.initial(), db.inbox().state(GROUP));
            assertTrue(new PrivateMessageStore(db).history(GROUP).facts().isEmpty());
        }
    }
}
