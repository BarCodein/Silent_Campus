package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** 单独的 JavaFX 进程，验证由正式入口自行初始化及在隐藏状态下退出。 */
class WorkspaceLaunchChecks {
    @Test
    void startsToolkitAndExitsWhileHidden() throws Exception {
        var closes = new AtomicInteger();
        var removed = new AtomicInteger();
        var tray = new WorkspaceTray() {
            public CompletionStage<Boolean> install(Runnable restore, Runnable exit) {
                return CompletableFuture.completedFuture(true);
            }
            public void remove() { removed.incrementAndGet(); }
        };
        var host = new WorkspaceHost() {
            public void close() {
                assertFalse(Platform.isFxApplicationThread());
                closes.incrementAndGet();
            }
        };
        var data = new WorkspaceSnapshot(1, List.of(), List.of(), Map.of(),
                new WorkspaceSettings(true, true, true, 10, List.of()), FocusStats.empty());
        var handle = WorkspaceWindow.open(data, Clock.systemUTC(), host, tray);
        try {
            handle.ready().toCompletableFuture().get(12, TimeUnit.SECONDS);
            var hide = new FutureTask<Void>(() -> {
                assertTrue(Platform.isImplicitExit());
                var window = (Stage) Window.getWindows().getFirst();
                assertEquals("QuietCampus", window.getTitle());
                window.fireEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSE_REQUEST));
                assertFalse(window.isShowing());
                assertFalse(Platform.isImplicitExit());
                return null;
            });
            // 安装回执可能与 ready 同时入队，等已提交的 JavaFX 事件执行完毕。
            Platform.runLater(() -> Platform.runLater(hide));
            hide.get(5, TimeUnit.SECONDS);
            assertEquals(0, closes.get());
            handle.close();
            handle.close();
            handle.closed().toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(1, closes.get());
            assertEquals(1, removed.get());
            assertTrue(Platform.isImplicitExit());
        } finally {
            handle.close();
            Platform.exit();
        }
    }
}
