package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.PixelFormat;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.quietcampus.core.MessageDecision;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** 独立测试进程，使用合成窗口、宿主和托盘，无系统输入和数据库。 */
class WorkspaceChecks implements WorkspaceHost, WorkspaceTray {
    private static final Instant NOW = Instant.parse("2026-12-30T08:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneId.of("Asia/Shanghai"));
    private static final SourceKey A = new SourceKey("campus", "本地甲", "实验课");
    private static final SourceKey B = new SourceKey("campus", "本地乙", "自习室");
    private static final RawItem REPORT = item(A, "期末实验报告", 1);
    private static final RawItem UPDATE = item(B, "报告延期通知", 2);
    private static final RawItem NEWS = item(B, "答疑教室调整", 0);
    private static final WorkspaceSettings DEFAULT = WorkspaceSettings.defaults();
    private static final Task OPEN = task(1, "完成章节自测", Task.Status.OPEN);
    private static final Task CONFLICT = task(2, "提交期末报告", Task.Status.NEEDS_CONFIRMATION);
    private static final String MAIN = "QuietCampus";
    private static final String POPUP = "QuietCampus · 紧急提醒";
    private final LinkedBlockingQueue<Call> calls = new LinkedBlockingQueue<>();
    private final LinkedBlockingQueue<Pause> pauses = new LinkedBlockingQueue<>();
    private final LinkedBlockingQueue<Manual> edits = new LinkedBlockingQueue<>();
    private final LinkedBlockingQueue<Configure> configs = new LinkedBlockingQueue<>();
    private final LinkedBlockingQueue<MarkRequest> marks = new LinkedBlockingQueue<>();
    private final LinkedBlockingQueue<FollowRequest> follows = new LinkedBlockingQueue<>();
    private boolean inboxActions;
    private boolean health;
    private SyntheticExtension extension;
    private boolean preview;
    private final LinkedBlockingQueue<Draft> drafts = new LinkedBlockingQueue<>();
    private record Draft(WorkspaceSettings settings, CompletableFuture<RulePreview> result) {}
    private Path choice;
    private int choices;
    private final LinkedBlockingQueue<CompletableFuture<WorkspaceHealth>> inspections = new LinkedBlockingQueue<>();
    private final LinkedBlockingQueue<Export> exports = new LinkedBlockingQueue<>();
    private record Export(Path path, CompletableFuture<Void> receipt) {}
    private boolean manual;
    private final AtomicInteger closes = new AtomicInteger();
    private final AtomicInteger removals = new AtomicInteger();
    private WorkspaceWindow.Handle handle;
    private volatile Runnable restore;
    private volatile Runnable exit;
    private boolean supported = true;
    private boolean readOnly;
    private Clock clock = CLOCK;
    private Stage stage;
    private Scene scene;

    private record Call(WorkspaceCommand command, CompletableFuture<WorkspaceSnapshot> result) {}
    private record Pause(SourceKey key, boolean paused, CompletableFuture<WorkspaceSnapshot> result) {}
    private record Manual(ManualChange request, CompletableFuture<WorkspaceSnapshot> result) {}
    private record MarkRequest(InboxActions.Change change, CompletableFuture<WorkspaceSnapshot> reply) {}
    private record FollowRequest(RawItem item, UUID id, String title, Optional<Instant> due,
                                 CompletableFuture<WorkspaceSnapshot> reply) {}
    private record Configure(SourceKey key, SourcePreferences expected, SourcePreferences desired,
                             CompletableFuture<WorkspaceSnapshot> result) {}

    private static RawItem item(SourceKey source, String title, int hours) {
        return new RawItem(new ItemKey(source, title), 1, RawItem.Kind.ANNOUNCEMENT, title,
                "离线合成内容，供本地核对。", NOW, hours == 0 ? Optional.empty() : Optional.of(NOW.plusSeconds(hours * 3600L)),
                RawItem.Progress.UNKNOWN);
    }

    private static Task task(int id, String title, Task.Status status) {
        return new Task(new UUID(0, id), title, Optional.of(NOW.plusSeconds(3600)), status, Task.Urgency.URGENT,
                Task.Handler.HUMAN, id == 2 ? List.of(REPORT.key(), UPDATE.key()) : List.of());
    }

    private static WorkspaceSnapshot data(long version, WorkspaceSettings settings, FocusStats focus, Task... tasks) {
        var state = new SourceState(1, Optional.empty(), SourceState.Status.CURRENT, Optional.of(NOW));
        return new WorkspaceSnapshot(version, List.of(REPORT, UPDATE, NEWS), List.of(tasks),
                Map.of(A, state, B, state), settings, focus);
    }

    private static WorkspaceSnapshot data(long version, Task... tasks) {
        return data(version, DEFAULT, FocusStats.empty(), tasks);
    }

    @Override
    public Set<WorkspaceCommand.Kind> capabilities() {
        assertFalse(Platform.isFxApplicationThread());
        return readOnly ? Set.of() : EnumSet.allOf(WorkspaceCommand.Kind.class);
    }

    @Override
    public CompletionStage<WorkspaceSnapshot> execute(WorkspaceCommand command) {
        assertFalse(Platform.isFxApplicationThread());
        var reply = new CompletableFuture<WorkspaceSnapshot>();
        calls.add(new Call(command, reply));
        return reply;
    }

    @Override
    public boolean supportsManualTasks() { return manual; }

    @Override
    public boolean supportsWorkspaceHealth() { return health; }

    @Override
    public Optional<WorkspaceExtensions> extensions() { return Optional.ofNullable(extension); }

    @Override
    public boolean supportsRulePreview() { return preview; }

    @Override
    public CompletionStage<RulePreview> previewRules(WorkspaceSettings settings) {
        assertFalse(Platform.isFxApplicationThread());
        var reply = new CompletableFuture<RulePreview>();
        drafts.add(new Draft(settings, reply));
        return reply;
    }

    @Override
    public CompletionStage<WorkspaceHealth> workspaceHealth() {
        assertFalse(Platform.isFxApplicationThread());
        var inspect = new CompletableFuture<WorkspaceHealth>();
        inspections.add(inspect);
        return inspect;
    }

    @Override
    public CompletionStage<Void> exportBackup(Path path) {
        assertFalse(Platform.isFxApplicationThread());
        var receipt = new CompletableFuture<Void>();
        exports.add(new Export(path, receipt));
        return receipt;
    }

    @Override
    public boolean supportsInboxActions() { return inboxActions; }

    @Override
    public boolean supportsFollowUp() { return inboxActions; }

    @Override
    public boolean supportsFollowUpEditing() { return inboxActions; }

    @Override
    public CompletionStage<WorkspaceSnapshot> editFollowUp(Task expected, String title, Optional<Instant> dueAt) {
        assertEquals(List.of(NEWS.key()), expected.evidence());
        return manual(new ManualChange(expected.id(), expected, title, dueAt, false));
    }

    @Override
    public CompletionStage<WorkspaceSnapshot> updateInbox(RawItem item, InboxMark expected, boolean read, boolean archived) {
        assertFalse(Platform.isFxApplicationThread());
        var reply = new CompletableFuture<WorkspaceSnapshot>();
        marks.add(new MarkRequest(new InboxActions.Change(item, expected, read, archived), reply));
        return reply;
    }

    @Override
    public CompletionStage<WorkspaceSnapshot> createFollowUp(RawItem item, UUID id, String title, Optional<Instant> dueAt) {
        assertFalse(Platform.isFxApplicationThread());
        var reply = new CompletableFuture<WorkspaceSnapshot>();
        follows.add(new FollowRequest(item, id, title, dueAt, reply));
        return reply;
    }

    private WorkspaceSnapshot marked(long revision, RawItem raw, InboxMark mark, Task... tasks) {
        return new WorkspaceSnapshot(revision, List.of(raw, REPORT), List.of(tasks), data(1).states(), DEFAULT,
                FocusStats.empty(), Map.of(), Map.of(), Map.of(), Map.of(raw.key(), mark));
    }

    private void folder(InboxActions.Filter filter) throws Exception {
        run(() -> ((ChoiceBox<?>) scene.lookup("#inbox-folder")).getSelectionModel().select(filter.ordinal()));
    }

    private void selectNews() throws Exception {
        click("收件箱");
        run(() -> {
            for (int i = 0; i < list().getItems().size(); i++) {
                if (((AgendaEntry) list().getItems().get(i)).title().equals(NEWS.title())) {
                    list().getSelectionModel().select(i);
                    list().requestFocus();
                    return;
                }
            }
            fail("Missing synthetic notice");
        });
    }

    private CompletionStage<WorkspaceSnapshot> manual(ManualChange change) {
        assertFalse(Platform.isFxApplicationThread());
        var result = new CompletableFuture<WorkspaceSnapshot>();
        edits.add(new Manual(change, result));
        return result;
    }

    @Override
    public CompletionStage<WorkspaceSnapshot> createTask(UUID id, String title, Optional<Instant> dueAt) {
        return manual(new ManualChange(id, null, title, dueAt, false));
    }

    @Override
    public CompletionStage<WorkspaceSnapshot> editTask(Task expected, String title, Optional<Instant> dueAt) {
        return manual(new ManualChange(expected.id(), expected, title, dueAt, false));
    }

    @Override
    public CompletionStage<WorkspaceSnapshot> cancelTask(Task expected) {
        return manual(new ManualChange(expected.id(), expected, expected.title(), expected.dueAt(), true));
    }

    @Override
    public CompletionStage<WorkspaceSnapshot> configureSource(SourceKey source, SourcePreferences expected,
                                                              SourcePreferences desired) {
        assertFalse(Platform.isFxApplicationThread());
        var result = new CompletableFuture<WorkspaceSnapshot>();
        configs.add(new Configure(source, expected, desired, result));
        return result;
    }

    @Override
    public CompletionStage<WorkspaceSnapshot> setPaused(SourceKey source, boolean paused) {
        assertFalse(Platform.isFxApplicationThread());
        var result = new CompletableFuture<WorkspaceSnapshot>();
        pauses.add(new Pause(source, paused, result));
        return result;
    }

    @Override
    public void close() {
        assertFalse(Platform.isFxApplicationThread());
        closes.incrementAndGet();
    }

    @Override
    public CompletionStage<Boolean> install(Runnable restore, Runnable exit) {
        this.restore = restore;
        this.exit = exit;
        return CompletableFuture.completedFuture(supported);
    }

    @Override
    public void remove() { removals.incrementAndGet(); }

    @BeforeAll
    static void start() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll
    static void done() { Platform.exit(); }

    @AfterEach
    void dispose() throws Exception {
        if (handle != null) {
            handle.close();
            handle.closed().toCompletableFuture().get(8, TimeUnit.SECONDS);
            assertEquals(1, closes.get());
            assertTrue(fx(() -> Window.getWindows().isEmpty()));
        }
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var call = new FutureTask<>(action);
        Platform.runLater(call);
        return call.get(10, TimeUnit.SECONDS);
    }

    private static void run(Runnable action) throws Exception {
        fx(() -> {
            action.run();
            return null;
        });
    }

    private static void await(BooleanSupplier check) throws Exception {
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
        while (!fx(check::getAsBoolean)) {
            if (System.nanoTime() >= limit) {
                fail("Timed out waiting for workspace");
            }
            Thread.sleep(25);
        }
    }

    private static Optional<Stage> find(String title) {
        return Window.getWindows().stream().filter(window -> window instanceof Stage)
                .map(Stage.class::cast).filter(window -> title.equals(window.getTitle())).findFirst();
    }

    private void open(WorkspaceSnapshot initial) throws Exception {
        handle = WorkspaceWindow.open(initial, clock, this, this, owner -> {
            assertTrue(Platform.isFxApplicationThread());
            assertSame(stage, owner);
            choices++;
            return choice;
        }, owner -> {
            assertTrue(Platform.isFxApplicationThread());
            assertSame(stage, owner);
            return choice;
        });
        handle.ready().toCompletableFuture().get(15, TimeUnit.SECONDS);
        run(() -> {
            stage = find(MAIN).orElseThrow();
            scene = stage.getScene();
            scene.getRoot().applyCss();
            scene.getRoot().layout();
        });
    }

    private static Button button(Scene scene, String caption) {
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        return scene.getRoot().lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> caption.equals(b.getText())).findFirst().orElseThrow(() -> new AssertionError(caption));
    }

    private void click(String text) throws Exception {
        run(() -> {
            button(scene, text).fire();
            scene.getRoot().applyCss();
            scene.getRoot().layout();
        });
    }

    private void key(KeyCode key, boolean control) throws Exception {
        run(() -> {
            Event.fireEvent(scene.getFocusOwner() == null ? scene.getRoot() : scene.getFocusOwner(),
                    new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, control, false, false));
            scene.getRoot().applyCss();
            scene.getRoot().layout();
        });
    }

    private static boolean contains(Scene scene, String part) {
        return scene.getRoot().lookupAll(".label").stream().filter(Label.class::isInstance).map(Label.class::cast)
                .anyMatch(label -> label.getText() != null && label.getText().contains(part));
    }

    private ListView<?> list() { return (ListView<?>) scene.lookup("#entries"); }
    private String selected() { return ((AgendaEntry) list().getSelectionModel().getSelectedItem()).title(); }
    private Scene popup() { return find(POPUP).orElseThrow().getScene(); }
    private String feedback() { return ((Label) scene.lookup("#feedback")).getText(); }

    private Call request(WorkspaceCommand.Kind kind) throws Exception {
        var call = calls.poll(5, TimeUnit.SECONDS);
        assertNotNull(call);
        assertEquals(kind, call.command.kind());
        return call;
    }

    @Test
    void navigationFilteringAndBriefing() throws Exception {
        open(data(1, OPEN, CONFLICT));
        snapshot("workspace");
        key(KeyCode.DIGIT2, true);
        assertEquals(3, fx(() -> list().getItems().size()));
        run(() -> ((CheckBox) scene.lookup(".check-box")).fire());
        assertEquals(2, fx(() -> list().getItems().size()));
        key(KeyCode.ESCAPE, false);
        assertEquals(3, fx(() -> list().getItems().size()));
        assertTrue(fx(() -> contains(scene, "来源未说明是否完成")));
        click("简报");
        assertEquals(NEWS.title(), fx(this::selected));
        click("来源");
        click("查看此来源的记录");
        assertTrue(fx(() -> list().getItems().size() < 3));
        key(KeyCode.ESCAPE, false);
        assertEquals(3, fx(() -> list().getItems().size()));
        click("深色");
        click("任务");
        snapshot("workspace-dark");
        run(() -> stage.setWidth(410));
        await(() -> scene.getWidth() < 430);
        key(KeyCode.DIGIT3, true);
        key(KeyCode.ENTER, false);
        await(() -> scene.lookup("#detail-title") != null);
        snapshot("workspace-compact");
        click("‹  返回列表");
        assertNotNull(fx(this::list));
    }

    @Test
    void asyncStatusFailureAndNewerSnapshotKeepIdentityAndScope() throws Exception {
        open(data(1, OPEN, CONFLICT));
        click("任务");
        run(() -> list().getSelectionModel().select(1));
        if (!fx(this::selected).equals(OPEN.title())) {
            run(() -> list().getSelectionModel().select(0));
        }
        click("标记完成");
        click("标记完成");
        var change = request(WorkspaceCommand.Kind.STATUS);
        assertEquals(new WorkspaceCommand.Status(OPEN, Task.Status.COMPLETED), change.command());
        var updated = task(1, "已订正的自测", Task.Status.COMPLETED);
        handle.publish(data(5, CONFLICT, updated));
        await(() -> updated.title().equals(selected()));
        change.result.complete(data(2, OPEN));
        await(() -> feedback().contains("已保存"));
        assertEquals(updated.title(), fx(this::selected));
        click("重新打开");
        var reopen = request(WorkspaceCommand.Kind.STATUS);
        assertEquals(new WorkspaceCommand.Status(updated, Task.Status.OPEN), reopen.command());
        reopen.result.completeExceptionally(new IllegalStateException("sensitive-data"));
        await(() -> feedback().contains("未确认"));
        assertFalse(fx(() -> contains(scene, "sensitive-data")));
        assertEquals(updated.title(), fx(this::selected));
        key(KeyCode.F5, false);
        var refresh = request(WorkspaceCommand.Kind.REFRESH);
        var failure = new SourceState(2, Optional.empty(), SourceState.Status.UNAVAILABLE, Optional.of(NOW));
        refresh.result.complete(new WorkspaceSnapshot(6, List.of(REPORT), List.of(updated), Map.of(A, failure)));
        await(() -> feedback().contains("部分来源"));
        click("来源");
        assertTrue(fx(() -> contains(scene, "同步失败") && contains(scene, "已有的 1 条")));
        assertFalse(fx(() -> contains(scene, "自习室")));
        click("收件箱");
        assertEquals(1, fx(() -> list().getItems().size()));
    }

    @Test
    void confirmOnlyAfterChoosingExactEvidence() throws Exception {
        open(data(1, CONFLICT));
        click("任务");
        assertTrue(fx(() -> button(scene, "确认本地截止时间").isDisabled()));
        run(() -> {
            var options = scene.getRoot().lookupAll(".radio-button");
            assertEquals(2, options.size());
            options.stream().map(RadioButton.class::cast)
                    .filter(r -> r.getUserData().equals(UPDATE.dueAt().orElseThrow())).findFirst().orElseThrow().fire();
        });
        click("确认本地截止时间");
        var call = request(WorkspaceCommand.Kind.DEADLINE);
        assertEquals(new WorkspaceCommand.Deadline(CONFLICT, UPDATE.dueAt().orElseThrow()), call.command);
        call.result.complete(data(2, new Task(CONFLICT.id(), CONFLICT.title(), UPDATE.dueAt(), Task.Status.OPEN,
                CONFLICT.urgency(), CONFLICT.handler(), CONFLICT.evidence())));
        await(() -> feedback().contains("截止时间已确认"));
        assertFalse(fx(() -> button(scene, "标记完成").isDisabled()));
    }

    @Test
    void parsedCandidatesOverrideOutdatedRawDatesAndRefreshClearsChoice() throws Exception {
        var base = data(1, CONFLICT);
        var alternate = NOW.plusSeconds(86400);
        handle = WorkspaceWindow.open(base, clock, this, this);
        handle.publish(new WorkspaceSnapshot(2, base.items(), base.tasks(), base.states(), DEFAULT, FocusStats.empty(),
                Map.of(), Map.of(), Map.of(CONFLICT.id(), List.of(alternate, alternate))));
        handle.notifyUrgent("conflict", CONFLICT.id());
        handle.ready().toCompletableFuture().get(8, TimeUnit.SECONDS);
        await(() -> find(POPUP).isPresent());
        run(() -> {
            stage = find(MAIN).orElseThrow();
            scene = stage.getScene();
            button(popup(), "查看任务").fire();
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            var choices = scene.getRoot().lookupAll(".radio-button");
            assertEquals(1, choices.size());
            var radio = (RadioButton) choices.iterator().next();
            assertEquals(alternate, radio.getUserData());
            radio.fire();
            assertFalse(button(scene, "确认本地截止时间").isDisabled());
        });
        handle.publish(data(3, CONFLICT));
        await(() -> scene.getRoot().lookupAll(".radio-button").size() == 2);
        assertTrue(fx(() -> button(scene, "确认本地截止时间").isDisabled()));
    }

    @Test
    void disabledRemindersStaySilentAndSnoozeNeedsHostRedelivery() throws Exception {
        var now = new AtomicReference<>(NOW);
        clock = ((InstantSource) now::get).withZone(CLOCK.getZone());
        open(data(1, new WorkspaceSettings(false, true, false, 10, List.of()), FocusStats.empty(), OPEN));
        handle.notifyUrgent("disabled", OPEN.id());
        handle.publish(data(2, OPEN, CONFLICT));
        handle.notifyUrgent("later", CONFLICT.id());
        await(() -> find(POPUP).isPresent());
        run(() -> button(popup(), "10 分钟后提醒").fire());
        var call = request(WorkspaceCommand.Kind.REMINDER);
        assertEquals("later", ((WorkspaceCommand.Reminder) call.command).eventId());
        call.result.complete(data(3, OPEN, CONFLICT));
        await(() -> find(POPUP).isEmpty());
        now.set(NOW.plusSeconds(600));
        handle.notifyUrgent("later", CONFLICT.id());
        await(() -> find(POPUP).isPresent());
        handle.publish(data(4, new WorkspaceSettings(false, true, false, 10, List.of()), FocusStats.empty(), OPEN, CONFLICT));
        await(() -> find(POPUP).isEmpty());
    }

    @Test
    void queuedNoticesRespectPrivacyRetrySnoozeAndAcknowledgement() throws Exception {
        open(data(1, OPEN, CONFLICT));
        handle.notifyUrgent("e1", OPEN.id());
        handle.notifyUrgent("e1", OPEN.id());
        handle.notifyUrgent("e2", CONFLICT.id());
        await(() -> find(POPUP).isPresent() && contains(popup(), "待阅 2 条"));
        assertFalse(fx(() -> contains(popup(), OPEN.title())));
        run(() -> button(popup(), "查看任务").fire());
        await(() -> find(POPUP).isEmpty() && OPEN.title().equals(selected()));
        click("提醒 2");
        run(() -> button(popup(), "10 分钟后提醒").fire());
        var later = request(WorkspaceCommand.Kind.REMINDER);
        assertEquals(new WorkspaceCommand.Reminder("e1", Optional.of(NOW.plusSeconds(600))), later.command);
        later.result.completeExceptionally(new RuntimeException("sensitive-data"));
        await(() -> contains(popup(), "仍待处理"));
        run(() -> button(popup(), "10 分钟后提醒").fire());
        var visible = new WorkspaceSettings(true, false, false, 10, List.of());
        request(WorkspaceCommand.Kind.REMINDER).result.complete(data(2, visible, FocusStats.empty(), OPEN, CONFLICT));
        await(() -> contains(popup(), CONFLICT.title()));
        assertTrue(fx(() -> feedback().contains("已推迟提醒至")));
        run(() -> button(popup(), "确认已读").fire());
        var ack = request(WorkspaceCommand.Kind.REMINDER);
        assertEquals(new WorkspaceCommand.Reminder("e2", Optional.empty()), ack.command);
        ack.result.complete(data(3, OPEN, CONFLICT));
        await(() -> find(POPUP).isEmpty());
        assertTrue(fx(() -> feedback().contains("已确认提醒")));
        handle.notifyUrgent("e1", OPEN.id());
        handle.notifyUrgent("e2", CONFLICT.id());
        handle.notifyUrgent("e3", CONFLICT.id());
        await(() -> find(POPUP).isPresent());
        assertTrue(fx(() -> contains(popup(), "待阅 1 条")));
        handle.publish(data(4, OPEN));
        await(() -> find(POPUP).isEmpty());
    }

    @Test
    void focusStatsAndSettingsKeepUnsavedDraftOnPush() throws Exception {
        open(data(1, OPEN));
        click("专注");
        click("25 分钟");
        var begin = request(WorkspaceCommand.Kind.FOCUS);
        assertEquals(new WorkspaceCommand.Focus(25), begin.command);
        var stats = new FocusStats(Optional.of(NOW.plusSeconds(1500)), Duration.ofMinutes(35),
                Map.of("文档编辑器", Duration.ofMinutes(22), "阅读器", Duration.ofMinutes(8)));
        begin.result.complete(data(2, DEFAULT, stats, OPEN));
        await(() -> contains(scene, "25:00") && contains(scene, "文档编辑器"));
        assertTrue(fx(() -> feedback().contains("已开始 25 分钟专注")));
        snapshot("workspace-focus");
        click("结束专注");
        var end = request(WorkspaceCommand.Kind.FOCUS);
        assertEquals(new WorkspaceCommand.Focus(0), end.command);
        end.result.complete(data(3, OPEN));
        await(() -> contains(scene, "准备开始"));
        assertTrue(fx(() -> feedback().contains("专注已结束")));
        click("设置");
        run(() -> {
            ((TextArea) scene.lookup("#urgent-keywords")).setText("答辩\n答辩\n测验");
            ((TextArea) scene.lookup("#muted-keywords")).setText("招新\n 招新 ");
            scene.getRoot().lookupAll(".check-box").stream().map(CheckBox.class::cast)
                    .filter(check -> check.getText().equals("提及我")).findFirst().orElseThrow().fire();
            ((TextField) scene.lookup("#snooze")).setText("0");
        });
        click("保存设置");
        assertTrue(fx(() -> contains(scene, "请输入")));
        handle.publish(data(4));
        click("任务");
        await(() -> list().getItems().isEmpty());
        click("设置");
        run(() -> ((TextField) scene.lookup("#snooze")).setText("15"));
        click("保存设置");
        var settings = new WorkspaceSettings(true, true, false, 15, List.of("答辩", "测验"),
                List.of("招新"), true, false, true);
        var save = request(WorkspaceCommand.Kind.SETTINGS);
        assertEquals(new WorkspaceCommand.Settings(settings), save.command);
        save.result.complete(data(5, settings, FocusStats.empty()));
        await(() -> feedback().contains("设置已保存"));
        assertFalse(fx(() -> contains(scene, "已保留草稿")));
    }

    @Test
    void trayCloseRestoreAndExplicitExit() throws Exception {
        open(data(1, new WorkspaceSettings(true, true, true, 15, List.of()), FocusStats.empty(), OPEN));
        await(() -> contains(scene, "关闭后留在托盘"));
        run(() -> stage.setIconified(true));
        await(() -> !stage.isShowing());
        restore.run();
        await(() -> stage.isShowing() && !stage.isIconified());
        run(() -> stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST)));
        assertFalse(fx(() -> stage.isShowing()));
        assertEquals(0, closes.get());
        restore.run();
        await(() -> stage.isShowing());
        exit.run();
        handle.closed().toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(1, removals.get());
    }

    @Test
    void unavailableTrayClosesAndIgnoresLateResult() throws Exception {
        supported = false;
        open(data(1, new WorkspaceSettings(true, true, true, 15, List.of()), FocusStats.empty(), OPEN));
        await(() -> contains(scene, "托盘不可用"));
        click("刷新");
        var request = request(WorkspaceCommand.Kind.REFRESH);
        run(() -> stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST)));
        handle.closed().toCompletableFuture().get(5, TimeUnit.SECONDS);
        request.result.complete(data(2, OPEN));
        handle.restore();
        handle.notifyUrgent("late", OPEN.id());
    }

    @Test
    void scopedPauseFailureRetryResumeAndSyncInProgress() throws Exception {
        var base = data(0);
        var manageable = Map.of(A, new SourceActivity(false, false, true));
        open(new WorkspaceSnapshot(1, base.items(), List.of(), base.states(), DEFAULT, FocusStats.empty(),
                manageable, Map.of()));
        click("来源");
        assertTrue(fx(() -> contains(scene, "上次成功") && contains(scene, "2026-12-30 16:00")));
        click("暂停同步");
        click("暂停同步");
        var first = pauses.poll(4, TimeUnit.SECONDS);
        assertNotNull(first);
        assertEquals(A, first.key());
        assertTrue(first.paused());
        assertTrue(pauses.isEmpty());
        first.result().completeExceptionally(new RuntimeException("secret"));
        await(() -> feedback().contains("未能确认"));
        click("暂停同步");
        var retry = pauses.poll(4, TimeUnit.SECONDS);
        assertNotNull(retry);
        retry.result().complete(new WorkspaceSnapshot(2, base.items(), List.of(), base.states(), DEFAULT,
                FocusStats.empty(), Map.of(A, new SourceActivity(true, false, true)), Map.of()));
        await(() -> feedback().contains("已暂停同步"));
        snapshot("workspace-sources");
        click("恢复同步");
        var resume = pauses.poll(4, TimeUnit.SECONDS);
        assertNotNull(resume);
        assertFalse(resume.paused());
        resume.result().complete(new WorkspaceSnapshot(3, base.items(), List.of(), base.states(), DEFAULT,
                FocusStats.empty(), Map.of(A, new SourceActivity(false, true, true)), Map.of()));
        await(() -> contains(scene, "同步中"));
        assertTrue(fx(() -> button(scene, "暂停同步").isDisabled()));
        key(KeyCode.F5, false);
        request(WorkspaceCommand.Kind.REFRESH).result.complete(new WorkspaceSnapshot(4, base.items(), List.of(),
                base.states(), DEFAULT, FocusStats.empty(), Map.of(A, new SourceActivity(false, true, true)), Map.of()));
        await(() -> feedback().contains("正在同步"));
        handle.publish(data(5));
        await(() -> feedback().contains("工作区已刷新"));
    }

    @Test
    void readAndArchivedMessagesLeavePendingButTaskRemains() throws Exception {
        var flags = new MessageFlags(true, false, false, MessageDecision.Delivery.URGENT);
        var items = List.of(NEWS, REPORT);
        var marked = Map.of(NEWS.key(), new InboxMark(true, false), REPORT.key(), new InboxMark(false, true));
        var urgent = Map.of(NEWS.key(), flags, REPORT.key(), flags);
        open(new WorkspaceSnapshot(1, items, List.of(OPEN), data(0).states(), DEFAULT,
                FocusStats.empty(), Map.of(), urgent));
        handle.notifyUrgent("news", NEWS.key());
        handle.notifyUrgent("report", REPORT.key());
        handle.notifyUrgent("task", OPEN.id());
        await(() -> find(POPUP).isPresent() && contains(popup(), "待阅 3 条"));
        handle.publish(new WorkspaceSnapshot(2, items, List.of(OPEN), data(0).states(), DEFAULT,
                FocusStats.empty(), Map.of(), urgent, Map.of(), marked));
        await(() -> contains(popup(), "待阅 1 条"));
        handle.notifyUrgent("news-again", NEWS.key());
        handle.notifyUrgent("report-again", REPORT.key());
        handle.publish(new WorkspaceSnapshot(3, items, List.of(), data(0).states(), DEFAULT,
                FocusStats.empty(), Map.of(), urgent, Map.of(), marked));
        await(() -> find(POPUP).isEmpty());
        assertTrue(calls.isEmpty());
    }

    @Test
    void attendanceListFilterUsesDisplayHintsAndDisappearsOnRevision() throws Exception {
        var card = new RawItem(new ItemKey(A, "group-card"), 1, RawItem.Kind.MESSAGE, "互动卡片",
                "群签到示例", NOW, Optional.empty(), RawItem.Progress.UNKNOWN);
        var flags = new MessageFlags(false, false, false, MessageDecision.Delivery.BRIEFING,
                MessageFlags.CardHint.ATTENDANCE_SUMMARY);
        var items = List.of(card, NEWS);
        open(new WorkspaceSnapshot(1, items, List.of(), data(0).states(), DEFAULT,
                FocusStats.empty(), Map.of(), Map.of(card.key(), flags)));
        click("收件箱");
        run(() -> {
            var categories = (ChoiceBox<?>) scene.lookup("#inbox-category");
            int pos = categories.getItems().stream().map(Object::toString).toList().indexOf("签到卡片");
            assertTrue(pos >= 0);
            categories.getSelectionModel().select(pos);
        });
        await(() -> list().getItems().size() == 1 && card.title().equals(selected()));
        assertTrue(fx(() -> contains(scene, "疑似群签到汇总") || contains(scene, "汇总可能已过期")));
        var edited = new RawItem(card.key(), 2, RawItem.Kind.MESSAGE, "互动卡片", "普通示例",
                NOW, Optional.empty(), RawItem.Progress.UNKNOWN);
        handle.publish(new WorkspaceSnapshot(2, List.of(edited, NEWS), List.of(), data(0).states()));
        await(() -> list().getItems().isEmpty());
        assertTrue(fx(() -> find(POPUP).isEmpty()));
    }

    @Test
    void rawMessageIsPrivateAndDirectNavigationResetsOnlyLocalFilters() throws Exception {
        var now = new AtomicReference<>(NOW);
        clock = ((InstantSource) now::get).withZone(CLOCK.getZone());
        var first = new RawItem(new ItemKey(A, "same"), 1, RawItem.Kind.MESSAGE, "甲的合成私聊",
                "甲的离线原文", NOW, Optional.empty(), RawItem.Progress.UNKNOWN);
        var second = new RawItem(new ItemKey(B, "same"), 1, RawItem.Kind.MESSAGE, "乙的合成私聊",
                "乙的离线原文", NOW, Optional.empty(), RawItem.Progress.UNKNOWN);
        var silent = new MessageFlags(false, false, false, MessageDecision.Delivery.SILENT);
        var urgent = new MessageFlags(true, true, true, MessageDecision.Delivery.URGENT);
        var items = List.of(first, second, NEWS);
        var states = data(0).states();
        open(new WorkspaceSnapshot(1, items, List.of(), states, new WorkspaceSettings(true, false, false, 5, List.of()),
                FocusStats.empty(), Map.of(), Map.of(first.key(), silent, second.key(), urgent)));
        click("收件箱");
        run(() -> ((ChoiceBox<?>) scene.lookup(".choice-box")).getSelectionModel().select(3));
        assertEquals(1, fx(() -> list().getItems().size()));
        assertEquals(second.title(), fx(this::selected));
        now.set(NOW.plus(Duration.ofDays(1)));
        run(() -> ((ChoiceBox<?>) scene.lookup(".choice-box")).getSelectionModel().select(4));
        assertEquals(first.title(), fx(this::selected));
        handle.notifyUrgent("silent", first.key());
        handle.notifyUrgent("no-classification", NEWS.key());
        handle.notifyUrgent("private", second.key());
        handle.notifyUrgent("duplicate", second.key());
        await(() -> find(POPUP).isPresent());
        assertTrue(fx(() -> contains(popup(), "待阅 1 条") && !contains(popup(), second.title())
                && !contains(popup(), second.body()) && !contains(popup(), B.account())));
        run(() -> button(popup(), "查看原文").fire());
        await(() -> second.title().equals(selected()) && contains(scene, second.body()));
        assertEquals(3, fx(() -> list().getItems().size()));
        click("提醒 1");
        handle.publish(new WorkspaceSnapshot(2, items, List.of(), states, DEFAULT, FocusStats.empty(), Map.of(),
                Map.of(first.key(), silent, second.key(), silent)));
        await(() -> find(POPUP).isEmpty());
        click("今日");
        await(() -> list().getItems().isEmpty());
        click("简报");
        assertEquals(NEWS.title(), fx(this::selected));
    }

    @Test
    void localMidnightReevaluatesSearchAndKeepsInboxFilter() throws Exception {
        var now = new AtomicReference<>(NOW);
        clock = ((InstantSource) now::get).withZone(CLOCK.getZone());
        open(data(1));
        run(() -> ((TextField) scene.lookup(".text-field")).setText("教室"));
        assertEquals(NEWS.title(), fx(this::selected));
        now.set(NOW.plus(Duration.ofHours(8)));
        await(() -> list().getItems().isEmpty());
        assertEquals("教室", fx(() -> ((TextField) scene.lookup(".text-field")).getText()));
        click("收件箱");
        run(() -> ((TextField) scene.lookup(".text-field")).setText("教室"));
        now.set(NOW.plus(Duration.ofDays(2)));
        handle.publish(data(2));
        await(() -> NEWS.title().equals(selected()) && list().getItems().size() == 1);
    }

    @Test
    void usageNeedsExplicitSaveAndCanBeRevokedDuringFocus() throws Exception {
        open(data(1));
        click("专注");
        assertTrue(fx(() -> contains(scene, "应用统计已关闭")));
        click("管理统计权限");
        assertFalse(fx(() -> ((CheckBox) scene.lookup("#collect-usage")).isSelected()));
        assertTrue(fx(() -> contains(scene, "不读取窗口标题")));
        snapshot("workspace-permission");
        run(() -> ((CheckBox) scene.lookup("#collect-usage")).fire());
        assertTrue(calls.isEmpty());
        click("保存设置");
        var save = request(WorkspaceCommand.Kind.SETTINGS);
        var opted = ((WorkspaceCommand.Settings) save.command()).settings();
        assertTrue(opted.collectUsage());
        var active = new FocusStats(Optional.of(NOW.plusSeconds(300)), Duration.ZERO, Map.of());
        save.result.complete(data(2, opted, active));
        await(() -> feedback().contains("设置已保存"));
        click("专注");
        assertTrue(fx(() -> contains(scene, "已允许在专注期间") && contains(scene, "尚无应用时长")));
        click("管理统计权限");
        run(() -> ((CheckBox) scene.lookup("#collect-usage")).fire());
        click("保存设置");
        var revoke = request(WorkspaceCommand.Kind.SETTINGS);
        assertFalse(((WorkspaceCommand.Settings) revoke.command()).settings().collectUsage());
        revoke.result.complete(data(3, DEFAULT, active));
        await(() -> feedback().contains("设置已保存"));
        assertTrue(fx(() -> feedback().contains("统计已关闭")));
        click("专注");
        assertTrue(fx(() -> contains(scene, "应用统计已关闭") && contains(scene, "05:00")));
    }

    @Test
    void staleSettingsCannotOverwriteNewerConsentOrKeywordRules() throws Exception {
        open(data(1));
        click("设置");
        run(() -> ((TextArea) scene.lookup("#muted-keywords")).setText("合成草稿"));
        var changed = new WorkspaceSettings(false, true, false, 7, List.of("新的合成规则"));
        handle.publish(data(2, changed, FocusStats.empty()));
        await(() -> contains(scene, "已保留草稿"));
        click("保存设置");
        assertTrue(calls.isEmpty());
        click("放弃修改");
        assertEquals("新的合成规则", fx(() -> ((TextArea) scene.lookup("#urgent-keywords")).getText()));
        run(() -> ((TextArea) scene.lookup("#muted-keywords")).setText("词".repeat(129)));
        click("保存设置");
        assertTrue(fx(() -> contains(scene, "128 个字符")));
        assertTrue(calls.isEmpty());
    }

    @Test
    void sourceFallbacksDoNotInventSuccessfulReads() throws Exception {
        open(new WorkspaceSnapshot(1, List.of(), List.of(), Map.of()));
        click("来源");
        assertTrue(fx(() -> contains(scene, "未配置数据源")));
        handle.publish(new WorkspaceSnapshot(2, List.of(), List.of(), Map.of(A, SourceState.initial())));
        await(() -> contains(scene, "尚未初始化"));
        click("刷新工作区（F5）");
        var request = request(WorkspaceCommand.Kind.REFRESH);
        var login = new SourceState(1, Optional.empty(), SourceState.Status.LOGIN_REQUIRED, Optional.empty());
        var offline = new SourceState(1, Optional.empty(), SourceState.Status.UNAVAILABLE, Optional.empty());
        request.result.complete(new WorkspaceSnapshot(3, List.of(), List.of(), Map.of(A, login, B, offline)));
        await(() -> contains(scene, "重新登录") && contains(scene, "检查网络"));
        handle.publish(new WorkspaceSnapshot(4, List.of(), List.of(), data(4).states()));
        await(() -> contains(scene, "本轮读取范围内没有消息"));
        assertFalse(fx(() -> contains(scene, "重新登录")));
    }

    @Test
    void keyboardMovesBetweenLinkedItemsAndReturnsToLongOriginal() throws Exception {
        var body = "这里是用于验证滚动的合成段落。".repeat(20) + "\n";
        var document = new RawItem(REPORT.key(), 2, REPORT.kind(), REPORT.title(), body.repeat(40),
                NOW, REPORT.dueAt(), RawItem.Progress.UNKNOWN);
        var rows = new java.util.ArrayList<RawItem>();
        for (int i = 0; i < 4000; i++) {
            rows.add(item(B, "批量合成记录" + i, 0));
        }
        rows.add(document);
        rows.add(UPDATE);
        open(new WorkspaceSnapshot(1, rows, List.of(CONFLICT), data(1).states()));
        run(() -> {
            stage.setWidth(420);
            stage.setHeight(520);
        });
        await(() -> scene.getWidth() < 430);
        key(KeyCode.DIGIT2, true);
        assertEquals(4002, fx(() -> list().getItems().size()));
        key(KeyCode.DOWN, false);
        assertEquals(1, fx(() -> list().getSelectionModel().getSelectedIndex()));
        key(KeyCode.F, true);
        assertTrue(fx(() -> scene.getFocusOwner() instanceof TextField));
        run(() -> ((TextField) scene.getFocusOwner()).setText("期末实验"));
        key(KeyCode.DOWN, false);
        key(KeyCode.ENTER, false);
        assertTrue(fx(() -> scene.getFocusOwner() instanceof ScrollPane));
        key(KeyCode.PAGE_DOWN, false);
        assertTrue(fx(() -> ((ScrollPane) scene.getFocusOwner()).getVvalue() > 0));
        key(KeyCode.END, false);
        assertEquals(1.0, fx(() -> ((ScrollPane) scene.getFocusOwner()).getVvalue()));
        key(KeyCode.ENTER, true);
        assertEquals(CONFLICT.title(), fx(() -> ((Label) scene.lookup("#detail-title")).getText()));
        snapshot("workspace-links");
        run(() -> Event.fireEvent(scene.getFocusOwner(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.LEFT,
                false, false, true, false)));
        await(() -> scene.lookup("#detail-title") != null
                && REPORT.title().equals(((Label) scene.lookup("#detail-title")).getText()));
        assertEquals(1.0, fx(() -> ((ScrollPane) scene.getFocusOwner()).getVvalue()));
        key(KeyCode.HOME, false);
        assertEquals(0.0, fx(() -> ((ScrollPane) scene.getFocusOwner()).getVvalue()));
        key(KeyCode.ESCAPE, false);
        assertEquals("期末实验", fx(() -> ((TextField) scene.lookup(".text-field")).getText()));
        assertEquals(1, fx(() -> list().getItems().size()));
        key(KeyCode.DIGIT3, true);
        key(KeyCode.ENTER, true);
        assertEquals(REPORT.title(), fx(() -> ((Label) scene.lookup("#detail-title")).getText()));
    }

    @Test
    void previewsOnAllListsNeverReachPrivateNotifications() throws Exception {
        var one = new RawItem(new ItemKey(A, "card"), 1, RawItem.Kind.MESSAGE, "钉钉互动卡片",
                "实验课签到\n请在十分钟内确认", NOW, Optional.empty(), RawItem.Progress.UNKNOWN);
        var two = new RawItem(new ItemKey(A, "text"), 1, RawItem.Kind.MESSAGE, "钉钉消息",
                "下周实验地点调整至三楼", NOW, Optional.empty(), RawItem.Progress.UNKNOWN);
        var local = new Task(OPEN.id(), one.title(), OPEN.dueAt(), Task.Status.OPEN, Task.Urgency.URGENT,
                Task.Handler.HUMAN, List.of(one.key()));
        open(new WorkspaceSnapshot(1, List.of(one, two), List.of(local), Map.of(A, data(1).states().get(A))));
        await(() -> contains(scene, "实验课签到 请在十分钟内确认") && contains(scene, "下周实验地点"));
        snapshot("workspace-preview");
        click("收件箱");
        assertTrue(fx(() -> contains(scene, "实验课签到 请在十分钟内确认")));
        click("简报");
        assertTrue(fx(() -> contains(scene, "下周实验地点")));
        click("任务");
        assertTrue(fx(() -> contains(scene, "实验课签到 请在十分钟内确认")));
        handle.notifyUrgent("urgent", local.id());
        await(() -> find(POPUP).isPresent());
        assertFalse(fx(() -> contains(popup(), local.title()) || contains(popup(), "实验课签到")));
        var main = scene;
        scene = fx(this::popup);
        snapshot("workspace-notice");
        scene = main;
    }

    @Test
    void directCancellationReturnsToSelectorWithNeutralMessageAndCanRetry() throws Exception {
        var attempts = new AtomicInteger();
        var done = WorkspaceLauncher.direct(WorkspaceLauncher.Mode.PERSONAL, mode -> {
            if (attempts.incrementAndGet() == 1) {
                throw new java.util.concurrent.ExecutionException(
                        new java.util.concurrent.CancellationException("private-details"));
            }
            throw new IllegalArgumentException("private-details");
        });
        String title = "QuietCampus · 选择工作区";
        await(() -> find(title).isPresent());
        scene = fx(() -> find(title).orElseThrow().getScene());
        await(() -> contains(scene, "已取消首次配置，未写入工作区"));
        assertFalse(fx(() -> scene.lookup("#launch-status").getStyleClass().contains("warning-text")));
        assertFalse(fx(() -> contains(scene, "private-details")));
        assertFalse(fx(Platform::isImplicitExit));
        snapshot("launcher-cancelled");
        click("个人工作区");
        await(() -> contains(scene, "请核对本地配置后重试"));
        assertEquals(2, attempts.get());
        click("退出");
        done.toCompletableFuture().get(5, TimeUnit.SECONDS);
    }

    @Test
    void directOfflineSkipsSelectorAndWaitsForWindowClose() throws Exception {
        var done = WorkspaceLauncher.direct(WorkspaceLauncher.Mode.OFFLINE, mode -> {
            assertEquals(WorkspaceLauncher.Mode.OFFLINE, mode);
            return WorkspaceWindow.open(data(1, OPEN), CLOCK, this, this);
        }).toCompletableFuture();
        await(() -> find("QuietCampus · 离线体验").isPresent());
        assertTrue(fx(() -> find("QuietCampus · 选择工作区").isEmpty()));
        assertFalse(done.isDone());
        scene = fx(() -> find("QuietCampus · 离线体验").orElseThrow().getScene());
        click("退出");
        done.get(5, TimeUnit.SECONDS);
        assertEquals(1, closes.get());
    }

    @Test
    void launcherWaitsForChoiceSanitizesFailureAndRetriesOffline() throws Exception {
        var choices = new LinkedBlockingQueue<WorkspaceLauncher.Mode>();
        var finished = WorkspaceLauncher.open(mode -> {
            assertFalse(Platform.isFxApplicationThread());
            choices.add(mode);
            if (mode == WorkspaceLauncher.Mode.PERSONAL) {
                throw new IllegalArgumentException("private-details");
            }
            return WorkspaceWindow.open(data(1, OPEN), CLOCK, this, this);
        });
        String title = "QuietCampus · 选择工作区";
        await(() -> find(title).isPresent());
        scene = fx(() -> find(title).orElseThrow().getScene());
        assertTrue(choices.isEmpty());
        snapshot("launcher");
        click("个人工作区");
        await(() -> contains(scene, "请核对本地配置后重试"));
        snapshot("launcher-retry");
        assertFalse(fx(() -> contains(scene, "private-details")));
        assertEquals(WorkspaceLauncher.Mode.PERSONAL, choices.poll());
        click("离线体验");
        await(() -> find("QuietCampus · 离线体验").isPresent() && find(title).isEmpty());
        assertEquals(WorkspaceLauncher.Mode.OFFLINE, choices.poll());
        assertTrue(choices.isEmpty());
        scene = fx(() -> find("QuietCampus · 离线体验").orElseThrow().getScene());
        assertTrue(fx(() -> contains(scene, "离线体验")));
        click("退出");
        finished.toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(1, closes.get());
    }

    @Test
    void directPracticeEntryCanMarkOfflineBeforeToolkitIsReady() throws Exception {
        handle = WorkspaceWindow.open(data(1, OPEN), CLOCK, this, this);
        handle.markOffline();
        handle.ready().toCompletableFuture().get(8, TimeUnit.SECONDS);
        await(() -> find("QuietCampus · 离线体验").isPresent());
        scene = fx(() -> find("QuietCampus · 离线体验").orElseThrow().getScene());
        assertTrue(fx(() -> contains(scene, "离线体验")));
        handle.publish(data(2, CONFLICT));
        await(() -> selected().equals(CONFLICT.title()));
        assertTrue(fx(() -> contains(scene, "离线体验")));
    }

    @Test
    void launcherCanCancelBeforeLoadingOrDuringStartup() throws Exception {
        String title = "QuietCampus · 选择工作区";
        var starts = new AtomicInteger();
        var cancelled = WorkspaceLauncher.open(mode -> {
            starts.incrementAndGet();
            throw new IllegalStateException();
        });
        await(() -> find(title).isPresent());
        scene = fx(() -> find(title).orElseThrow().getScene());
        key(KeyCode.ESCAPE, false);
        cancelled.toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(0, starts.get());
        var active = WorkspaceLauncher.open(mode -> {
            starts.incrementAndGet();
            new java.util.concurrent.CountDownLatch(1).await(5, TimeUnit.SECONDS);
            throw new IllegalStateException();
        });
        await(() -> find(title).isPresent());
        scene = fx(() -> find(title).orElseThrow().getScene());
        click("离线体验");
        await(() -> starts.get() == 1);
        assertTrue(fx(() -> button(scene, "个人工作区").isDisabled()));
        click("退出");
        active.toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertTrue(fx(() -> find(title).isEmpty()));
    }

    @Test
    void manualTaskRetriesSameIntentAfterLostReceiptThenEditsAndCancels() throws Exception {
        manual = true;
        open(data(1, CONFLICT));
        click("任务");
        assertTrue(fx(() -> scene.getRoot().lookupAll(".button").stream().map(Button.class::cast)
                .noneMatch(b -> b.getText().equals("编辑任务"))));
        key(KeyCode.N, true);
        var main = scene;
        scene = fx(() -> find("QuietCampus · 新建任务").orElseThrow().getScene());
        click("保存任务");
        assertTrue(fx(() -> contains(scene, "请输入任务标题")));
        run(() -> {
            ((TextField) scene.lookup("#manual-title")).setText("合成复习计划");
            ((TextField) scene.lookup("#manual-due")).setText("2026-12-30 19:00");
        });
        snapshot("workspace-create");
        click("保存任务");
        click("保存任务");
        var submitted = edits.poll(4, TimeUnit.SECONDS);
        assertNotNull(submitted);
        assertTrue(edits.isEmpty());
        var request = submitted.request();
        assertEquals(Optional.of(NOW.plusSeconds(10800)), request.dueAt());
        var created = new Task(request.id(), request.title(), request.dueAt(), Task.Status.OPEN,
                Task.Urgency.BRIEFING, Task.Handler.HUMAN, List.of());
        handle.publish(data(2, CONFLICT, created));
        submitted.result().completeExceptionally(new IllegalStateException("synthetic private error"));
        await(() -> contains(scene, "原请求重试"));
        assertTrue(fx(() -> scene.lookup("#manual-title").isDisabled()));
        click("重试");
        var retry = edits.poll(4, TimeUnit.SECONDS);
        assertNotNull(retry);
        assertEquals(request, retry.request());
        retry.result().complete(data(3, CONFLICT, created));
        scene = main;
        await(() -> feedback().contains("已新建本地任务") && selected().equals(created.title()));
        assertEquals(2, fx(() -> list().getItems().size()));
        click("标记完成");
        var completed = new Task(created.id(), created.title(), created.dueAt(), Task.Status.COMPLETED,
                created.urgency(), created.handler(), List.of());
        request(WorkspaceCommand.Kind.STATUS).result().complete(data(4, CONFLICT, completed));
        await(() -> feedback().contains("状态已保存"));
        click("编辑任务");
        scene = fx(() -> find("QuietCampus · 编辑任务").orElseThrow().getScene());
        run(() -> {
            ((TextField) scene.lookup("#manual-title")).setText("改期复习计划");
            ((TextField) scene.lookup("#manual-due")).clear();
        });
        click("保存任务");
        var edit = edits.poll(4, TimeUnit.SECONDS);
        assertNotNull(edit);
        assertEquals(completed, edit.request().expected());
        assertTrue(edit.request().dueAt().isEmpty());
        var revised = new Task(created.id(), "改期复习计划", Optional.empty(), Task.Status.COMPLETED,
                created.urgency(), created.handler(), List.of());
        edit.result().complete(data(5, revised, CONFLICT));
        scene = main;
        await(() -> feedback().contains("本地任务已更新") && selected().equals(revised.title()));
        click("取消任务");
        assertTrue(edits.isEmpty());
        scene = fx(() -> find("QuietCampus · 取消任务").orElseThrow().getScene());
        click("确认取消任务");
        var cancel = edits.poll(4, TimeUnit.SECONDS);
        assertNotNull(cancel);
        assertEquals(revised, cancel.request().expected());
        assertTrue(cancel.request().cancel());
        cancel.result().complete(data(6, new Task(created.id(), revised.title(), Optional.empty(), Task.Status.CANCELLED,
                created.urgency(), created.handler(), List.of()), CONFLICT));
        scene = main;
        await(() -> feedback().contains("已取消"));
        assertTrue(fx(() -> contains(scene, "已取消")));
    }

    private WorkspaceSnapshot profile(long version, SourceActivity.Live live, SourcePreferences settings) {
        var initial = data(version, CONFLICT);
        return new WorkspaceSnapshot(version, initial.items(), initial.tasks(), initial.states(), DEFAULT,
                FocusStats.empty(), Map.of(A, new SourceActivity(false, false, true, live, settings, true)), Map.of());
    }

    @Test
    void sourceSettingsProtectConcurrentUpdatesAndFollowLiveTransitions() throws Exception {
        var initial = SourcePreferences.defaults();
        open(profile(1, SourceActivity.Live.CONNECTING, initial));
        click("来源");
        assertTrue(fx(() -> contains(scene, "连接中") && contains(scene, "未开启")));
        click("来源设置");
        var main = scene;
        scene = fx(() -> find("QuietCampus · 来源设置").orElseThrow().getScene());
        var renamed = new SourcePreferences("新别名", false, false);
        handle.publish(profile(2, SourceActivity.Live.POLLING, renamed));
        await(() -> contains(main, "轮询补拉"));
        click("保存来源设置");
        assertTrue(fx(() -> contains(scene, "设置已变化")));
        assertTrue(configs.isEmpty());
        click("放弃并返回");
        scene = main;
        click("来源设置");
        scene = fx(() -> find("QuietCampus · 来源设置").orElseThrow().getScene());
        run(() -> {
            ((TextField) scene.lookup("#source-name")).setText("代数答疑");
            scene.getRoot().lookupAll(".check-box").stream().map(CheckBox.class::cast).forEach(CheckBox::fire);
        });
        snapshot("workspace-source-settings");
        click("保存来源设置");
        var config = configs.poll(4, TimeUnit.SECONDS);
        assertNotNull(config);
        assertEquals(A, config.key());
        assertEquals(renamed, config.expected());
        assertEquals(new SourcePreferences("代数答疑", true, true), config.desired());
        assertFalse(config.desired().toString().contains("代数答疑"));
        config.result().complete(profile(3, SourceActivity.Live.LISTENING, config.desired()));
        scene = main;
        await(() -> contains(scene, "实时监听") && contains(scene, "代数答疑") && contains(scene, "教师来源"));
        snapshot("workspace-live");
        handle.publish(profile(4, SourceActivity.Live.LOGIN_REQUIRED, config.desired()));
        await(() -> contains(scene, "需登录"));
        click("收件箱");
        run(() -> ((TextField) scene.lookup(".text-field")).setText("代数答疑"));
        assertEquals(1, fx(() -> list().getItems().size()));
        assertEquals(REPORT.title(), fx(this::selected));
        click("任务");
        assertTrue(fx(() -> contains(scene, "代数答疑")));
    }

    @Test
    void groupCannotUseContactTagsAndRevocationClosesOldDialog() throws Exception {
        var base = SourcePreferences.defaults();
        assertFalse(new SourceActivity(false, false, true).canLabelContact());
        assertTrue(new SourceActivity(false, false, true, SourceActivity.Live.OFF, base, true).canLabelContact());
        var initial = profile(1, SourceActivity.Live.OFF, base);
        open(initial);
        click("来源");
        click("来源设置");
        String dialog = "QuietCampus · 来源设置";
        var group = new SourceActivity(false, false, false, SourceActivity.Live.POLLING, base, true, false);
        handle.publish(new WorkspaceSnapshot(2, initial.items(), initial.tasks(), initial.states(), DEFAULT,
                FocusStats.empty(), Map.of(A, group), Map.of()));
        await(() -> find(dialog).isEmpty() && feedback().contains("权限已变化"));
        click("来源设置");
        var main = scene;
        scene = fx(() -> find(dialog).orElseThrow().getScene());
        assertTrue(fx(() -> scene.getRoot().lookupAll(".check-box").isEmpty()));
        run(() -> ((TextField) scene.lookup("#source-name")).setText("组".repeat(129)));
        click("保存来源设置");
        assertTrue(fx(() -> contains(scene, "128 个字符")));
        assertTrue(configs.isEmpty());
        run(() -> ((TextField) scene.lookup("#source-name")).setText("合成小组"));
        snapshot("workspace-group");
        click("保存来源设置");
        var change = configs.poll(4, TimeUnit.SECONDS);
        assertNotNull(change);
        assertEquals(new SourcePreferences("合成小组", false, false), change.desired());
        var updated = new SourceActivity(false, false, false, group.live(), change.desired(), true, false);
        change.result().complete(new WorkspaceSnapshot(3, initial.items(), initial.tasks(), initial.states(), DEFAULT,
                FocusStats.empty(), Map.of(A, updated), Map.of()));
        scene = main;
        await(() -> feedback().contains("来源设置已保存") && contains(scene, "合成小组"));
        assertFalse(fx(() -> contains(scene, "重要联系人") || contains(scene, "教师来源")));
    }

    @Test
    void inboxRequiresReceiptAndSupportsReadArchiveRestoreKeyboardReplay() throws Exception {
        inboxActions = true;
        var initial = new InboxMark(false, false, Optional.empty(), 1);
        var read = new InboxMark(true, false, Optional.empty(), 2);
        var archived = new InboxMark(true, true, Optional.empty(), 3);
        open(marked(1, NEWS, initial));
        selectNews();
        key(KeyCode.ENTER, false);
        assertTrue(marks.isEmpty());
        key(KeyCode.U, true);
        key(KeyCode.M, true);
        key(KeyCode.M, true);
        var change = marks.poll(4, TimeUnit.SECONDS);
        assertNotNull(change);
        assertEquals(new InboxActions.Change(NEWS, initial, true, false), change.change());
        assertTrue(marks.isEmpty());
        assertEquals(2, fx(() -> list().getItems().size()));
        handle.publish(marked(2, NEWS, read, OPEN));
        handle.notifyUrgent("barrier", OPEN.id());
        await(() -> find(POPUP).isPresent());
        assertEquals(2, fx(() -> list().getItems().size()));
        run(() -> find(POPUP).orElseThrow().hide());
        change.reply().complete(marked(2, NEWS, read, OPEN));
        await(() -> feedback().contains("已标为已读") && list().getItems().size() == 1);
        folder(InboxActions.Filter.READ);
        assertEquals(NEWS.title(), fx(this::selected));
        run(() -> list().requestFocus());
        key(KeyCode.E, true);
        var archive = marks.poll(4, TimeUnit.SECONDS);
        assertNotNull(archive);
        assertEquals(new InboxActions.Change(NEWS, read, true, true), archive.change());
        archive.reply().completeExceptionally(new IllegalStateException("secret-body"));
        await(() -> feedback().contains("未能确认收件箱"));
        assertEquals(NEWS.title(), fx(this::selected));
        assertFalse(fx(() -> contains(scene, "secret-body")));
        click("归档");
        var retry = marks.poll(4, TimeUnit.SECONDS);
        assertNotNull(retry);
        assertEquals(archive.change(), retry.change());
        retry.reply().complete(marked(3, NEWS, archived));
        await(() -> feedback().contains("已归档") && list().getItems().isEmpty());
        folder(InboxActions.Filter.ARCHIVED);
        assertEquals(NEWS.title(), fx(this::selected));
        snapshot("workspace-archived");
        click("恢复到收件箱");
        var restore = marks.poll(4, TimeUnit.SECONDS);
        assertNotNull(restore);
        assertEquals(new InboxActions.Change(NEWS, archived, true, false), restore.change());
        restore.reply().complete(marked(4, NEWS, new InboxMark(true, false, Optional.empty(), 4)));
        await(() -> list().getItems().isEmpty() && feedback().contains("已恢复到收件箱"));
        folder(InboxActions.Filter.READ);
        click("标为未读");
        var unread = marks.poll(4, TimeUnit.SECONDS);
        assertNotNull(unread);
        unread.reply().complete(marked(5, NEWS, new InboxMark(false, false, Optional.empty(), 5)));
        await(() -> list().getItems().isEmpty() && feedback().contains("已标为未读"));
        key(KeyCode.ESCAPE, false);
        assertEquals(2, fx(() -> list().getItems().size()));
    }

    @Test
    void newerMessageRevisionWinsOverLateArchiveAndKeepsSearch() throws Exception {
        inboxActions = true;
        open(marked(1, NEWS, InboxMark.unread()));
        selectNews();
        run(() -> ((TextField) scene.lookup(".text-field")).setText("教室"));
        click("归档");
        var archive = marks.poll(4, TimeUnit.SECONDS);
        assertNotNull(archive);
        var newer = new RawItem(NEWS.key(), 2, NEWS.kind(), "新教室安排", "新版合成内容", NOW,
                Optional.empty(), RawItem.Progress.UNKNOWN);
        handle.publish(marked(4, newer, InboxMark.unread()));
        await(() -> newer.title().equals(selected()));
        archive.reply().complete(marked(2, NEWS, new InboxMark(false, true)));
        await(() -> feedback().contains("未能确认收件箱"));
        assertEquals(newer.title(), fx(this::selected));
        assertEquals("教室", fx(() -> ((TextField) scene.lookup(".text-field")).getText()));
        assertFalse(fx(() -> button(scene, "标为已读").isDisabled()));
    }

    @Test
    void followUpRetriesOriginalIntentThenOpensExistingRelationAcrossArchive() throws Exception {
        inboxActions = true;
        open(marked(1, NEWS, InboxMark.unread()));
        selectNews();
        snapshot("workspace-inbox");
        key(KeyCode.T, true);
        var main = scene;
        scene = fx(() -> find("QuietCampus · 创建跟进任务").orElseThrow().getScene());
        assertEquals(NEWS.title(), fx(() -> ((TextField) scene.lookup("#manual-title")).getText()));
        run(() -> {
            ((TextField) scene.lookup("#manual-title")).setText("确认新的答疑教室");
            ((TextField) scene.lookup("#manual-due")).setText("2026-12-30 20:00");
        });
        snapshot("workspace-follow");
        click("保存任务");
        click("保存任务");
        var change = follows.poll(4, TimeUnit.SECONDS);
        assertNotNull(change);
        assertEquals(NEWS, change.item());
        assertEquals("确认新的答疑教室", change.title());
        assertEquals(Optional.of(NOW.plusSeconds(14400)), change.due());
        assertTrue(follows.isEmpty());
        change.reply().completeExceptionally(new IllegalStateException());
        await(() -> contains(scene, "原请求重试"));
        click("重试");
        var retry = follows.poll(4, TimeUnit.SECONDS);
        assertNotNull(retry);
        assertEquals(change.id(), retry.id());
        assertEquals(change.due(), retry.due());
        var task = new Task(new UUID(5, 6), change.title(), change.due(), Task.Status.OPEN, Task.Urgency.BRIEFING,
                Task.Handler.HUMAN, List.of(NEWS.key()));
        var mark = new InboxMark(false, true, Optional.of(task.id()));
        retry.reply().complete(marked(2, NEWS, mark, task));
        scene = main;
        await(() -> feedback().contains("已关联跟进任务") && task.title().equals(selected()));
        key(KeyCode.ENTER, true);
        assertEquals(NEWS.title(), fx(this::selected));
        assertEquals(InboxActions.Filter.ARCHIVED, fx(() -> ((ChoiceBox<?>) scene.lookup("#inbox-folder")).getValue()));
        assertTrue(fx(() -> scene.getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                .map(Button.class::cast).noneMatch(button -> "创建跟进任务".equals(button.getText()))));
        key(KeyCode.T, true);
        assertEquals(task.title(), fx(this::selected));
        assertTrue(follows.isEmpty());
        assertTrue(marks.isEmpty());
        click("‹  返回上次查看");
        assertEquals(NEWS.title(), fx(this::selected));
        assertEquals(InboxActions.Filter.ARCHIVED, fx(() -> ((ChoiceBox<?>) scene.lookup("#inbox-folder")).getValue()));
        key(KeyCode.ENTER, true);
        click("编辑跟进任务");
        scene = fx(() -> find("QuietCampus · 编辑跟进任务").orElseThrow().getScene());
        run(() -> {
            ((TextField) scene.lookup("#manual-title")).setText("确认答疑地点与时间");
            ((TextField) scene.lookup("#manual-due")).clear();
        });
        click("保存任务");
        var edit = edits.poll(4, TimeUnit.SECONDS);
        assertNotNull(edit);
        assertEquals(task, edit.request().expected());
        assertTrue(edit.request().dueAt().isEmpty());
        var updated = new Task(task.id(), "确认答疑地点与时间", Optional.empty(), task.status(), task.urgency(),
                task.handler(), task.evidence());
        edit.result().complete(marked(3, NEWS, mark, updated));
        scene = main;
        await(() -> feedback().contains("跟进任务已更新") && updated.title().equals(selected()));
    }

    @Test
    void staleFollowUpDraftIsRejected() throws Exception {
        inboxActions = true;
        open(marked(1, NEWS, InboxMark.unread()));
        selectNews();
        click("创建跟进任务");
        var main = scene;
        scene = fx(() -> find("QuietCampus · 创建跟进任务").orElseThrow().getScene());
        var updated = new RawItem(NEWS.key(), 2, NEWS.kind(), "消息已更新", "", NOW,
                Optional.empty(), RawItem.Progress.UNKNOWN);
        handle.publish(marked(2, updated, InboxMark.unread()));
        await(() -> contains(main, "消息已更新"));
        click("保存任务");
        assertTrue(fx(() -> contains(scene, "原文已更新")));
        assertTrue(follows.isEmpty());
        click("放弃并返回");
        scene = main;
    }

    @Test
    void rulePreviewFollowsDraftWithoutSavingOrDisplayingStaleReplies() throws Exception {
        preview = true;
        open(data(1));
        click("设置");
        run(() -> ((TextArea) scene.lookup("#urgent-keywords")).setText("期中"));
        click("预览规则效果");
        var original = drafts.poll(3, TimeUnit.SECONDS);
        assertNotNull(original);
        assertEquals(List.of("期中"), original.settings().urgentKeywords());
        run(() -> ((TextArea) scene.lookup("#urgent-keywords")).setText("停课"));
        original.result().complete(new RulePreview(12, 2, 5, 1, 0, 4));
        await(() -> !scene.lookup("#urgent-keywords").isDisabled()
                && scene.getRoot().lookupAll(".button").stream().anyMatch(node ->
                node instanceof Button button && "预览规则效果".equals(button.getText()) && !button.isDisabled()));
        assertFalse(fx(() -> contains(scene, "12 条本地消息")));
        click("预览规则效果");
        var next = drafts.poll(3, TimeUnit.SECONDS);
        assertNotNull(next);
        assertEquals(List.of("停课"), next.settings().urgentKeywords());
        next.result().complete(new RulePreview(10, 3, 4, 2, 2, 1));
        await(() -> contains(scene, "1 条分级变化") && contains(scene, "简报 5 → 4"));
        click("放弃修改");
        assertFalse(fx(() -> contains(scene, "条分级变化")));
        click("预览规则效果");
        var failed = drafts.poll(3, TimeUnit.SECONDS);
        assertNotNull(failed);
        failed.result().completeExceptionally(new IllegalStateException("private"));
        await(() -> contains(scene, "无法预览"));
        assertFalse(fx(() -> contains(scene, "private")));
    }

    @Test
    void trustedExampleNeedsTwoSeparateGrantsAndNeverResendsAfterDisconnect() throws Exception {
        var now = new AtomicReference<>(NOW);
        clock = ((InstantSource) now::get).withZone(CLOCK.getZone());
        extension = new SyntheticExtension(NOW.plusSeconds(60));
        open(data(1));
        handle.markOffline();
        click("设置");
        assertTrue(fx(() -> contains(scene, "加载将运行任意本机代码，仅选择已审阅的可信示例")));
        click("选择示例 JAR");
        choice = Path.of("other.txt").toAbsolutePath();
        click("选择示例 JAR");
        assertEquals(0, extension.inspections.get());
        choice = Path.of("example.jar").toAbsolutePath();
        click("选择示例 JAR");
        await(() -> contains(scene, extension.review.sha256()) && contains(scene, "12345 字节"));
        snapshot("extension-review");
        click("确认加载示例");
        assertEquals(0, extension.openings.get());
        run(() -> ((CheckBox) scene.lookup("#extension-consent")).fire());
        click("今日");
        click("设置");
        assertNull(fx(() -> scene.lookup("#extension-consent")));
        click("选择示例 JAR");
        await(() -> scene.lookup("#extension-consent") != null);
        assertTrue(fx(() -> button(scene, "确认加载示例").isDisabled()));
        run(() -> ((CheckBox) scene.lookup("#extension-consent")).fire());
        click("确认加载示例");
        await(() -> contains(scene, "仅输入") && contains(scene, "仅输出") && contains(scene, "输入与输出"));
        assertEquals(1, extension.openings.get());
        assertEquals(0, extension.syncs.get());
        click("同步示例");
        await(() -> contains(scene, "已同步 1 条"));
        snapshot("extension-providers");
        extension.action = "other.action";
        click("准备模拟归档");
        await(() -> feedback().contains("未能取得有效"));
        extension.action = "offline.archive";
        click("准备模拟归档");
        await(() -> contains(scene, "material-1"));
        click("确认模拟归档");
        assertEquals(0, extension.attempts.get());
        run(() -> ((CheckBox) scene.lookup("#extension-consent")).fire());
        now.set(NOW.plusSeconds(60));
        click("确认模拟归档");
        await(() -> feedback().contains("已过期"));
        assertEquals(0, extension.attempts.get());
        extension.expires = NOW.plusSeconds(120);
        click("准备模拟归档");
        await(() -> contains(scene, "material-1"));
        snapshot("extension-proposal");
        run(() -> ((CheckBox) scene.lookup("#extension-consent")).fire());
        click("确认模拟归档");
        await(() -> feedback().contains("未能确认") && contains(scene, "结果未确认"));
        assertFalse(fx(() -> contains(scene, "private-path")));
        assertEquals(0, extension.reads.get());
        click("读取扩展状态");
        await(() -> feedback().contains("已读取扩展状态"));
        assertTrue(fx(() -> contains(scene, "结果未确认")));
        click("只读核验");
        await(() -> feedback().contains("已读取核验结果"));
        assertTrue(fx(() -> contains(scene, "结果未确认")));
        click("只读核验");
        await(() -> contains(scene, "已确认模拟归档"));
        assertEquals(2, extension.reads.get());
        assertEquals(1, extension.attempts.get());
        assertEquals(1, extension.syncs.get());
        assertEquals(1, extension.openings.get());
        assertTrue(calls.isEmpty());
    }

    @Test
    void healthAndBackupRequireExplicitChoiceAndReceiptAndDoNotExposeFailure() throws Exception {
        health = true;
        open(data(1));
        click("设置");
        assertTrue(fx(() -> contains(scene, "丢失原绑定后无法解密")));
        assertTrue(inspections.isEmpty() && exports.isEmpty() && choices == 0);
        click("检查本地工作区");
        var check = inspections.poll(4, TimeUnit.SECONDS);
        assertNotNull(check);
        assertTrue(fx(() -> button(scene, "导出密文备份").isDisabled()));
        check.complete(new WorkspaceHealth(98304, 3, 21, 2));
        await(() -> contains(scene, "98,304 字节") && contains(scene, "未决动作 2"));
        assertTrue(fx(() -> contains(scene, "来源 3") && contains(scene, "任务 21")));
        snapshot("workspace-health");
        click("检查本地工作区");
        var retry = inspections.poll(4, TimeUnit.SECONDS);
        assertNotNull(retry);
        retry.completeExceptionally(new IllegalStateException("private-name"));
        await(() -> feedback().contains("检查失败"));
        assertTrue(fx(() -> contains(scene, "98,304 字节") && !contains(scene, "private-name")));
        click("导出密文备份");
        assertEquals(1, choices);
        assertTrue(exports.isEmpty());
        choice = Path.of("synthetic-example.backup").toAbsolutePath();
        click("导出密文备份");
        assertTrue(fx(() -> contains(scene, choice.getFileName().toString())));
        click("取消导出");
        assertTrue(exports.isEmpty());
        click("导出密文备份");
        click("任务");
        click("设置");
        assertFalse(fx(() -> contains(scene, choice.getFileName().toString())));
        assertTrue(exports.isEmpty());
        click("导出密文备份");
        click("确认导出");
        var failed = exports.poll(4, TimeUnit.SECONDS);
        assertNotNull(failed);
        assertEquals(choice, failed.path());
        assertFalse(fx(() -> feedback().contains("已导出密文备份")));
        failed.receipt().completeExceptionally(new java.nio.file.FileAlreadyExistsException("private-name"));
        await(() -> feedback().contains("未占用"));
        assertFalse(fx(() -> contains(scene, "private-name")));
        choice = Path.of("synthetic-fresh.backup").toAbsolutePath();
        click("导出密文备份");
        click("确认导出");
        var saved = exports.poll(4, TimeUnit.SECONDS);
        assertNotNull(saved);
        assertEquals(choice, saved.path());
        saved.receipt().complete(null);
        await(() -> feedback().contains("已导出密文备份，不含密钥"));
        assertTrue(exports.isEmpty() && inspections.isEmpty() && calls.isEmpty());
    }

    @Test
    void readOnlyHostDoesNotShowActions() throws Exception {
        readOnly = true;
        open(data(1, OPEN));
        click("任务");
        assertTrue(fx(() -> scene.getRoot().lookupAll(".change-status").isEmpty()));
        key(KeyCode.F5, false);
        assertTrue(calls.isEmpty());
        click("收件箱");
        key(KeyCode.M, true);
        key(KeyCode.E, true);
        key(KeyCode.T, true);
        assertTrue(marks.isEmpty() && follows.isEmpty());
        click("设置");
        assertNull(fx(() -> scene.lookup("#workspace-backup")));
        assertNull(fx(() -> scene.lookup("#extensions")));
        click("退出");
        handle.closed().toCompletableFuture().get(5, TimeUnit.SECONDS);
    }

    private void snapshot(String name) throws Exception {
        if (!Boolean.getBoolean("qc.checkImages")) {
            return;
        }
        var buffered = fx(() -> {
            var image = scene.snapshot(null);
            int width = (int) image.getWidth();
            int height = (int) image.getHeight();
            int[] pixels = new int[width * height];
            image.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
            var copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            copy.setRGB(0, 0, width, height, pixels, 0, width);
            return copy;
        });
        var path = Files.createDirectories(Path.of("target-desktop", "ui-checks")).resolve(name + ".png");
        ImageIO.write(buffered, "png", path.toFile());
    }
}
