package org.quietcampus.desktop;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.core.SourceState.Status.*;
import static org.quietcampus.domain.RawItem.Progress.*;
import static org.quietcampus.desktop.Agenda.Section.*;

class AgendaTest {
    private static final ZonedDateTime NOW = ZonedDateTime.of(2026, 12, 30, 16, 0, 0, 0, ZoneId.of("Asia/Shanghai"));
    private static final SourceKey ONE = new SourceKey("demo", "离线甲", "样本课");
    private static final SourceKey TWO = new SourceKey("demo", "离线乙", "样本课");

    @Test void pollingAndRulesRemainDistinctForIdenticalConversationLabels() {
        var alias = new SourcePreferences("相同别名", false, false);
        var dm = new SourceHealth(new SourceKey("dingtalk", "school", "direct-1"), Optional.of(state(CURRENT)),
                0, new SourceActivity(false, false, true, SourceActivity.Live.POLLING, alias, true, true));
        var group = new SourceHealth(new SourceKey("dingtalk", "school", "group-1"), Optional.of(state(CURRENT)),
                0, new SourceActivity(false, false, true, SourceActivity.Live.LISTENING, alias, true, false,
                Optional.of(GroupMode.IMPORTANT)));
        assertEquals(dm.name(), group.name());
        assertTrue(dm.conversation().contains("私聊"));
        assertTrue(group.conversation().contains("白名单"));
        assertTrue(dm.connection().contains("补拉"));
        assertFalse(dm.connection().contains("实时"));
        assertTrue(group.connection().contains("实时监听"));
    }

    @Test void recoveryBoundaryDoesNotConfuseLoginOrTemporaryFailureWithMissingHistory() {
        var chat = new SourceKey("dingtalk", "school", "group-1");
        var login = new SourceHealth(chat, Optional.of(state(LOGIN_REQUIRED)), 1);
        var down = new SourceHealth(chat, Optional.of(state(UNAVAILABLE)), 1);
        assertTrue(login.guidance().contains("登录"));
        assertTrue(down.guidance().contains("网络"));
        assertFalse(login.beyondRecovery(NOW.plusHours(19).toInstant(), null));
        assertTrue(down.beyondRecovery(NOW.plusHours(19).plusSeconds(1).toInstant(), null));
        assertFalse(new SourceHealth(ONE, Optional.of(state(CURRENT)), 1)
                .beyondRecovery(NOW.plusDays(2).toInstant(), null));
    }

    private static RawItem record(String title, RawItem.Progress progress, ZonedDateTime due) {
        return new RawItem(new ItemKey(ONE, title), 1, RawItem.Kind.ASSIGNMENT, title,
                "合成样本 Alpha", NOW.toInstant(), Optional.ofNullable(due).map(ZonedDateTime::toInstant), progress);
    }

    private static SourceState state(SourceState.Status status) {
        return new SourceState(1, Optional.of("hidden"), status, Optional.of(NOW.minusHours(5).toInstant()));
    }

    private static Task task(Task.Status status, Task.Urgency urgency, ItemKey... evidence) {
        return new Task(new UUID(0, status.ordinal()), "合成任务", Optional.empty(), status, urgency,
                Task.Handler.HUMAN, List.of(evidence));
    }

    @Test
    void todayUsesLocalCalendarAndKeepsUnknownProgress() {
        var agenda = Agenda.single(List.of(
                record("简报", UNKNOWN, null),
                record("昨天截止的已完成项", DONE, NOW.minusDays(1)),
                record("下周", OPEN, NOW.plusWeeks(1)),
                record("后天", OPEN, NOW.plusDays(2).withHour(23)),
                record("明天", OPEN, NOW.plusDays(1).withHour(0)),
                record("较晚", OPEN, NOW.withHour(23)),
                record("当前", UNKNOWN, NOW),
                record("较早", OPEN, NOW.withHour(20))), state(CURRENT));
        var result = agenda.select(NOW, TODAY, "", false);
        assertEquals(List.of("较早", "较晚", "当前", "明天", "后天", "简报"),
                result.stream().map(AgendaEntry::title).toList());
        assertEquals(AgendaEntry.Rank.OVERDUE, result.get(2).rank(NOW));
        assertEquals("进度未知", result.get(2).progress());
        assertEquals(AgendaEntry.Rank.TODAY, result.get(1).rank(NOW));
        assertEquals(AgendaEntry.Rank.UPCOMING, result.get(3).rank(NOW));
        assertEquals(AgendaEntry.Rank.BRIEFING, result.getLast().rank(NOW));
        assertFalse(result.getLast().inToday(NOW.plusDays(1)));
        assertEquals(8, agenda.select(NOW, RECORDS, "", false).size());
        assertEquals(AgendaEntry.Rank.CLOSED, agenda.select(NOW, RECORDS, "", false).getLast().rank(NOW));
    }

    @Test
    void combinesSearchWithDeadlineAndRestoresAllThree() {
        var agenda = Agenda.single(List.of(record("报告", OPEN, NOW), record("答疑", UNKNOWN, null),
                record("测验", OPEN, NOW.plusDays(2))), state(CURRENT));
        for (var section : List.of(TODAY, RECORDS)) {
            assertEquals(3, agenda.select(NOW, section, "", false).size());
            assertEquals(2, agenda.select(NOW, section, "", true).size());
            assertEquals(1, agenda.select(NOW, section, "  ALPHA　报告 样本课 ", true).size());
            assertTrue(agenda.select(NOW, section, "答疑", true).isEmpty());
            assertTrue(agenda.select(NOW, section, "[.*]", false).isEmpty());
            assertEquals(3, agenda.select(NOW, section, "  ", false).size());
            assertEquals("本轮已同步", agenda.summary());
        }
    }

    @Test
    void latestRevisionWinsPerSourceAndSnapshotsStayIndependent() {
        var old = record("初版", UNKNOWN, null);
        var recent = new RawItem(old.key(), 2, old.kind(), "新版", "", old.observedAt(), old.dueAt(), OPEN);
        var other = new RawItem(new ItemKey(TWO, old.key().localId()), 1, old.kind(), "其他范围", "",
                old.observedAt(), old.dueAt(), DONE);
        var input = new ArrayList<>(List.of(old, recent, other, recent, old));
        assertThrows(IllegalArgumentException.class, () -> Agenda.single(input, state(CURRENT)));
        var agenda = new Agenda(input, List.of(), Map.of(ONE, state(CURRENT)));
        input.clear();
        assertEquals(2, agenda.select(NOW, RECORDS, "", false).size());
        assertEquals("新版", agenda.evidence(old.key()).orElseThrow().title());
        assertEquals("其他范围", agenda.select(NOW, RECORDS, "离线乙", false).getFirst().title());
        assertEquals("同步状态未知", agenda.sources().getFirst().status());
        assertEquals(1, agenda.sources().getFirst().count());
        assertTrue(agenda.summary().startsWith("1 个来源未同步完成"));
    }

    @Test
    void emptySuccessfulReadIsDistinctFromNeverAndPartialRead() {
        assertEquals("尚未同步 · 暂无可用记录", Agenda.single(List.of(), SourceState.initial()).empty(TODAY, false));
        assertEquals("已同步，暂无记录", Agenda.single(List.of(), state(CURRENT)).empty(RECORDS, false));
        assertEquals("仍有记录待读取 · 暂无可用记录", Agenda.single(List.of(), state(MORE)).summary());
        assertEquals("未配置数据源", new Agenda(List.of(), List.of(), Map.of()).summary());
    }

    @ParameterizedTest
    @EnumSource(value = SourceState.Status.class, names = {"LOGIN_REQUIRED", "UNAVAILABLE", "INVALID_DATA"})
    void failuresNeverConcealExistingRecordsOrClaimAnEmptyInbox(SourceState.Status status) {
        var old = record("可用记录", UNKNOWN, null);
        var agenda = Agenda.single(List.of(old), state(status));
        assertEquals(1, agenda.select(NOW, RECORDS, "", false).size());
        assertTrue(agenda.summary().contains("显示已有的 1 条记录"));
        assertFalse(agenda.summary().contains("hidden"));
        assertEquals(state(status).lastSuccess(), agenda.sources().getFirst().lastSuccess());
        assertTrue(agenda.empty(TODAY, true).contains("筛选"));
        assertTrue(Agenda.single(List.of(), state(status)).summary().contains("暂无可用记录"));
        assertFalse(agenda.sources().getFirst().current());
    }

    @Test
    void tasksKeepIndependentStatusAndEvidenceCanBeMissing() {
        var item = record("报告", DONE, NOW);
        var missing = new ItemKey(TWO, "另一条");
        var pending = task(Task.Status.NEEDS_CONFIRMATION, Task.Urgency.URGENT, item.key(), missing);
        var agenda = new Agenda(List.of(item), List.of(pending), Map.of(ONE, state(CURRENT)));
        var result = agenda.select(NOW, TODAY, "报告", false);
        assertEquals(1, result.size());
        assertEquals("待确认", result.getFirst().progress());
        assertEquals(AgendaEntry.Rank.URGENT, result.getFirst().rank(NOW));
        assertEquals(List.of(item.key(), missing), result.getFirst().evidence());
        assertTrue(agenda.evidence(missing).isEmpty());
        assertEquals(1, agenda.select(NOW, RECORDS, "", false).size());
        assertEquals(1, agenda.select(NOW, TASKS, "", false).size());
        assertEquals(result, agenda.linkedTasks(item.key()));
        assertEquals(1, agenda.select(NOW, RECORDS, "", true).size());
    }

    @Test
    void originalDeadlineRemainsVisibleWhenTheTaskHasNoDueDate() {
        var item = record("报告", OPEN, NOW.plusHours(3));
        var task = task(Task.Status.OPEN, Task.Urgency.URGENT, item.key());
        var agenda = new Agenda(List.of(item), List.of(task), Map.of());
        assertEquals(2, agenda.select(NOW, TODAY, "", false).size());
        assertEquals("合成任务", agenda.select(NOW, TODAY, "报告", false).getFirst().title());
        assertEquals("报告", agenda.select(NOW, TODAY, "", true).getFirst().title());
    }

    @Test
    void manualTasksClassifyClosedReviewAndBriefing() {
        var tasks = List.of(task(Task.Status.CANCELLED, Task.Urgency.URGENT),
                task(Task.Status.COMPLETED, Task.Urgency.URGENT),
                task(Task.Status.OPEN, Task.Urgency.BRIEFING),
                task(Task.Status.NEEDS_CONFIRMATION, Task.Urgency.UNASSESSED));
        var agenda = new Agenda(List.of(), tasks, Map.of());
        var results = agenda.select(NOW, TODAY, "", false);
        assertEquals(2, results.size());
        assertEquals("手动创建", results.getFirst().source());
        assertEquals(AgendaEntry.Rank.REVIEW, results.getFirst().rank(NOW));
        assertEquals(AgendaEntry.Rank.BRIEFING, results.getLast().rank(NOW));
        assertEquals(4, agenda.select(NOW, TASKS, "", false).size());
        assertEquals(0, agenda.recordCount());
        assertEquals(4, agenda.taskCount());
    }

    @Test
    void inboxSortsRecordsByCollectionTimeAndSeparatesLocalTasks() {
        var recent = record("新公告", UNKNOWN, null);
        var old = new RawItem(new ItemKey(ONE, "历史"), 1, RawItem.Kind.ASSIGNMENT, "作业", "",
                NOW.minusDays(2).toInstant(), Optional.of(NOW.plusHours(2).toInstant()), OPEN);
        var task = new Task(new UUID(1, 0), "本地作业", old.dueAt(), Task.Status.OPEN, Task.Urgency.URGENT,
                Task.Handler.HUMAN, List.of(old.key()));
        var agenda = new Agenda(List.of(old, recent), List.of(task), Map.of(ONE, state(CURRENT)));
        assertEquals(List.of("本地作业", "新公告"), agenda.select(NOW, TODAY, "", false).stream()
                .map(AgendaEntry::title).toList());
        assertEquals(List.of("新公告", "作业"), agenda.select(NOW, RECORDS, "", false).stream()
                .map(AgendaEntry::title).toList());
        assertEquals("本地作业", agenda.select(NOW, TASKS, "", true).getFirst().title());
        assertEquals(List.of(), agenda.linkedTasks(recent.key()));
        assertEquals("本地作业", agenda.select(NOW, TODAY, "紧急 作业", true).getFirst().title());
        assertTrue(agenda.caution(agenda.select(NOW, TODAY, "", false).getFirst()).isEmpty());
    }

    @Test
    void urgentAndStillActionableDeadlinesAreNotBuriedUnderOldRecords() {
        var urgent = task(Task.Status.OPEN, Task.Urgency.URGENT);
        var agenda = new Agenda(List.of(record("旧事项", OPEN, NOW.minusMonths(1)),
                record("今天待交", OPEN, NOW.plusHours(1)), record("刚截止", UNKNOWN, NOW.minusMinutes(2))),
                List.of(urgent), Map.of(ONE, state(CURRENT)));
        assertEquals(List.of("合成任务", "今天待交", "刚截止", "旧事项"),
                agenda.select(NOW, TODAY, "", false).stream().map(AgendaEntry::title).toList());
        assertEquals(2, agenda.select(NOW, TODAY, "已过截止", false).size());
        assertFalse(agenda.timeChanged(NOW, NOW.plusMinutes(5)));
        assertTrue(agenda.timeChanged(NOW, NOW.plusHours(1)));
        assertTrue(agenda.timeChanged(NOW.plusHours(1), NOW));
        assertTrue(agenda.timeChanged(NOW, NOW.plusDays(1)));
    }

    @Test
    void conflictingDeadlinesPreserveTheEarlierRecordAndRequestVerification() {
        var item = record("报告", OPEN, NOW.plusHours(2));
        var task = new Task(new UUID(0, 1), "报告任务", Optional.of(NOW.plusDays(1).toInstant()),
                Task.Status.OPEN, Task.Urgency.UNASSESSED, Task.Handler.HUMAN, List.of(item.key()));
        var agenda = new Agenda(List.of(item), List.of(task), Map.of(ONE, state(CURRENT)));
        var results = agenda.select(NOW, TODAY, "", false);
        assertEquals(2, results.size());
        assertEquals("报告", results.getFirst().title());
        assertTrue(agenda.caution(results.getFirst()).orElseThrow().contains("截止信息不同"));
        assertTrue(agenda.caution(results.getLast()).orElseThrow().contains("截止信息不同"));
        assertEquals(task.dueAt(), results.getLast().due());
    }

    @Test
    void staleEvidenceAndClosedLocalTaskDoNotInviteRepeatSubmission() {
        var item = record("报告", OPEN, NOW.plusHours(2));
        var task = task(Task.Status.COMPLETED, Task.Urgency.UNASSESSED, item.key());
        var current = new Agenda(List.of(item), List.of(task), Map.of(ONE, state(CURRENT)));
        var stale = new Agenda(List.of(item), List.of(task), Map.of(ONE, state(LOGIN_REQUIRED)));
        var raw = current.select(NOW, RECORDS, "", false).getFirst();
        assertTrue(current.caution(raw).orElseThrow().contains("避免重复处理"));
        assertTrue(stale.caution(raw).orElseThrow().contains("登录已失效"));
    }

    @Test
    void exactSourceSelectionSeparatesOverlappingNamesAndLocalIds() {
        var first = record("同标题", OPEN, NOW.plusHours(1));
        var similar = new SourceKey(ONE.pluginId(), ONE.account() + "乙", ONE.scope());
        var other = new RawItem(new ItemKey(similar, first.key().localId()), 1, first.kind(), first.title(),
                first.body(), first.observedAt(), Optional.empty(), UNKNOWN);
        var agenda = new Agenda(List.of(first, other), List.of(), Map.of(ONE, state(UNAVAILABLE), similar, state(CURRENT)));
        assertEquals(2, agenda.select(NOW, RECORDS, ONE.account(), false).size());
        var results = agenda.select(NOW, RECORDS, "同标题", false, Optional.of(ONE));
        assertEquals(1, results.size());
        assertEquals(List.of(first.key()), results.getFirst().evidence());
        assertTrue(agenda.select(NOW, RECORDS, "", true, Optional.of(similar)).isEmpty());
    }

    @Test
    void completingAStoredTaskRemovesItsTodayDuplicateAndLeavesTheSourceIntact() {
        var raw = record("报告", OPEN, NOW.plusHours(1));
        var task = new Task(new UUID(1, 2), "报告", raw.dueAt(), Task.Status.OPEN,
                Task.Urgency.URGENT, Task.Handler.HUMAN, List.of(raw.key()));
        var done = new Task(task.id(), task.title(), task.dueAt(), Task.Status.COMPLETED,
                task.urgency(), task.handler(), task.evidence());
        var before = new Agenda(List.of(raw), List.of(task), Map.of(ONE, state(CURRENT)));
        var after = before.replace(done);
        assertEquals(1, before.select(NOW, TODAY, "", false).size());
        assertTrue(after.select(NOW, TODAY, "", false).isEmpty());
        assertEquals(1, after.select(NOW, TASKS, "已完成", true).size());
        assertTrue(after.select(NOW, TASKS, "待处理", false).isEmpty());
        assertEquals(1, after.select(NOW, RECORDS, "待处理", false).size());
        assertEquals(OPEN, after.evidence(raw.key()).orElseThrow().progress());
        assertEquals(Optional.of(done), after.linkedTasks(raw.key()).getFirst().task());
        var reopened = after.replace(task);
        assertEquals(1, reopened.select(NOW, TODAY, "", false).size());
        assertEquals(before.summary(), reopened.summary());
    }

    @Test
    void formatsInInjectedZoneWithExplicitYearAcrossNewYear() {
        assertEquals("今天  16:00 截止", TimeLabels.due(Optional.of(NOW.toInstant()), NOW));
        assertEquals("明天  00:00 截止", TimeLabels.due(Optional.of(Instant.parse("2026-12-30T16:00:00Z")), NOW));
        assertEquals("2027-01-01 16:00 截止", TimeLabels.due(Optional.of(NOW.plusDays(2).toInstant()), NOW));
        assertEquals("截止时间未知", TimeLabels.due(Optional.empty(), NOW));
        assertEquals("采集  16:00", TimeLabels.collected(NOW.toInstant(), NOW));
        assertEquals("采集  12-29 16:00", TimeLabels.collected(NOW.minusDays(1).toInstant(), NOW));
        assertEquals("采集  2025-12-30 16:00", TimeLabels.collected(NOW.minusYears(1).toInstant(), NOW));
    }
}
