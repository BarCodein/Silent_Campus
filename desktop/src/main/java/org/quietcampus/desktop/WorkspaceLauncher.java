package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import static org.quietcampus.desktop.Controls.*;

/** 选择前不读取任何工作区。宿主负责工作区隔离及加载失败时的资源清理。 */
public final class WorkspaceLauncher {
    public enum Mode { OFFLINE, PERSONAL }

    @FunctionalInterface
    public interface Starter {
        /** 在后台调用，成功时返回刚打开的工作区句柄，不等待窗口退出。 */
        WorkspaceWindow.Handle start(Mode mode) throws Exception;
    }

    private final Starter starter;
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private Stage stage;
    private Button offline;
    private Button personal;
    private Label status;
    private Thread opening;
    private boolean cancelled;

    private WorkspaceLauncher(Starter starter) {
        this.starter = Objects.requireNonNull(starter);
    }

    /** 用户取消或所选工作区完成关闭后结束。初始化单个工作区失败时允许重试。 */
    public static CompletionStage<Void> open(Starter starter) {
        var launcher = new WorkspaceLauncher(starter);
        try {
            WorkspaceWindow.startFx(() -> {
                try {
                    launcher.show();
                } catch (RuntimeException | LinkageError unavailable) {
                    launcher.fail();
                }
            });
        } catch (RuntimeException | LinkageError unavailable) {
            launcher.fail();
        }
        return launcher.done.minimalCompletionStage();
    }

    private void fail() {
        done.completeExceptionally(new IllegalStateException("Launcher unavailable"));
    }

    private void show() {
        stage = new Stage();
        stage.setTitle("QuietCampus · 选择工作区");
        offline = button("离线体验", "离线体验，使用合成数据", "theme", () -> choose(Mode.OFFLINE));
        offline.setGraphic(WorkspaceIcon.OFFLINE.graphic());
        personal = button("个人工作区", "打开本机已配置的个人工作区", "change-status",
                () -> choose(Mode.PERSONAL));
        personal.setGraphic(WorkspaceIcon.PERSONAL.graphic());
        var cancel = button("退出", "退出启动器，Esc", "text-button", this::cancel);
        var brand = label("QuietCampus", "brand");
        brand.setGraphic(WorkspaceIcon.CAMPUS.graphic());
        var header = new HBox(12, brand, spacer(), cancel);
        header.setAlignment(Pos.CENTER_LEFT);
        status = paragraph("选择后才会加载相应数据。", "muted");
        status.setId("launch-status");
        var content = new VBox(18, header, paragraph("选择工作区", "title"),
                card(offline, "使用合成样本查看今日、任务和简报。无需登录。"),
                card(personal, "使用本机已配置的来源和个人数据。"), status);
        content.getStyleClass().add("launcher");
        var scroll = scroll("选择工作区");
        scroll.setContent(content);
        var scene = new Scene(scroll, 460, 488);
        scene.getStylesheets().add(getClass().getResource("inbox.css").toExternalForm());
        scene.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                cancel();
                event.consume();
            }
        });
        stage.setScene(scene);
        stage.setMinWidth(355);
        stage.setMinHeight(320);
        stage.setOnCloseRequest(event -> {
            event.consume();
            cancel();
        });
        stage.show();
        offline.requestFocus();
    }

    private static VBox card(Button button, String description) {
        var content = new VBox(8, button, paragraph(description, "muted"));
        content.getStyleClass().add("source-card");
        return content;
    }

    private void choose(Mode mode) {
        if (opening != null || cancelled) {
            return;
        }
        offline.setDisable(true);
        personal.setDisable(true);
        status.setText("正在打开工作区…");
        status.setGraphic(WorkspaceIcon.REFRESH.graphic());
        status.getStyleClass().remove("warning-text");
        WorkspaceWindow.keepAlive();
        opening = Thread.ofPlatform().name("workspace-start").start(() -> {
            try {
                var handle = Objects.requireNonNull(starter.start(mode));
                handle.ready().whenComplete((ignored, error) -> {
                    if (error == null) {
                        Platform.runLater(() -> opened(handle, mode));
                    } else {
                        handle.closed().whenComplete((closed, failure) -> Platform.runLater(() -> retry(mode)));
                    }
                });
            } catch (Exception | LinkageError error) {
                Platform.runLater(() -> retry(mode));
            }
        });
    }

    private void opened(WorkspaceWindow.Handle handle, Mode mode) {
        opening = null;
        if (cancelled) {
            handle.close();
        } else {
            if (mode == Mode.OFFLINE) {
                handle.markOffline();
            }
            stage.hide();
        }
        WorkspaceWindow.release();
        handle.closed().whenComplete((ignored, failure) -> {
            if (failure != null) {
                fail();
            } else {
                done.complete(null);
            }
        });
    }

    private void retry(Mode mode) {
        opening = null;
        WorkspaceWindow.release();
        if (cancelled) {
            done.complete(null);
            return;
        }
        offline.setDisable(false);
        personal.setDisable(false);
        status.getStyleClass().add("warning-text");
        status.setGraphic(WorkspaceIcon.NOTICE.graphic());
        status.setText(mode == Mode.PERSONAL
                ? "请核对本地配置后重试，或选择离线体验。"
                : "无法加载离线样本。请重试或退出。");
        (mode == Mode.OFFLINE ? offline : personal).requestFocus();
    }

    private void cancel() {
        cancelled = true;
        stage.hide();
        if (opening != null) {
            opening.interrupt();
        } else {
            done.complete(null);
        }
    }
}
