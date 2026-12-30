package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.PixelFormat;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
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
import java.time.Instant;
import java.time.InstantSource;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** 需显示环境，显式指定 -Dtest=InboxViewChecks 运行。所有事件及可选渲染都限定在合成窗口内。 */
class InboxViewChecks {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Clock CLOCK = Clock.fixed(LocalDate.of(2026, 12, 30).atTime(16, 0).atZone(ZONE).toInstant(), ZONE);
    private static final SourceState CURRENT = state(SourceState.Status.CURRENT);
    private static final String LONG_TITLE = "测试中文长标题自动换行、保留全部内容".repeat(4);
    private static final String LONG_BODY = "离线合成样本，标题和内容可以随窗口宽度换行。".repeat(40);
    private static final RawItem REPORT = item("提交实验报告", "整理本周的实验数据，附上结果分析和复现步骤。",
            RawItem.Kind.ASSIGNMENT, 6);
    private static final RawItem NOTICE = item("答疑教室调整", "本周答疑改在研讨室进行。",
            RawItem.Kind.ANNOUNCEMENT, 0);
    private static final RawItem QUIZ = item("完成章节自测", "复习本章的基本概念，完成课后自测。",
            RawItem.Kind.QUIZ, 50);
    private static final Agenda DEMO = Agenda.single(List.of(REPORT, NOTICE, QUIZ), CURRENT);

    private Scene scene;
    private InboxView view;
    private final Map<String, BufferedImage> previews = new HashMap<>();
    private final LinkedBlockingQueue<Change> requests = new LinkedBlockingQueue<>();
    private final LinkedBlockingQueue<CompletableFuture<List<Task>>> reads = new LinkedBlockingQueue<>();
    private final LinkedBlockingQueue<Boolean> receipts = new LinkedBlockingQueue<>();

    private record Change(Task task, Task.Status target, CompletableFuture<Task> future) {
        void complete() {
            future.complete(new Task(task.id(), task.title(), task.dueAt(), target, task.urgency(),
                    task.handler(), task.evidence()));
        }
    }

    @BeforeAll
    static void startup() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll
    static void shutdown() {
        Platform.exit();
    }

    private static SourceState state(SourceState.Status status) {
        return new SourceState(1, Optional.empty(), status, Optional.of(CLOCK.instant()));
    }

    private static RawItem item(String title, String body, RawItem.Kind kind, int hours) {
        return new RawItem(new ItemKey(Agenda.DEMO, title), 1, kind, title, body, CLOCK.instant(),
                hours == 0 ? Optional.empty() : Optional.of(CLOCK.instant().plusSeconds(3600L * hours)),
                hours == 0 ? RawItem.Progress.UNKNOWN : RawItem.Progress.OPEN);
    }

    private void check(Agenda agenda, int width, int height, Runnable actions) throws Exception {
        check(agenda, CLOCK, width, height, actions);
    }

    private void check(Agenda agenda, Clock clock, int width, int height, Runnable actions) throws Exception {
        onFx(() -> {
            show(new InboxView(agenda, clock, width, height));
            actions.run();
        });
    }

    private void show(InboxView content) {
        view = content;
        scene = view.scene();
        var window = new Stage();
        window.setOpacity(0);
        window.setScene(scene);
        window.show();
        var scale = System.getProperty("glass.win.uiScale");
        if (scale != null) {
            assertEquals(Double.parseDouble(scale), window.getOutputScaleX(), 0.01);
            assertEquals(Double.parseDouble(scale), window.getOutputScaleY(), 0.01);
        }
        layout();
    }

    @AfterEach
    void finish() throws Exception {
        close();
        if (!previews.isEmpty()) {
            var directory = Files.createDirectories(Path.of("target-desktop", "ui-checks"));
            for (var entry : previews.entrySet()) {
                ImageIO.write(entry.getValue(), "png", directory.resolve(entry.getKey() + ".png").toFile());
            }
        }
    }

    private void close() throws Exception {
        onFx(() -> {
            if (scene != null && scene.getWindow() != null) {
                scene.getWindow().hide();
            }
        });
    }

    private void onFx(Runnable action) throws Exception {
        var work = new FutureTask<>(action, null);
        Platform.runLater(work);
        work.get(15, TimeUnit.SECONDS);
    }

    private void resizeWindow(int width) throws Exception {
        var resized = new CountDownLatch(1);
        onFx(() -> {
            scene.widthProperty().addListener((property, old, value) -> {
                if ((width < 800) == (value.doubleValue() < 800)) {
                    resized.countDown();
                }
            });
            scene.getWindow().setWidth(width);
        });
        assertTrue(resized.await(5, TimeUnit.SECONDS), "Window did not cross the layout threshold");
        onFx(this::layout);
    }

    private void layout() {
        scene.getRoot().applyCss();
        scene.getRoot().layout();
    }

    private void key(KeyCode key, boolean control) {
        Event.fireEvent(scene.getFocusOwner(), new KeyEvent(KeyEvent.KEY_PRESSED,
                "", key.getName(), key, false, control, false, false));
        layout();
    }

    private ListView<?> list() {
        return (ListView<?>) scene.lookup(".list-view");
    }

    private String title() {
        return ((Label) scene.lookup("#detail-title")).getText();
    }

    private boolean hasLabel(String text) {
        return scene.getRoot().lookupAll(".label").stream()
                .anyMatch(node -> node instanceof Label label && text.equals(label.getText()));
    }

    @Test
    void keyboardSearchClearSelectionDetailsNavigationAndTheme() throws Exception {
        check(DEMO, 1050, 710, () -> {
            assertSame(list(), scene.getFocusOwner());
            assertEquals(REPORT.title(), title());
            assertTrue(hasLabel("模拟数据"));
            snapshot("today");
            key(KeyCode.DOWN, false);
            assertEquals(QUIZ.title(), title());
            key(KeyCode.ENTER, false);
            assertInstanceOf(ScrollPane.class, scene.getFocusOwner());
            key(KeyCode.ESCAPE, false);
            assertSame(list(), scene.getFocusOwner());
            key(KeyCode.F, true);
            var search = assertInstanceOf(TextField.class, scene.getFocusOwner());
            search.setText("研讨室");
            assertEquals(1, list().getItems().size());
            assertEquals(NOTICE.title(), title());
            key(KeyCode.ENTER, false);
            assertSame(list(), scene.getFocusOwner());
            var filter = (CheckBox) scene.lookup(".check-box");
            filter.fire();
            assertTrue(list().getItems().isEmpty());
            assertNull(scene.lookup("#detail-title"));
            key(KeyCode.ESCAPE, false);
            assertEquals("", search.getText());
            assertFalse(filter.isSelected());
            assertEquals(3, list().getItems().size());
            assertEquals(REPORT.title(), title());
            key(KeyCode.DIGIT2, true);
            assertTrue(hasLabel("收件箱"));
            key(KeyCode.D, true);
            assertTrue(scene.getRoot().getPseudoClassStates().contains(PseudoClass.getPseudoClass("dark")));
            snapshot("inbox-dark");
            key(KeyCode.DIGIT3, true);
            assertTrue(hasLabel("来源状态"));
            assertTrue(hasLabel("模拟数据"));
            key(KeyCode.ESCAPE, false);
            assertSame(list(), scene.getFocusOwner());
            assertTrue(hasLabel("收件箱"));
            key(KeyCode.DIGIT1, true);
            view.verifyDemo();
        });
    }

    @Test
    void narrowWindowWrapsLongChineseTitleAndScrollsBody() throws Exception {
        var longItem = item(LONG_TITLE, LONG_BODY, RawItem.Kind.MESSAGE, 0);
        check(Agenda.single(List.of(longItem), state(SourceState.Status.LOGIN_REQUIRED)), 380, 480, () -> {
            assertNull(scene.lookup("#detail-title"));
            snapshot("compact");
            key(KeyCode.ENTER, false);
            var detail = assertInstanceOf(ScrollPane.class, scene.getFocusOwner());
            assertEquals(LONG_TITLE, title());
            assertTrue(((Label) scene.lookup("#detail-title")).getHeight() > 70);
            assertTrue(detail.getContent().getBoundsInLocal().getHeight() > detail.getViewportBounds().getHeight());
            assertTrue(detail.getContent().getBoundsInLocal().getWidth() <= detail.getViewportBounds().getWidth() + 1);
            snapshot("compact-detail");
            key(KeyCode.ESCAPE, false);
            assertSame(list(), scene.getFocusOwner());
            key(KeyCode.DIGIT3, true);
            assertTrue(hasLabel("登录已失效 · 显示已有的 1 条记录"));
            snapshot("compact-sources");
        });
    }

    @Test
    void healthViewDoesNotDependOnFiltersOrAssumeSuccess() throws Exception {
        var states = Map.of(Agenda.DEMO, state(SourceState.Status.UNAVAILABLE),
                new SourceKey("demo", "离线", "资料区"), CURRENT,
                new SourceKey("demo", "离线", "合成班级"), SourceState.initial(),
                new SourceKey("demo", "离线", "日程"), state(SourceState.Status.MORE));
        check(new Agenda(List.of(REPORT), List.of(), states), 820, 610, () -> {
            key(KeyCode.F, true);
            ((TextField) scene.getFocusOwner()).setText("没有匹配项");
            assertTrue(list().getItems().isEmpty());
            key(KeyCode.DIGIT3, true);
            assertTrue(hasLabel("同步失败 · 显示已有的 1 条记录"));
            assertTrue(hasLabel("已同步，暂无记录"));
            assertTrue(hasLabel("尚未同步 · 暂无可用记录"));
            assertTrue(hasLabel("仍有记录待读取 · 暂无可用记录"));
            snapshot("sources");
            key(KeyCode.F, true);
            assertTrue(list().getItems().isEmpty());
            ((Button) scene.lookup(".text-button")).fire();
            assertEquals(REPORT.title(), title());
        });
    }

    @Test
    void taskShowsLocalStatusAndOriginalProgressSeparately() throws Exception {
        var task = new Task(new UUID(0, 1), "核对安排", REPORT.dueAt(), Task.Status.NEEDS_CONFIRMATION,
                Task.Urgency.URGENT, Task.Handler.HUMAN, List.of(REPORT.key(), NOTICE.key()));
        var agenda = new Agenda(List.of(REPORT, NOTICE), List.of(task), Map.of(Agenda.DEMO, CURRENT));
        check(agenda, 800, 610, () -> {
            assertEquals(1, list().getItems().size());
            assertEquals(task.title(), title());
            assertNull(scene.lookup(".change-status"));
            assertTrue(hasLabel("本地状态    待确认"));
            assertTrue(hasLabel(REPORT.body()));
            assertTrue(hasLabel(NOTICE.body()));
            snapshot("task");
            key(KeyCode.DIGIT2, true);
            assertEquals(2, list().getItems().size());
        });
    }

    @Test
    void smokeWithThreeRecordsAndTwoLinkedTasks() throws Exception {
        var first = new Task(new UUID(0, 1), REPORT.title(), REPORT.dueAt(), Task.Status.OPEN,
                Task.Urgency.URGENT, Task.Handler.HUMAN, List.of(REPORT.key()));
        var second = new Task(new UUID(0, 2), QUIZ.title(), QUIZ.dueAt(), Task.Status.OPEN,
                Task.Urgency.UNASSESSED, Task.Handler.HUMAN, List.of(QUIZ.key()));
        var agenda = new Agenda(List.of(REPORT, NOTICE, QUIZ), List.of(first, second), Map.of(Agenda.DEMO, CURRENT));
        check(agenda, 1050, 710, () -> {
            assertEquals(3, list().getItems().size());
            assertNull(scene.lookup(".change-status"));
            snapshot("linked-today");
            view.verifyDemo();
            layout();
            assertTrue(scene.getRoot().lookupAll(".button").stream().map(Button.class::cast)
                    .noneMatch(button -> button.getText().startsWith("刷新本地任务")));
            assertEquals(3, list().getItems().size());
            snapshot("linked-inbox");
        });
    }

    @Test
    void resizingKeepsSearchAndTheSelectedDetail() throws Exception {
        try {
            onFx(() -> {
                view = new InboxView(DEMO, CLOCK, 890, 550);
                scene = view.scene();
                var stage = new Stage();
                stage.setOpacity(0);
                stage.setScene(scene);
                stage.show();
                key(KeyCode.F, true);
                ((TextField) scene.getFocusOwner()).setText("测验");
            });
            resizeWindow(470);
            onFx(() -> {
                var search = assertInstanceOf(TextField.class, scene.getFocusOwner());
                assertEquals("测验", search.getText());
                key(KeyCode.DOWN, false);
                key(KeyCode.ENTER, false);
                assertEquals(QUIZ.title(), title());
            });
            resizeWindow(920);
            onFx(() -> {
                assertEquals(QUIZ.title(), title());
                assertInstanceOf(ScrollPane.class, scene.getFocusOwner());
                assertEquals(1, list().getItems().size());
            });
            resizeWindow(460);
            onFx(() -> {
                assertInstanceOf(ScrollPane.class, scene.getFocusOwner());
                assertEquals(QUIZ.title(), title());
                key(KeyCode.ESCAPE, false);
                assertSame(list(), scene.getFocusOwner());
            });
        } finally {
            close();
        }
    }

    @Test
    void timeChangeDoesNotReplaceTheOpenBriefingWithAnotherItem() throws Exception {
        var time = new AtomicReference<>(CLOCK.instant());
        var clock = ((InstantSource) time::get).withZone(ZONE);
        check(DEMO, clock, 460, 510, () -> {
            time.set(REPORT.dueAt().orElseThrow());
            view.tick();
            layout();
            key(KeyCode.ENTER, false);
            assertTrue(hasLabel("已过截止"));
            key(KeyCode.ESCAPE, false);
            key(KeyCode.END, false);
            key(KeyCode.ENTER, false);
            assertEquals(NOTICE.title(), title());
            time.set(Instant.parse("2026-12-30T16:00:00Z"));
            view.tick();
            layout();
            assertNull(scene.lookup("#detail-title"));
            assertSame(list(), scene.getFocusOwner());
            assertEquals(2, list().getItems().size());
            key(KeyCode.DIGIT2, true);
            assertEquals(3, list().getItems().size());
        });
    }

    @Test
    void aDeadlineCanEnterAnInitiallyEmptySearchWhileTheWindowIsOpen() throws Exception {
        var time = new AtomicReference<>(CLOCK.instant());
        var clock = ((InstantSource) time::get).withZone(ZONE);
        check(DEMO, clock, 880, 600, () -> {
            key(KeyCode.F, true);
            var search = (TextField) scene.getFocusOwner();
            search.setText("已过截止");
            layout();
            assertTrue(list().getItems().isEmpty());
            assertTrue(hasLabel("未找到匹配项"));
            time.set(REPORT.dueAt().orElseThrow());
            view.tick();
            layout();
            assertSame(search, scene.getFocusOwner());
            assertEquals(1, list().getItems().size());
            assertEquals(REPORT.title(), title());
            time.set(CLOCK.instant());
            view.tick();
            layout();
            assertTrue(list().getItems().isEmpty());
            assertNull(scene.lookup("#detail-title"));
        });
    }

    @Test
    void failedEmptySourceStillExplainsWhatToCheck() throws Exception {
        check(Agenda.single(List.of(), state(SourceState.Status.UNAVAILABLE)), 910, 510, () -> {
            assertTrue(hasLabel("同步失败 · 暂无可用记录"));
            assertTrue(hasLabel("请检查网络和来源可用性，稍后再同步。"));
            assertFalse(hasLabel("选择一条事项查看详情"));
            snapshot("empty-failure");
        });
    }

    @Test
    void drillIntoStaleSourceAndClearFiltersWithoutLeakingAnotherAccount() throws Exception {
        var other = new SourceKey("demo", "另一个账号", "class");
        var duplicateId = new RawItem(new ItemKey(other, REPORT.key().localId()), 3, REPORT.kind(),
                "其他来源的报告", REPORT.body(), CLOCK.instant(), REPORT.dueAt(), REPORT.progress());
        var agenda = new Agenda(List.of(REPORT, duplicateId), List.of(),
                Map.of(Agenda.DEMO, state(SourceState.Status.UNAVAILABLE), other, CURRENT));
        check(agenda, 910, 610, () -> {
            key(KeyCode.F, true);
            ((TextField) scene.getFocusOwner()).setText("其他来源");
            assertEquals("其他来源的报告", title());
            key(KeyCode.DIGIT3, true);
            ((Button) scene.lookup(".text-button")).fire();
            layout();
            assertEquals(1, list().getItems().size());
            assertEquals(REPORT.title(), title());
            assertTrue(hasLabel("仅看    演示课程"));
            assertTrue(hasLabel("同步失败，请在原平台核对最新安排。"));
            snapshot("source-filter");
            key(KeyCode.ESCAPE, false);
            assertEquals(2, list().getItems().size());
            assertSame(scene.lookup(".text-field"), scene.getFocusOwner());
        });
    }

    private void openEditable(int width) throws Exception {
        openEditable(width, 710, false);
    }

    private void openEditable(int width, int height, boolean reloadable) throws Exception {
        var report = new Task(new UUID(0, 1), REPORT.title(), REPORT.dueAt(), Task.Status.OPEN,
                Task.Urgency.BRIEFING, Task.Handler.HUMAN, List.of(REPORT.key()));
        var quiz = new Task(new UUID(0, 2), QUIZ.title(), QUIZ.dueAt(), Task.Status.OPEN,
                Task.Urgency.BRIEFING, Task.Handler.HUMAN, List.of(QUIZ.key()));
        var agenda = new Agenda(List.of(REPORT, NOTICE, QUIZ), List.of(report, quiz), Map.of(Agenda.DEMO, CURRENT));
        onFx(() -> {
            var commands = new TaskCommands() {
                @Override
                public CompletionStage<Task> apply(Task task, Task.Status target) {
                    assertFalse(Platform.isFxApplicationThread());
                    var change = new Change(task, target, new CompletableFuture<>());
                    requests.add(change);
                    return change.future().minimalCompletionStage();
                }

                @Override
                public CompletionStage<List<Task>> reload() {
                    assertFalse(Platform.isFxApplicationThread());
                    var result = new CompletableFuture<List<Task>>();
                    reads.add(result);
                    return result.minimalCompletionStage();
                }
            };
            show(new InboxView(agenda, CLOCK, width, height, reloadable ? commands : commands::apply));
            var notice = (HBox) scene.lookup(".notification");
            notice.getChildren().addListener((ListChangeListener<Node>) change -> {
                if (notice.getChildren().size() > 1) {
                    receipts.add(true);
                }
            });
        });
    }

    private Button buttonStartingWith(String prefix) {
        return scene.getRoot().lookupAll(".button").stream().map(Button.class::cast)
                .filter(button -> button.isVisible() && button.getText().startsWith(prefix)).findFirst().orElseThrow();
    }

    private CompletableFuture<List<Task>> read() throws InterruptedException {
        var reply = reads.poll(5, TimeUnit.SECONDS);
        assertNotNull(reply);
        return reply;
    }

    private Task refreshed(long id, String title, Task.Status status) {
        var record = id == 1 ? REPORT : QUIZ;
        return new Task(new UUID(0, id), title, record.dueAt(), status, Task.Urgency.UNASSESSED,
                Task.Handler.HUMAN, List.of(record.key()));
    }

    private void taskPage() {
        key(KeyCode.DIGIT2, true);
        buttonStartingWith("本地任务").fire();
        layout();
    }

    @Test
    void refreshPreservesTheLatestSelectionAndFiltersAfterReorder() throws Exception {
        openEditable(940, 630, true);
        onFx(() -> {
            taskPage();
            ((CheckBox) scene.lookup(".check-box")).fire();
            key(KeyCode.F, true);
            ((TextField) scene.getFocusOwner()).setText("演示课程");
            key(KeyCode.ENTER, false);
            assertEquals(REPORT.title(), title());
            buttonStartingWith("刷新本地任务").fire();
            assertTrue(buttonStartingWith("刷新本地任务").isDisabled());
            assertTrue(edit().isDisabled());
            key(KeyCode.F5, false);
            key(KeyCode.DOWN, false);
            assertEquals(QUIZ.title(), title());
            assertTrue(edit().isDisabled());
            edit().fire();
        });
        read().complete(List.of(refreshed(2, "更新后的任务", Task.Status.OPEN),
                refreshed(1, "另一个任务", Task.Status.COMPLETED)));
        receive();
        onFx(() -> {
            assertTrue(reads.isEmpty());
            assertTrue(requests.isEmpty());
            assertEquals("更新后的任务", title());
            assertEquals(0, list().getSelectionModel().getSelectedIndex());
            assertTrue(((CheckBox) scene.lookup(".check-box")).isSelected());
            assertEquals("演示课程", ((TextField) scene.lookup(".text-field")).getText());
            assertFalse(edit().isDisabled());
            assertFalse(buttonStartingWith("刷新本地任务").isDisabled());
            assertTrue(hasLabel("已刷新本地任务    ·    共 2 项"));
            snapshot("reloaded");
            buttonStartingWith("来源记录").fire();
            assertEquals(REPORT.title(), title());
            assertTrue(hasLabel("来源进度    待处理"));
            assertTrue(hasLabel("另一个任务    ·    已完成    ·    今天  22:00 截止"));
        });
    }

    @Test
    void f5AfterConflictKeepsTheOriginalOnFailureAndAllowsRetry() throws Exception {
        openEditable(930, 610, true);
        onFx(() -> {
            taskPage();
            edit().fire();
            assertTrue(buttonStartingWith("刷新本地任务").isDisabled());
            key(KeyCode.F5, false);
        });
        request().future().completeExceptionally(new ConcurrentModificationException());
        receive();
        String conflict = "任务已在别处变动。按 F5 或在收件箱的本地任务页选择“刷新本地任务”。";
        onFx(() -> {
            assertTrue(reads.isEmpty());
            assertTrue(hasLabel(conflict));
            assertTrue(hasLabel("保存未确认，F5 刷新本地任务    ·    " + REPORT.title()));
            key(KeyCode.F, true);
            ((TextField) scene.getFocusOwner()).setText(REPORT.title());
            key(KeyCode.F5, false);
        });
        read().completeExceptionally(new IllegalStateException("synthetic-only"));
        receive();
        onFx(() -> {
            assertTrue(hasLabel(conflict));
            assertTrue(hasLabel("刷新本地任务失败，已保留原列表。按 F5 重试。"));
            assertEquals(REPORT.title(), title());
            assertFalse(edit().isDisabled());
            assertSame(scene.lookup(".text-field"), scene.getFocusOwner());
            assertEquals(1, list().getItems().size());
            key(KeyCode.F5, false);
        });
        read().complete(List.of(refreshed(1, "提交实验报告 · 新标题", Task.Status.COMPLETED)));
        receive();
        onFx(() -> {
            assertFalse(hasLabel(conflict));
            assertEquals("提交实验报告 · 新标题", title());
            assertEquals("重新打开", edit().getText());
            assertEquals("本地任务  1", buttonStartingWith("本地任务").getText());
            assertEquals(REPORT.title(), ((TextField) scene.getFocusOwner()).getText());
        });
    }

    @Test
    void compactReloadCanRemoveAndRepopulateAllTasks() throws Exception {
        openEditable(380, 480, true);
        onFx(() -> {
            taskPage();
            snapshot("compact-reload");
            key(KeyCode.ENTER, false);
            assertEquals(REPORT.title(), title());
            key(KeyCode.F5, false);
        });
        read().complete(List.of());
        receive();
        onFx(() -> {
            assertNull(scene.lookup("#detail-title"));
            assertSame(list(), scene.getFocusOwner());
            assertTrue(list().getItems().isEmpty());
            assertEquals("本地任务  0", buttonStartingWith("本地任务").getText());
            assertTrue(hasLabel("暂无本地任务"));
            snapshot("compact-reload-empty");
            buttonStartingWith("刷新本地任务").fire();
        });
        read().complete(List.of(refreshed(4, "新增自测", Task.Status.OPEN)));
        receive();
        onFx(() -> {
            assertEquals(1, list().getItems().size());
            key(KeyCode.ENTER, false);
            assertEquals("新增自测", title());
            key(KeyCode.DIGIT3, true);
            assertTrue(hasLabel("本地记录 3 条    ·    上次成功  2026-12-30 16:00"));
        });
    }

    @Test
    void reloadDoesNotChangeReadOnlyOrSaveOnlyEntrypoints() throws Exception {
        openEditable(900);
        onFx(() -> {
            taskPage();
            assertTrue(scene.getRoot().lookupAll(".button").stream().map(Button.class::cast)
                    .noneMatch(button -> button.getText().startsWith("刷新本地任务")));
            key(KeyCode.F5, false);
            assertTrue(reads.isEmpty());
            assertFalse(edit().isDisabled());
        });
    }

    private Button edit() {
        return assertInstanceOf(Button.class, scene.lookup(".change-status"));
    }

    private Change request() throws InterruptedException {
        var change = requests.poll(5, TimeUnit.SECONDS);
        assertNotNull(change);
        return change;
    }

    private void receive() throws Exception {
        assertNotNull(receipts.poll(5, TimeUnit.SECONDS), "Missing UI feedback");
        onFx(this::layout);
    }

    private void viewSavedTask() {
        scene.getRoot().lookupAll(".notification .button").stream().map(Button.class::cast)
                .filter(button -> button.getText().equals("查看任务")).findFirst().orElseThrow().fire();
        layout();
    }

    @Test
    void completeThenReopenOnlyChangesTheLocalTask() throws Exception {
        openEditable(1050);
        onFx(() -> {
            assertEquals(3, list().getItems().size());
            assertEquals("标记完成", edit().getText());
            assertTrue(hasLabel("仅修改本地任务，不影响平台"));
            snapshot("editable");
            edit().fire();
            edit().fire();
            assertTrue(edit().isDisabled());
            assertTrue(hasLabel("本地状态    待处理"));
        });
        var saved = request();
        assertEquals(Task.Status.COMPLETED, saved.target());
        saved.complete();
        receive();
        onFx(() -> {
            assertEquals(2, list().getItems().size());
            assertTrue(requests.isEmpty());
            assertTrue(hasLabel("本地已完成    ·    " + REPORT.title()));
            snapshot("completed");
            viewSavedTask();
            assertEquals(REPORT.title(), title());
            assertEquals("重新打开", edit().getText());
            assertTrue(hasLabel("本地状态    已完成"));
            assertTrue(hasLabel("演示课程    ·    来源进度  待处理"));
            snapshot("reopen");
            edit().fire();
        });
        var reopen = request();
        assertEquals(saved.task().id(), reopen.task().id());
        assertEquals(Task.Status.COMPLETED, reopen.task().status());
        assertEquals(Task.Status.OPEN, reopen.target());
        reopen.complete();
        receive();
        onFx(() -> {
            assertEquals(REPORT.title(), title());
            assertEquals("标记完成", edit().getText());
            key(KeyCode.DIGIT1, true);
            assertEquals(3, list().getItems().size());
            view.verifyDemo();
            assertNull(scene.lookup(".change-status"));
            assertTrue(requests.isEmpty());
        });
    }

    @Test
    void pendingTaskKeepsItsOwnButtonDisabledAndCannotStealTheSelection() throws Exception {
        openEditable(880);
        onFx(() -> {
            edit().fire();
            list().requestFocus();
            key(KeyCode.DOWN, false);
            assertFalse(edit().isDisabled());
            key(KeyCode.UP, false);
            assertTrue(edit().isDisabled());
            key(KeyCode.DOWN, false);
            key(KeyCode.F, true);
            ((TextField) scene.getFocusOwner()).setText("测验");
            assertEquals(QUIZ.title(), title());
        });
        request().complete();
        receive();
        onFx(() -> {
            assertEquals(QUIZ.title(), title());
            assertEquals("测验", ((TextField) scene.getFocusOwner()).getText());
            assertEquals(1, list().getItems().size());
            assertFalse(edit().isDisabled());
            key(KeyCode.ESCAPE, false);
            assertEquals(2, list().getItems().size());
        });
    }

    @Test
    void failureKeepsOriginalDetailsAndAllowsRetryFromNarrowLayout() throws Exception {
        openEditable(410);
        onFx(() -> {
            key(KeyCode.ENTER, false);
            edit().fire();
        });
        request().future().completeExceptionally(new IllegalStateException("synthetic-exception-detail"));
        receive();
        onFx(() -> {
            assertEquals("标记完成", edit().getText());
            assertFalse(edit().isDisabled());
            assertTrue(hasLabel("未确认保存，已保留原状态    ·    " + REPORT.title()));
            assertTrue(hasLabel("本地状态    待处理"));
            assertFalse(hasLabel("synthetic-exception-detail"));
            snapshot("save-failure");
            edit().fire();
        });
        request().complete();
        receive();
        onFx(() -> {
            assertSame(list(), scene.getFocusOwner());
            assertEquals(2, list().getItems().size());
            viewSavedTask();
            assertEquals("重新打开", edit().getText());
        });
    }

    @Test
    void closedWindowIgnoresLateCompletion() throws Exception {
        openEditable(910);
        onFx(() -> edit().fire());
        var pending = request();
        close();
        pending.complete();
        onFx(() -> {
            assertTrue(receipts.isEmpty());
            assertTrue(hasLabel("本地状态    待处理"));
        });
    }

    @Test
    void reverseRepliesPreserveEachTasksOwnProgressAndConflictExplanation() throws Exception {
        openEditable(920);
        onFx(() -> {
            edit().fire();
            list().requestFocus();
            key(KeyCode.DOWN, false);
            edit().fire();
            assertTrue(edit().isDisabled());
        });
        var first = request();
        var second = request();
        assertEquals(REPORT.title(), first.task().title());
        assertEquals(QUIZ.title(), second.task().title());
        second.future().completeExceptionally(new ConcurrentModificationException("synthetic-only"));
        receive();
        first.complete();
        receive();
        onFx(() -> {
            assertEquals(2, list().getItems().size());
            assertEquals(QUIZ.title(), title());
            assertTrue(hasLabel("任务已在别处变动，请重新启动演示，核对最新状态。"));
            assertFalse(hasLabel("synthetic-only"));
            assertFalse(edit().isDisabled());
            viewSavedTask();
            assertEquals(REPORT.title(), title());
            assertEquals("重新打开", edit().getText());
            assertFalse(hasLabel("任务已在别处变动，请重新启动演示，核对最新状态。"));
        });
    }

    @Test
    void keyboardCanReachTheActionAndEscapeBackWithoutLosingTheQuery() throws Exception {
        openEditable(940);
        onFx(() -> {
            key(KeyCode.F, true);
            var query = assertInstanceOf(TextField.class, scene.getFocusOwner());
            query.setText("报告");
            key(KeyCode.ENTER, false);
            key(KeyCode.ENTER, false);
            key(KeyCode.TAB, false);
            assertSame(edit(), scene.getFocusOwner());
            key(KeyCode.ESCAPE, false);
            assertSame(list(), scene.getFocusOwner());
            assertEquals("报告", query.getText());
            key(KeyCode.ENTER, false);
            key(KeyCode.TAB, false);
            key(KeyCode.SPACE, false);
            Event.fireEvent(scene.getFocusOwner(), new KeyEvent(KeyEvent.KEY_RELEASED,
                    "", "Space", KeyCode.SPACE, false, false, false, false));
            assertTrue(edit().isDisabled());
        });
        request().complete();
        receive();
        onFx(() -> {
            assertTrue(list().getItems().isEmpty());
            assertNull(scene.lookup("#detail-title"));
            assertTrue(hasLabel("未找到匹配项"));
            assertSame(list(), scene.getFocusOwner());
            key(KeyCode.ESCAPE, false);
            assertEquals(2, list().getItems().size());
        });
    }

    @Test
    void longListKeepsSelectionWhenFilteringAndNeverNeedsHorizontalScrolling() throws Exception {
        var batch = new ArrayList<RawItem>();
        for (int i = 0; i < 4_000; i++) {
            var key = new ItemKey(Agenda.DEMO, Integer.toString(i));
            batch.add(new RawItem(key, 1, RawItem.Kind.MESSAGE, LONG_TITLE + i, "合成批次 " + i,
                    CLOCK.instant().minusSeconds(i), Optional.empty(), RawItem.Progress.UNKNOWN));
        }
        var updated = new RawItem(batch.getLast().key(), 2, RawItem.Kind.QUIZ, "较新修订", "合成批次 3999",
                batch.getLast().observedAt(), QUIZ.dueAt(), RawItem.Progress.OPEN);
        batch.add(updated);
        check(Agenda.single(batch, CURRENT), 810, 510, () -> {
            key(KeyCode.DIGIT2, true);
            assertEquals(4_000, list().getItems().size());
            key(KeyCode.END, false);
            assertEquals("较新修订", title());
            var filter = (CheckBox) scene.lookup(".check-box");
            filter.fire();
            assertEquals(1, list().getItems().size());
            assertEquals("较新修订", title());
            filter.fire();
            assertEquals(3_999, list().getSelectionModel().getSelectedIndex());
            key(KeyCode.HOME, false);
            assertEquals(LONG_TITLE + "0", title());
            assertTrue(list().lookupAll(".scroll-bar").stream().map(ScrollBar.class::cast)
                    .noneMatch(bar -> bar.getOrientation() == Orientation.HORIZONTAL && bar.isVisible()));
            snapshot("long-list");
            key(KeyCode.F, true);
            ((TextField) scene.getFocusOwner()).setText("合成批次 3999");
            assertEquals(1, list().getItems().size());
            assertEquals("较新修订", title());
        });
    }

    // 可选的本地目视核验，只渲染本测试的 JavaFX 场景，不读取其他窗口。
    private void snapshot(String name) {
        if (!Boolean.getBoolean("qc.checkImages")) {
            return;
        }
        var image = scene.snapshot(null);
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        int[] pixels = new int[width * height];
        image.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
        var buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        buffered.setRGB(0, 0, width, height, pixels, 0, width);
        previews.put(name, buffered);
    }
}
