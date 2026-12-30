package org.quietcampus.app;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextInputControl;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.quietcampus.desktop.SampleSelection;
import org.quietcampus.desktop.WorkspaceWindow;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.spec.SecretKeySpec;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Launch the normal practice host on a fresh synthetic store. The only stub is the folder picker. */
public final class StudyWindowCheck {
    private static final SecretKeySpec KEY = new SecretKeySpec(new byte[32], "AES");
    private final Path directory;
    private final Path outputs;
    private final Clock clock = Clock.systemDefaultZone();
    private int checks;

    private StudyWindowCheck(Path directory) throws Exception {
        this.directory = directory;
        this.outputs = Files.createDirectory(directory.resolve("pages"));
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Empty fixture path required");
        Path directory = Files.createDirectory(Path.of(args[0]).toAbsolutePath());
        try {
            new StudyWindowCheck(directory).run();
        } finally {
            Platform.exit();
        }
    }

    private WorkspaceWindow.Handle start() {
        var db = new PrivateWorkspace(directory.resolve("practice.qc"), KEY);
        var sync = WorkspaceApplication.practice(db, clock, clock.instant().minusSeconds(90));
        var host = new PersonalHost(db, directory.resolve("local.db"), WorkspaceApplication.samples(),
                clock, sync, receive -> { throw new AssertionError("Unexpected foreground capture"); });
        var handle = host.connect(SampleSelection.study(host, clock, outputs));
        handle.markOffline();
        return handle;
    }

    private void run() throws Exception {
        var first = start();
        try {
            first.ready().toCompletableFuture().get(18, TimeUnit.SECONDS);
            fx(() -> { Platform.setImplicitExit(false); return null; });
            clickText("确认已读");
            click("study-open");
            until("preview", () -> node("study-image") instanceof ImageView view && view.getImage() != null);
            screenshot("paper");
            click("study-export");
            expect("study-note", "已导出 1 张");
            try (var paths = Files.walk(outputs)) {
                var files = paths.filter(Files::isRegularFile).toList();
                if (files.size() != 1 || !files.getFirst().endsWith("01.png")) throw new AssertionError("Unexpected export");
                var image = ImageIO.read(files.getFirst().toFile());
                if (image.getWidth() != 1240 || image.getHeight() != 1754) throw new AssertionError("Wrong A4 size");
            }
            click("study-export-pdf");
            expect("study-note", "已导出 1 页 PDF");
            try (var paths = Files.walk(outputs)) {
                var pdf = paths.filter(p -> p.endsWith("作业.pdf")).findFirst().orElseThrow();
                try (var stream = Files.newInputStream(pdf)) {
                    if (!java.util.Arrays.equals(stream.readNBytes(5), "%PDF-".getBytes(java.nio.charset.StandardCharsets.US_ASCII))) {
                        throw new AssertionError("Invalid PDF");
                    }
                }
            }
            edit("study-body", "练习一\n$\\frac{2}$");
            until("stale export blocked", () -> node("study-export").isDisabled() && node("study-export-pdf").isDisabled());
            click("study-preview");
            expect("study-note", "第 2 行");
            edit("study-body", "## 练习一\n$$\\frac{3}{2}=1.5$$");
            click("study-plan-tab");
            click("requirements-example");
            expect("requirements-title", "用单摆测量重力加速度");
            click("requirement-0");
            expect("requirements-progress", "已核对 1 /");
            screenshot("plan");
            click("requirements-use");
            until("replace prompt", () -> visible("study-confirm"));
            click("study-paper-tab");
            until("no overwrite", () -> field("study-body").startsWith("## 练习一") && !visible("study-confirm"));
            click("study-plan-tab");
            click("requirements-append");
            until("outlined after text", () -> field("study-body").startsWith("## 练习一")
                    && field("study-body").contains("用单摆测量重力加速度") && field("study-body").contains("待填写"));
            click("study-quiz-tab");
            click("quiz-parse");
            expect("quiz-count", "第 1 / 5");
            expect("quiz-suggestion", "建议答案  B");
            click("quiz-choice-C");
            click("quiz-apply-empty");
            expect("quiz-progress", "已填 4 题");
            until("preserved user choice", () -> ((RadioButton) node("quiz-choice-C")).isSelected());
            screenshot("quiz");
            edit("study-questions", "[填空] 1 + 1 = ____");
            until("changed question", () -> node("quiz-append").isDisabled());
            click("study-save");
            expect("study-note", "先重新解析");
            click("quiz-restore");
            for (int i = 0; i < 4; i++) click("quiz-next");
            expect("quiz-suggestion", "需人工核对");
            edit("quiz-answer", "示例作答。先算括号中的部分。");
            click("quiz-append");
            until("review appended", () -> field("study-body").contains("示例作答")
                    && field("study-body").contains("C. 24") && field("study-body").startsWith("## 练习一"));
            click("study-preview");
            until("preview after edit", () -> !node("study-export").isDisabled());
            click("study-save");
            expect("study-note", "已加密保存");
            closeStudy();
            clickText("任务");
            until("select task", () -> {
                if (!(node("entries") instanceof ListView<?> entries) || entries.getItems().size() != 2) return false;
                entries.getSelectionModel().selectFirst();
                return true;
            });
            click("study-for-task");
            click("study-paper-tab");
            until("own blank draft", () -> !field("study-title").isBlank() && field("study-body").isBlank());
            click("study-plan-tab");
            until("separate requirements", () -> field("study-requirements").isBlank());
            edit("study-requirements", "题目：补充练习\n请说明解题步骤，画出示意图。");
            click("requirements-generate");
            expect("requirements-title", "补充练习");
            click("requirements-use");
            click("study-confirm");
            until("replaced after confirmation", () -> field("study-title").equals("补充练习")
                    && field("study-body").contains("待填写"));
            edit("study-body", "独立任务草稿，未提交。");
            click("study-quiz-tab");
            click("quiz-import");
            expect("study-note", "通过离线插件读入 5 题");
            expect("quiz-suggestion", "建议答案  C");
            click("quiz-apply-empty");
            expect("quiz-progress", "已填 4 题");
            click("quiz-verify");
            expect("study-note", "核对 4 / 5 题的答案归属");
            screenshot("structured");
            edit("study-questions", "[判断] 1 + 1 = 2");
            until("no verification after change", () -> !visible("quiz-verify"));
            click("quiz-restore");
            click("study-save");
            expect("study-note", "已加密保存");
            closeStudy();
        } finally {
            first.close();
            first.closed().toCompletableFuture().get(18, TimeUnit.SECONDS);
        }

        var second = start();
        try {
            second.ready().toCompletableFuture().get(18, TimeUnit.SECONDS);
            click("study-open");
            until("reopened paper", () -> visible("study-body") && field("study-body").contains("示例作答")
                    && !field("study-body").contains("独立任务") && !node("study-export").isDisabled());
            click("study-plan-tab");
            until("review restored", () -> node("requirement-0") instanceof CheckBox box && box.isSelected());
            edit("study-requirements", "改为一篇短文。");
            until("stale checklist blocked", () -> node("requirements-use").isDisabled()
                    && !visible("requirement-0"));
            click("requirements-generate");
            expect("requirements-progress", "已核对 0 /");
            click("study-quiz-tab");
            until("restored choice", () -> node("quiz-choice-C") instanceof RadioButton choice && choice.isSelected());
            expect("quiz-progress", "已填 5 题");
            fx(() -> {
                var stage = study();
                stage.setWidth(610);
                stage.setHeight(620);
                return null;
            });
            until("narrow screen", () -> visible("study-questions") && !visible("quiz-choice-C"));
            clickText("答题草稿");
            until("small screen result", () -> visible("quiz-choice-C") && !visible("study-questions"));
            screenshot("narrow");
            click("quiz-clear");
            fx(() -> { requestClose(); return null; });
            until("discard prompt", () -> visible("study-discard"));
            click("study-discard");
            until("closed", () -> study() == null);
            clickText("任务");
            until("saved task", () -> {
                if (!(node("entries") instanceof ListView<?> entries) || entries.getItems().size() != 2) return false;
                entries.getSelectionModel().selectFirst();
                return true;
            });
            click("study-for-task");
            click("study-quiz-tab");
            expect("quiz-progress", "已填 4 题");
            click("quiz-verify");
            expect("study-note", "核对 4 / 5 题的答案归属");
            click("quiz-import");
            until("import does not discard", () -> visible("study-confirm"));
            click("study-paper-tab");
            until("independent body restored", () -> field("study-body").equals("独立任务草稿，未提交。"));
            closeStudy();
        } finally {
            second.close();
            second.closed().toCompletableFuture().get(18, TimeUnit.SECONDS);
        }
        try (var reopened = PrivateWorkspace.openExisting(directory.resolve("practice.qc"), KEY)) {
            var notes = new StudyDraftStore(reopened);
            var draft = notes.read(Optional.empty()).draft().orElseThrow();
            if (!draft.answers().getFirst().equals("C")) throw new AssertionError("Lost previous save");
            var tasks = new TaskUpdates(reopened.tasks()).snapshot();
            if (tasks.size() != 2 || tasks.stream().anyMatch(t -> t.status() == org.quietcampus.domain.Task.Status.COMPLETED)) {
                throw new AssertionError("Study modified a task");
            }
            long separate = tasks.stream().filter(t -> notes.read(Optional.of(t.id())).draft().isPresent()).count();
            if (separate != 1) throw new AssertionError("Task notebook missing");
        }
        System.out.println("STUDY_WINDOW_OK checks=" + checks + " paste=5 plugin=5 png=1 pdf=1 reopened=true taskDraft=true");
    }

    private static Stage study() {
        for (var w : Window.getWindows()) {
            if (w instanceof Stage s && s.isShowing() && "QuietCampus · 作业与小测".equals(s.getTitle())) return s;
        }
        return null;
    }

    private static Node node(String id) {
        for (var w : Window.getWindows()) {
            var found = w.getScene().lookup("#" + id);
            if (found != null) return found;
        }
        return null;
    }

    private static boolean visible(String id) { return visible(node(id)); }

    private static boolean visible(Node node) {
        if (node == null) return false;
        for (Node n = node; n != null; n = n.getParent()) if (!n.isVisible()) return false;
        return true;
    }

    private static String field(String id) {
        return node(id) instanceof TextInputControl field ? field.getText() : "";
    }

    private void click(String id) throws Exception {
        until(id, () -> {
            if (!(node(id) instanceof ButtonBase b) || !visible(b) || b.isDisabled()) return false;
            b.fire();
            return true;
        });
    }

    private void clickText(String text) throws Exception {
        until("button " + text, () -> {
            for (var window : List.copyOf(Window.getWindows())) {
                for (var n : window.getScene().getRoot().lookupAll(".button")) {
                    if (n instanceof ButtonBase b && text.equals(b.getText()) && visible(b) && !b.isDisabled()) {
                        b.fire();
                        return true;
                    }
                }
            }
            return false;
        });
    }

    private void edit(String id, String value) throws Exception {
        until(id, () -> {
            if (!(node(id) instanceof TextInputControl field) || field.isDisabled()) return false;
            field.setText(value);
            return true;
        });
    }

    private void expect(String id, String text) throws Exception {
        until(id + " / " + text, () -> node(id) instanceof Label l && l.getText().contains(text));
    }

    private static void requestClose() {
        var w = study();
        w.fireEvent(new WindowEvent(w, WindowEvent.WINDOW_CLOSE_REQUEST));
    }

    private void closeStudy() throws Exception {
        fx(() -> { requestClose(); return null; });
        until("workbench closed", () -> study() == null);
    }

    private void screenshot(String name) throws Exception {
        var image = fx(() -> {
            var scene = study().getScene();
            var frame = scene.snapshot(null);
            int width = (int) frame.getWidth();
            int height = (int) frame.getHeight();
            var data = new int[width * height];
            frame.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), data, 0, width);
            var output = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            output.setRGB(0, 0, width, height, data, 0, width);
            return output;
        });
        ImageIO.write(image, "png", directory.resolve(name + ".png").toFile());
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        var task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }

    private void until(String step, Callable<Boolean> condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (System.nanoTime() < end) {
            if (fx(condition)) {
                checks++;
                return;
            }
            Thread.sleep(70);
        }
        if (fx(() -> study() != null)) screenshot("failure");
        throw new AssertionError("Missing " + step);
    }
}
