package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.quietcampus.desktop.Controls.*;

/** Independent optional handwriting export block. Old print export remains a separate path. */
final class StudyHandwritingPane extends VBox {
    @FunctionalInterface
    interface Opener {
        void open(Path path) throws IOException;
    }

    private static final Duration TIMEOUT = Duration.ofSeconds(120);
    private final Supplier<Optional<StudyHandwriting>> provider;
    private final Function<Window, Path> folder;
    private final Supplier<String> title;
    private final Supplier<String> body;
    private final Opener opener;
    private final ChoiceBox<StudyHandwriting.Style> style = new ChoiceBox<>();
    private final Button export = button("手写导出", "用本机手写引擎导出 A/C/E 手写稿", "theme", this::start);
    private final Button cancel = button("取消", "取消当前手写导出；不发布本次结果", "text-button", this::cancelActive);
    private final Button openPdf = button("打开 PDF", "打开最近一次成功的手写稿 PDF", "text-button", this::openPdf);
    private final Button openFolder = button("打开文件夹", "打开包含 PNG、PDF 和 manifest 的手写输出文件夹", "text-button", this::openFolder);
    private final Label status = label("", "small");
    private StudyHandwriting.Job active;
    private StudyHandwriting.Export result;
    private boolean blocked;

    StudyHandwritingPane(Supplier<Optional<StudyHandwriting>> provider, Function<Window, Path> folder,
                         Supplier<String> title, Supplier<String> body) {
        this(provider, folder, title, body, StudyHandwritingPane::desktopOpen);
    }

    StudyHandwritingPane(Supplier<Optional<StudyHandwriting>> provider, Function<Window, Path> folder,
                         Supplier<String> title, Supplier<String> body, Opener opener) {
        super(6);
        this.provider = Objects.requireNonNull(provider);
        this.folder = Objects.requireNonNull(folder);
        this.title = Objects.requireNonNull(title);
        this.body = Objects.requireNonNull(body);
        this.opener = Objects.requireNonNull(opener);
        style.getItems().setAll(StudyHandwriting.Style.values());
        style.setValue(StudyHandwriting.Style.C);
        style.setId("study-handwriting-style");
        style.setAccessibleText("手写稿导出样式 A、C、E");
        export.setId("study-handwriting-export");
        cancel.setId("study-handwriting-cancel");
        openPdf.setId("study-handwriting-open-pdf");
        openFolder.setId("study-handwriting-open-folder");
        status.setId("study-handwriting-status");
        status.setWrapText(true);
        var controls = new FlowPane(8, 4, label("手写稿（A/C/E）", "small"), style, export, cancel);
        controls.setAlignment(Pos.CENTER_LEFT);
        var results = new FlowPane(8, 4, openPdf, openFolder, status);
        results.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(controls, results, paragraph(
                "独立手写导出：仅标题和正文进入渲染器；正文需为受支持的手写 Markdown 子集（汉字段落与独立 $$ 公式）。原有 PNG/PDF 导出和手写风格不受影响。",
                "small"));
        refresh();
    }

    private Optional<StudyHandwriting> usable() {
        try {
            Optional<StudyHandwriting> value = provider.get();
            if (value == null || value.isEmpty() || !value.get().available()) return Optional.empty();
            return value;
        } catch (RuntimeException | LinkageError failure) {
            return Optional.empty();
        }
    }

    private void refresh() {
        Optional<StudyHandwriting> available = usable();
        boolean running = active != null;
        boolean disabled = available.isEmpty() || blocked || running;
        style.setDisable(disabled);
        export.setDisable(disabled);
        cancel.setVisible(running);
        cancel.setManaged(running);
        cancel.setDisable(!running);
        openPdf.setDisable(result == null);
        openFolder.setDisable(result == null);
        if (available.isEmpty() && !running) {
            setStatus(blocked
                    ? "手写导出已取消；关闭并重新打开“作业与小测”后可再次使用。"
                    : "手写导出不可用：未配置本机手写组件或缺少依赖。旧 PNG/PDF 导出仍可使用。", !blocked);
        } else if (!running && !blocked && status.getText().isBlank()) {
            setStatus("选择样式后导出；仅在点击时读取当前标题和正文。", false);
        }
    }

    private void start() {
        if (active != null || blocked) return;
        Optional<StudyHandwriting> available = usable();
        if (available.isEmpty()) {
            setStatus("手写导出不可用：未配置本机手写组件或缺少依赖。旧 PNG/PDF 导出仍可使用。", true);
            refresh();
            return;
        }
        String titleText = title.get();
        String bodyText = body.get();
        if (titleText == null || titleText.isBlank() || bodyText == null || bodyText.isBlank()) {
            setStatus("请先填写标题和正文，再导出手写稿。旧 PNG/PDF 导出不受影响。", true);
            return;
        }
        Window window = getScene() == null ? null : getScene().getWindow();
        Path parent;
        try {
            parent = folder.apply(window);
        } catch (RuntimeException failure) {
            setStatus("无法选择目录。请检查本机文件权限。", true);
            return;
        }
        if (parent == null) return;
        StudyHandwriting.Job job;
        try {
            job = available.get().start(titleText, bodyText, parent, style.getValue(), 0L, TIMEOUT);
        } catch (RuntimeException failure) {
            setStatus("无法启动手写导出。请检查本机手写组件；旧 PNG/PDF 导出不受影响。", true);
            return;
        }
        active = job;
        setStatus("正在生成手写稿（样式 " + style.getValue().name() + "）…可继续编辑；取消不会发布本次结果。", false);
        refresh();
        try {
            job.done().whenComplete((exported, failure) -> {
                try {
                    Platform.runLater(() -> completed(job, titleText, bodyText, exported, failure));
                } catch (IllegalStateException closed) {
                    // The workbench was closed; no result is published after the FX runtime ended.
                }
            });
        } catch (RuntimeException failure) {
            completed(job, titleText, bodyText, null, failure);
        }
    }

    private void completed(StudyHandwriting.Job job, String titleSnapshot, String bodySnapshot,
                           StudyHandwriting.Export exported, Throwable failure) {
        if (job != active) return;
        active = null;
        Throwable cause = failure;
        while ((cause instanceof CompletionException || cause instanceof ExecutionException) && cause.getCause() != null) {
            cause = cause.getCause();
        }
        if (cause instanceof CancellationException) {
            blocked = true;
            setStatus("手写导出已取消；本次不发布结果。旧导出和已有文件未变；关闭并重新打开“作业与小测”后可再次使用。", true);
        } else if (failure != null || exported == null) {
            setStatus("手写导出失败：请检查标题和正文是否符合手写 Markdown 子集，或本机手写依赖是否完整。未发布结果；旧 PNG/PDF 导出仍可使用。", true);
        } else {
            result = exported;
            String message = "已导出手写稿 " + exported.pages().size() + " 页（样式 " + style.getValue().name()
                    + "），已启用“打开 PDF”和“打开文件夹”；另含 page-N.png 与 manifest.json。原稿与旧导出未改动。";
            if (!Objects.equals(titleSnapshot, title.get()) || !Objects.equals(bodySnapshot, body.get())) {
                message += " 此结果基于开始时的稿子，当前稿已修改，请重新导出以包含改动。";
            }
            setStatus(message, false);
        }
        refresh();
    }

    void cancelActive() {
        StudyHandwriting.Job job = active;
        if (job == null) return;
        active = null;
        blocked = true;
        try {
            job.cancel();
        } catch (RuntimeException ignored) {
        }
        setStatus("已请求取消手写导出；本次不发布结果。旧导出和已有文件未变；关闭并重新打开“作业与小测”后可再次使用。", true);
        refresh();
    }

    private void openPdf() {
        StudyHandwriting.Export value = result;
        if (value != null && Files.isRegularFile(value.pdf())) open(value.pdf(), "PDF");
    }

    private void openFolder() {
        StudyHandwriting.Export value = result;
        if (value != null) open(value.pdf().getParent(), "文件夹");
    }

    private void open(Path path, String kind) {
        setStatus("正在打开手写稿 " + kind + "…", false);
        Thread.ofVirtual().name("study-handwriting-open").start(() -> {
            try {
                opener.open(path);
                runLater(() -> setStatus("已请求用系统默认程序打开手写稿 " + kind + "。", false));
            } catch (Exception | LinkageError failure) {
                runLater(() -> setStatus("无法自动打开；请在所选目录查看 document.pdf、page-N.png 与 manifest.json。", true));
            }
        });
    }

    private static void runLater(Runnable action) {
        try {
            Platform.runLater(action);
        } catch (IllegalStateException closed) {
            // FX is no longer running.
        }
    }

    private void setStatus(String text, boolean warning) {
        status.setText(text);
        status.getStyleClass().removeAll("muted", "warning-text");
        status.getStyleClass().add(warning ? "warning-text" : "muted");
    }

    private static void desktopOpen(Path path) throws IOException {
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
            throw new IOException("Desktop open is unavailable");
        }
        Desktop.getDesktop().open(path.toFile());
    }
}
