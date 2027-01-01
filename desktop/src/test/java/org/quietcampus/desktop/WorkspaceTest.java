package org.quietcampus.desktop;

import org.junit.jupiter.api.Test;
import org.quietcampus.core.MessageDecision;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceTest {
    @Test void exerciseStopMessageDistinguishesTheStartPageFromSubmission() {
        var start = WorkspaceView.exerciseText(WorkspaceCourses.Exercise.START_PAGE);
        assertTrue(start.contains("未点击开始"));
        var both = WorkspaceView.exerciseText(WorkspaceCourses.Exercise.PLEDGE_AND_GRADE);
        assertTrue(both.contains("独立完成") && both.contains("计分提示") && both.contains("未作答或交卷"));
        assertFalse(both.contains("与清单不一致"));
        assertFalse(WorkspaceView.exerciseText(WorkspaceCourses.Exercise.PLEDGE).contains("计分提示"));
        assertFalse(WorkspaceView.exerciseText(WorkspaceCourses.Exercise.GRADE).contains("独立完成"));
        var login = WorkspaceView.exerciseText(WorkspaceCourses.Exercise.LOGIN_REQUIRED);
        assertTrue(login.contains("登录") && login.contains("未作答或交卷"));
        assertFalse(login.contains("结果待核对"));
        var confirmed = WorkspaceView.exerciseText(WorkspaceCourses.Exercise.OWNER_CONFIRMED);
        assertTrue(confirmed.contains("由本人确认") && confirmed.contains("原自动操作结果仍未知"));
        assertTrue(confirmed.contains("不会重交"));
        assertFalse(confirmed.contains("操作结果待核对"));
    }

    private static final Instant NOW = Instant.parse("2026-01-02T02:00:00Z");
    private static final SourceKey KEY = new SourceKey("local", "synthetic-account", "sample");

    private static RawItem item(String name) {
        return new RawItem(new ItemKey(KEY, name), 1, RawItem.Kind.ANNOUNCEMENT, name, "synthetic-body",
                NOW.minus(Duration.ofDays(3)), Optional.empty(), RawItem.Progress.UNKNOWN);
    }

    private static Task task(Task.Status status) {
        return new Task(new UUID(0, 10), "synthetic-task", Optional.empty(), status, Task.Urgency.BRIEFING,
                Task.Handler.HUMAN, List.of(item("linked").key()));
    }

    @Test
    void immutableReadModelAndPrivateDescriptions() {
        var items = new ArrayList<>(List.of(item("linked")));
        var rules = new ArrayList<>(List.of("  ", " urgent ", "urgent"));
        var apps = new HashMap<>(Map.of("private-app", Duration.ofSeconds(1)));
        var settings = new WorkspaceSettings(true, true, false, 5, rules);
        var focus = new FocusStats(Optional.empty(), Duration.ZERO, apps);
        var snapshot = new WorkspaceSnapshot(1, items, List.of(task(Task.Status.OPEN)), Map.of(), settings, focus);
        items.clear();
        rules.clear();
        apps.clear();
        assertEquals(List.of("urgent"), snapshot.settings().urgentKeywords());
        assertEquals(1, snapshot.items().size());
        assertEquals(1, snapshot.focus().applications().size());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.items().clear());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.focus().applications().clear());
        assertFalse(snapshot.toString().contains("synthetic"));
        assertFalse(settings.toString().contains("urgent"));
        assertFalse(focus.toString().contains("private-app"));
        assertFalse(new WorkspaceCommand.Reminder("sensitive", Optional.empty()).toString().contains("sensitive"));
    }

    @Test
    void validatesSnapshotAndCommands() {
        var open = task(Task.Status.OPEN);
        assertThrows(IllegalArgumentException.class, () ->
                new WorkspaceSnapshot(0, List.of(), List.of(open, open), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new WorkspaceCommand.Status(open, Task.Status.CANCELLED));
        assertThrows(IllegalArgumentException.class, () -> new WorkspaceCommand.Deadline(open, NOW));
        assertThrows(IllegalArgumentException.class, () -> new WorkspaceCommand.Focus(-1));
        assertThrows(IllegalArgumentException.class, () -> new WorkspaceCommand.Reminder(" ", Optional.empty()));
        assertThrows(IllegalArgumentException.class, () ->
                new FocusStats(Optional.empty(), Duration.ZERO, Map.of("app", Duration.ofSeconds(-1))));
        assertThrows(IllegalArgumentException.class, () ->
                new WorkspaceSettings(true, true, false, 0, List.of()));
        assertTrue(WorkspaceSettings.defaults().hideTitles());
        assertFalse(WorkspaceSettings.defaults().closeToTray());
    }

    @Test
    void briefingIsIndependentOfTodayAndDoesNotRepeatLinkedSources() {
        var now = NOW.atZone(ZoneId.of("Asia/Shanghai"));
        var agenda = new Agenda(List.of(item("linked"), item("older")), List.of(task(Task.Status.OPEN)), Map.of());
        assertEquals(List.of("synthetic-task", "older").stream().sorted().toList(),
                agenda.briefing(now, "", false).stream().map(AgendaEntry::title).sorted().toList());
        assertTrue(agenda.select(now, Agenda.Section.TODAY, "older", false).isEmpty());
        assertEquals("synthetic-task", agenda.briefing(now, "linked", false).getFirst().title());
        assertTrue(agenda.briefing(now, "", true).isEmpty());
        assertTrue(new Agenda(List.of(item("linked")), List.of(task(Task.Status.COMPLETED)), Map.of())
                .briefing(now, "", false).isEmpty());
    }

    @Test
    void countdownUsesEndTimeAfterResumeAndRoundsUp() {
        var end = Optional.of(NOW.plusSeconds(1500));
        assertEquals("准备开始", WorkspaceTools.remaining(Optional.empty(), NOW));
        assertEquals("25:00", WorkspaceTools.remaining(end, NOW));
        assertEquals("00:01", WorkspaceTools.remaining(end, end.orElseThrow().minusMillis(1)));
        assertEquals("本轮已结束", WorkspaceTools.remaining(end, end.orElseThrow()));
        assertEquals("本轮已结束", WorkspaceTools.remaining(end, NOW.plusSeconds(10000)));
    }

    @Test
    void mutedClassificationsAreScopedAndCannotLeakThroughBriefingOrToday() {
        var other = new SourceKey("local", "other", "sample");
        var first = item("matching");
        var second = new RawItem(new ItemKey(other, "matching"), 1, RawItem.Kind.MESSAGE, "other title",
                "", NOW, Optional.empty(), RawItem.Progress.UNKNOWN);
        var silent = new MessageFlags(true, true, true, MessageDecision.Delivery.SILENT);
        var urgent = new MessageFlags(true, false, false, MessageDecision.Delivery.URGENT);
        var flags = new HashMap<>(Map.of(first.key(), silent, second.key(), urgent));
        var data = new WorkspaceSnapshot(1, List.of(first, second), List.of(), Map.of(), WorkspaceSettings.defaults(),
                FocusStats.empty(), Map.of(), flags);
        flags.clear();
        var agenda = new Agenda(data);
        var now = NOW.atZone(ZoneId.of("Asia/Shanghai"));
        assertEquals(2, agenda.select(now, Agenda.Section.RECORDS, "", false).size());
        assertTrue(agenda.briefing(now, "", false).isEmpty());
        assertEquals(List.of(second.title()), agenda.select(now, Agenda.Section.TODAY, "", false)
                .stream().map(AgendaEntry::title).toList());
        assertTrue(new UrgentNotices.Message(first.key()).summary(data).isEmpty());
        assertFalse(new UrgentNotices.Message(second.key()).summary(data).orElseThrow().contains(second.title()));
        assertFalse(silent.toString().contains("true"));
    }

    @Test
    void staleActivityCannotEnableRemovedOrUnconfiguredSource() {
        var stale = new SourceActivity(false, false, true);
        var empty = new WorkspaceSnapshot(1, List.of(), List.of(), Map.of(), WorkspaceSettings.defaults(),
                FocusStats.empty(), Map.of(KEY, stale), Map.of());
        assertTrue(new Agenda(empty).sources().isEmpty());
        var recordOnly = new WorkspaceSnapshot(2, List.of(item("cached")), List.of(), Map.of(),
                WorkspaceSettings.defaults(), FocusStats.empty(), Map.of(KEY, stale), Map.of());
        assertFalse(new Agenda(recordOnly).sources().getFirst().activity().canPause());
        var current = new SourceState(1, Optional.empty(), SourceState.Status.CURRENT, Optional.of(NOW));
        var pausing = new SourceHealth(KEY, Optional.of(current), 1, new SourceActivity(true, true, true));
        assertFalse(pausing.current());
        assertTrue(pausing.status().contains("等待本轮结束"));
        assertEquals(Optional.of(NOW), pausing.lastSuccess());
    }

    @Test
    void attendanceHintsAreSearchableWithoutPreviewingPrivateDetails() {
        var item = new RawItem(new ItemKey(KEY, "c"), 1, RawItem.Kind.MESSAGE, "互动卡片",
                "模拟地点", NOW, Optional.empty(), RawItem.Progress.UNKNOWN);
        for (var hint : List.of(MessageFlags.CardHint.ATTENDANCE_SUMMARY, MessageFlags.CardHint.MEMBER_RECEIPT)) {
            var flags = new MessageFlags(false, false, false, MessageDecision.Delivery.BRIEFING, hint);
            var row = AgendaEntry.from(item, Optional.of(flags), "演示群");
            assertTrue(row.kind().contains("疑似"));
            assertTrue(row.nextStep().contains("本人"));
            assertTrue(row.searchText().contains("签到"));
            assertFalse(row.preview().contains("模拟地点"));
            assertFalse(row.closed());
            assertThrows(IllegalArgumentException.class,
                    () -> new MessageFlags(true, false, false, MessageDecision.Delivery.BRIEFING, hint));
        }
    }

    @Test
    void genericTitlesUseOneLineFromLatestEvidenceButSearchWholeText() {
        var first = new RawItem(new ItemKey(KEY, "1"), 1, RawItem.Kind.MESSAGE, "钉钉互动卡片",
                "  甲组\n\t  答辩  ", NOW, Optional.empty(), RawItem.Progress.UNKNOWN);
        var second = new RawItem(new ItemKey(KEY, "2"), 2, RawItem.Kind.MESSAGE, "钉钉消息",
                "乙组\n答辩\u2028教室" + "调整".repeat(80) + "检索末尾", NOW.plusSeconds(1),
                Optional.empty(), RawItem.Progress.UNKNOWN);
        var task = new Task(new UUID(0, 15), "钉钉消息", Optional.empty(), Task.Status.OPEN,
                Task.Urgency.BRIEFING, Task.Handler.HUMAN, List.of(second.key(), first.key()));
        var now = NOW.atZone(ZoneId.of("Asia/Shanghai"));
        var agenda = new Agenda(List.of(first, second), List.of(task), Map.of());
        assertEquals("甲组 答辩", AgendaEntry.from(first).preview());
        var preview = agenda.select(now, Agenda.Section.TASKS, "检索末尾", false).getFirst().preview();
        assertTrue(preview.startsWith("乙组 答辩 教室"));
        assertTrue(preview.endsWith("…"));
        assertEquals(1, preview.lines().count());
        assertFalse(AgendaEntry.from(task, List.of(first)).toString().contains("甲组"));
        assertTrue(AgendaEntry.from(item("标题明确")).preview().isEmpty());
    }

    @Test
    void workspaceInspectionIsOptInAndRefusesUnknownCounts() {
        var host = new WorkspaceHost() {};
        assertFalse(host.supportsWorkspaceHealth());
        assertTrue(host.workspaceHealth().toCompletableFuture().isCompletedExceptionally());
        assertTrue(host.exportBackup(java.nio.file.Path.of("unused")).toCompletableFuture().isCompletedExceptionally());
        assertThrows(IllegalArgumentException.class, () -> new WorkspaceHealth(-1, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new WorkspaceHealth(0, -1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new WorkspaceHealth(0, 0, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new WorkspaceHealth(0, 0, 0, -1));
    }

    @Test
    void messageReadOrArchiveDoesNotMaskTheTaskReminder() {
        var item = item("linked");
        var task = task(Task.Status.OPEN);
        var flags = Map.of(item.key(), new MessageFlags(false, true, false, MessageDecision.Delivery.URGENT));
        for (var mark : List.of(new InboxMark(true, false), new InboxMark(false, true), new InboxMark(true, true))) {
            var marks = Map.of(item.key(), mark);
            var data = new WorkspaceSnapshot(1, List.of(item), List.of(), Map.of(), WorkspaceSettings.defaults(),
                    FocusStats.empty(), Map.of(), flags, Map.of(), marks);
            assertTrue(new UrgentNotices.Message(item.key()).summary(data).isEmpty());
            var related = new WorkspaceSnapshot(2, List.of(item), List.of(task), Map.of(), WorkspaceSettings.defaults(),
                    FocusStats.empty(), Map.of(), flags, Map.of(), marks);
            assertTrue(new UrgentNotices.LocalTask(task.id()).summary(related).isPresent());
        }
    }

    @Test
    void urgentOriginalWithTaskCannotDoubleNotifyOrResurrectDoneItem() {
        var item = item("linked");
        var flags = Map.of(item.key(), new MessageFlags(false, true, false, MessageDecision.Delivery.URGENT));
        var snapshot = new WorkspaceSnapshot(1, List.of(item), List.of(task(Task.Status.NEEDS_CONFIRMATION)),
                Map.of(), WorkspaceSettings.defaults(), FocusStats.empty(), Map.of(), flags);
        assertTrue(new UrgentNotices.Message(item.key()).summary(snapshot).isEmpty());
        var done = new RawItem(item.key(), 2, item.kind(), item.title(), "", NOW, Optional.empty(), RawItem.Progress.DONE);
        var changed = new WorkspaceSnapshot(2, List.of(done, item), List.of(), Map.of(), WorkspaceSettings.defaults(),
                FocusStats.empty(), Map.of(), flags);
        assertTrue(new UrgentNotices.Message(item.key()).summary(changed).isEmpty());
    }
}
