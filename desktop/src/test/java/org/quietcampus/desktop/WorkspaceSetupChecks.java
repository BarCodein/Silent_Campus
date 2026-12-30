package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.image.PixelFormat;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.desktop.WorkspaceSetup.Choice;

/** 独立工具包进程，只注入合成目录，绝不启动平台适配器。 */
class WorkspaceSetupChecks implements WorkspaceSetup.Directory {
    private static final Choice CLASS = new Choice("opaque-g", "实验讨论组", false);
    private static final Choice PEER = new Choice("opaque-p", "实验答疑", true);
    private static final Choice OTHER = new Choice("opaque-o", "阅读小组", false);
    private final LinkedBlockingQueue<CompletableFuture<List<Choice>>> reads = new LinkedBlockingQueue<>();
    private final LinkedBlockingQueue<Save> saves = new LinkedBlockingQueue<>();
    private CompletableFuture<Boolean> result;
    private Scene scene;

    private record Save(List<Choice> selected, CompletableFuture<Void> done) {}

    @Override
    public CompletionStage<List<Choice>> load() {
        assertFalse(Platform.isFxApplicationThread());
        var future = new CompletableFuture<List<Choice>>();
        reads.add(future);
        return future;
    }

    @Override
    public CompletionStage<Void> create(List<Choice> selected) {
        assertFalse(Platform.isFxApplicationThread());
        var save = new Save(selected, new CompletableFuture<>());
        saves.add(save);
        return save.done();
    }

    @BeforeAll
    static void startup() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll
    static void exit() {
        Platform.exit();
    }

    @AfterEach
    void dispose() throws Exception {
        if (result != null && !result.isDone()) {
            result.cancel(false);
        }
        await(() -> stage().isEmpty());
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        var task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(6, TimeUnit.SECONDS);
    }

    private void run(Runnable work) throws Exception {
        fx(() -> {
            work.run();
            if (stage().isPresent()) {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
            }
            return null;
        });
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
        while (!fx(condition::getAsBoolean)) {
            if (System.nanoTime() > end) {
                fail("Setup did not reach expected state");
            }
            Thread.sleep(20);
        }
    }

    private static Optional<Stage> stage() {
        return Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                .filter(stage -> stage.getTitle().equals("QuietCampus · 首次配置")).findFirst();
    }

    private void open() throws Exception {
        result = WorkspaceSetup.open(this);
        await(() -> stage().isPresent());
        scene = fx(() -> stage().orElseThrow().getScene());
        assertTrue(fx(() -> has("钉钉当前组织的群聊和私聊目录")));
        assertTrue(reads.isEmpty());
    }

    private boolean has(String text) {
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        return scene.getRoot().lookupAll(".label").stream().filter(Label.class::isInstance).map(Label.class::cast)
                .anyMatch(label -> label.getText() != null && label.getText().contains(text));
    }

    private Button next() { return (Button) scene.lookup("#setup-next"); }

    private void click(String text) throws Exception {
        run(() -> scene.getRoot().lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.getText().equals(text)).findFirst().orElseThrow().fire());
    }

    private void key(KeyCode code, boolean control) throws Exception {
        run(() -> Event.fireEvent(scene.getFocusOwner(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code,
                false, control, false, false)));
    }

    private CompletableFuture<List<Choice>> requestDirectory() throws Exception {
        run(() -> next().fire());
        var request = reads.poll(4, TimeUnit.SECONDS);
        assertNotNull(request);
        return request;
    }

    private void begin() throws Exception {
        open();
        requestDirectory().complete(List.of(CLASS, PEER, OTHER));
        await(() -> has("已选 0 项"));
    }

    private void confirm() throws Exception {
        run(() -> ((CheckBox) scene.lookup("#confirm-scope")).fire());
    }

    @Test
    void cancellingBeforeConsentNeverTouchesDirectory() throws Exception {
        open();
        snapshot("setup-consent");
        key(KeyCode.ESCAPE, false);
        assertFalse(result.get(4, TimeUnit.SECONDS));
        assertTrue(reads.isEmpty());
        assertTrue(saves.isEmpty());
    }

    @Test
    void directoryFailureEmptyDuplicateAndLateResultCannotCreateWorkspace() throws Exception {
        open();
        var reading = requestDirectory();
        run(() -> next().fire());
        assertTrue(reads.isEmpty());
        reading.completeExceptionally(new IllegalStateException("sensitive-example"));
        await(() -> has("未能读取目录"));
        assertFalse(fx(() -> has("sensitive-example")));
        assertTrue(fx(() -> has("单独安装并登录") && has("无需退出钉钉客户端")
                && has("QUIETCAMPUS_DWS") && has("绝对路径") && has("%LOCALAPPDATA%\\QuietCampus\\Tools\\dws.exe")));
        snapshot("setup-directory-error");
        requestDirectory().complete(List.of());
        await(() -> has("没有可选来源"));
        requestDirectory().complete(List.of(CLASS, CLASS));
        await(() -> has("未能读取目录"));
        var late = requestDirectory();
        click("取消");
        assertFalse(result.get(4, TimeUnit.SECONDS));
        late.complete(List.of(CLASS));
        await(() -> stage().isEmpty());
        assertTrue(saves.isEmpty());
    }

    @Test
    void reviewUsesAllCheckedRowsAndNeverAutoEnablesNewMatches() throws Exception {
        begin();
        assertTrue(fx(() -> next().isDisabled()));
        key(KeyCode.F, true);
        run(() -> ((TextField) scene.lookup(".text-field")).setText("讨论"));
        key(KeyCode.DOWN, false);
        key(KeyCode.SPACE, false);
        assertTrue(fx(() -> has("已选 1 项")));
        run(() -> ((TextField) scene.lookup(".text-field")).setText("私聊"));
        await(() -> has("当前显示 1 项"));
        run(() -> scene.getRoot().lookupAll(".check-box").stream().map(CheckBox.class::cast)
                .filter(box -> box.getText().contains("实验答疑")).findFirst().orElseThrow().fire());
        assertTrue(fx(() -> has("已选 2 项")));
        snapshot("setup-selection");
        click("核对范围");
        assertTrue(fx(() -> has("只读") && has("24 小时") && has("加密") && has("暂停")));
        assertTrue(fx(() -> next().isDisabled()));
        assertEquals(List.of(CLASS, PEER), fx(() -> List.copyOf(((ListView<?>) scene.lookup("#setup-choices")).getItems())));
        assertTrue(saves.isEmpty());
        click("返回修改");
        click("清空已选");
        assertTrue(fx(() -> next().isDisabled()));
        assertTrue(fx(() -> has("已选 0 项")));
        click("取消");
        assertFalse(result.get(4, TimeUnit.SECONDS));
        assertTrue(saves.isEmpty());
    }

    @Test
    void explicitConfirmationRetryAndSavingGate() throws Exception {
        begin();
        key(KeyCode.F, true);
        key(KeyCode.DOWN, false);
        key(KeyCode.SPACE, false);
        click("核对范围");
        confirm();
        snapshot("setup-review");
        click("确认新建并启用");
        var first = saves.poll(4, TimeUnit.SECONDS);
        assertNotNull(first);
        assertEquals(List.of(CLASS), first.selected());
        assertThrows(UnsupportedOperationException.class, first.selected()::clear);
        assertFalse(result.cancel(false));
        click("取消");
        assertFalse(result.isDone());
        run(() -> next().fire());
        assertTrue(saves.isEmpty());
        first.done().completeExceptionally(new IllegalStateException("secret"));
        await(() -> has("未能确认新建结果"));
        assertTrue(fx(() -> !has("secret") && next().isDisabled()));
        confirm();
        click("重试新建");
        var retry = saves.poll(4, TimeUnit.SECONDS);
        assertNotNull(retry);
        assertEquals(first.selected(), retry.selected());
        retry.done().complete(null);
        assertTrue(result.get(4, TimeUnit.SECONDS));
        assertTrue(saves.isEmpty());
        assertFalse(CLASS.toString().contains(CLASS.id()));
        assertFalse(CLASS.toString().contains(CLASS.name()));
    }

    @Test
    void narrowDirectoryKeepsExactIdentitiesAcrossSearchAndReview() throws Exception {
        open();
        run(() -> {
            stage().orElseThrow().setWidth(405);
            stage().orElseThrow().setHeight(540);
        });
        var many = java.util.stream.IntStream.range(0, 1200)
                .mapToObj(i -> new Choice("token" + i, "综合实验讨论小组".repeat(6) + "分组" + i, false)).toList();
        requestDirectory().complete(many);
        await(() -> has("当前显示 1200 项"));
        key(KeyCode.F, true);
        run(() -> ((TextField) scene.lookup(".text-field")).setText("分组1199"));
        key(KeyCode.DOWN, false);
        key(KeyCode.SPACE, false);
        click("核对范围");
        assertEquals(List.of(many.getLast()), fx(() -> List.copyOf(((ListView<?>) scene.lookup("#setup-choices")).getItems())));
        assertFalse(fx(() -> has("token1199")));
        snapshot("setup-narrow");
        click("取消");
        assertFalse(result.get(4, TimeUnit.SECONDS));
        assertTrue(saves.isEmpty());
    }

    @Test
    void hostSelectionLimitIsExplainedBeforeReview() throws Exception {
        open();
        var rows = java.util.stream.IntStream.range(0, 65)
                .mapToObj(i -> new Choice("local" + i, "合成群" + i, false)).toList();
        requestDirectory().complete(rows);
        await(() -> has("当前显示 65 项"));
        key(KeyCode.F, true);
        key(KeyCode.DOWN, false);
        run(() -> {
            var list = (ListView<?>) scene.lookup("#setup-choices");
            for (int i = 0; i < rows.size(); i++) {
                list.getSelectionModel().select(i);
                Event.fireEvent(list, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.SPACE,
                        false, false, false, false));
            }
        });
        assertTrue(fx(() -> has("超出上限") && next().isDisabled()));
        key(KeyCode.SPACE, false);
        assertTrue(fx(() -> has("已选 64 项") && !has("超出上限") && !next().isDisabled()));
        click("核对范围");
        assertTrue(fx(() -> has("仅启用以下 64 个来源")));
        click("取消");
        assertTrue(saves.isEmpty());
    }

    @Test
    void hostCancellationDiscardsListingAndNoCredentialsAreRequested() throws Exception {
        open();
        assertTrue(fx(() -> scene.lookup(".text-field") == null));
        var listing = requestDirectory();
        assertTrue(result.cancel(false));
        listing.complete(List.of(PEER));
        await(() -> stage().isEmpty());
        assertTrue(saves.isEmpty());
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
