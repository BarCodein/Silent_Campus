package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.scene.control.ButtonBase;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** 独立 JVM 里让首次配置成为唯一窗口，验证窗口之间无 JavaFX 退出。 */
class WorkspaceDirectChecks {
    private static void await(BooleanSupplier check) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        do {
            var task = new FutureTask<>(check::getAsBoolean);
            Platform.runLater(task);
            if (task.get(5, TimeUnit.SECONDS)) {
                return;
            }
            Thread.sleep(20);
        } while (System.nanoTime() < end);
        fail("Direct launch timed out");
    }

    private static void press(String text) throws Exception {
        await(() -> {
            if (Window.getWindows().isEmpty()) {
                return false;
            }
            assertEquals(1, Window.getWindows().size());
            assertFalse(Platform.isImplicitExit());
            var stage = (Stage) Window.getWindows().getFirst();
            assertEquals("QuietCampus · 首次配置", stage.getTitle());
            var root = stage.getScene().getRoot();
            root.applyCss();
            root.layout();
            var action = java.util.stream.Stream.concat(root.lookupAll(".button").stream(), root.lookupAll(".check-box").stream())
                    .filter(ButtonBase.class::isInstance)
                    .map(ButtonBase.class::cast)
                    .filter(button -> !button.isDisabled() && button.getText().contains(text)).findFirst();
            action.ifPresent(ButtonBase::fire);
            return action.isPresent();
        });
    }

    @Test
    void setupAndDirectWorkspaceSurviveGapWithImplicitExit() throws Exception {
        var sample = new WorkspaceSetup.Choice("test", "离线示例群", false);
        var directory = new WorkspaceSetup.Directory() {
            public CompletionStage<List<WorkspaceSetup.Choice>> load() {
                return CompletableFuture.completedFuture(List.of(sample));
            }

            public CompletionStage<Void> create(List<WorkspaceSetup.Choice> selected) {
                assertEquals(List.of(sample), selected);
                return CompletableFuture.completedFuture(null);
            }
        };
        var start = new CompletableFuture<Void>();
        var setupDone = new CompletableFuture<Void>();
        var allowMain = new CompletableFuture<Void>();
        var main = new CompletableFuture<WorkspaceWindow.Handle>();
        var finished = WorkspaceLauncher.direct(WorkspaceLauncher.Mode.PERSONAL, mode -> {
            assertEquals(WorkspaceLauncher.Mode.PERSONAL, mode);
            assertFalse(Platform.isFxApplicationThread());
            var setup = WorkspaceSetup.open(directory);
            start.complete(null);
            assertTrue(setup.get(30, TimeUnit.SECONDS));
            setupDone.complete(null);
            allowMain.get(10, TimeUnit.SECONDS);
            var handle = WorkspaceWindow.open(new WorkspaceSnapshot(1, List.of(), List.of(), Map.of()),
                    Clock.systemUTC(), new WorkspaceHost() {});
            main.complete(handle);
            return handle;
        }).toCompletableFuture();
        try {
            start.get(10, TimeUnit.SECONDS);
            press("同意并读取目录");
            press("离线示例群");
            press("核对范围");
            press("我已核对");
            press("确认新建并启用");
            setupDone.get(10, TimeUnit.SECONDS);
            await(() -> Window.getWindows().isEmpty() && !Platform.isImplicitExit());
            allowMain.complete(null);
            var handle = main.get(10, TimeUnit.SECONDS);
            handle.ready().toCompletableFuture().get(10, TimeUnit.SECONDS);
            await(() -> Window.getWindows().size() == 1 && Platform.isImplicitExit()
                    && ((Stage) Window.getWindows().getFirst()).getTitle().equals("QuietCampus"));
            assertFalse(finished.isDone());
            handle.close();
            finished.get(10, TimeUnit.SECONDS);
        } finally {
            allowMain.complete(null);
            main.thenAccept(WorkspaceWindow.Handle::close);
            Platform.exit();
        }
    }
}
