package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextFormatter;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.quietcampus.core.StudyAssignment;
import org.quietcampus.core.StudyQuiz;
import org.quietcampus.desktop.WorkspaceStudy.Draft;
import org.quietcampus.desktop.WorkspaceStudy.Snapshot;
import org.quietcampus.domain.Task;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.quietcampus.desktop.Controls.*;

/** The study window has no plugin, model or submit capability. Its only external output is a local file choice. */
final class StudyWindow {
    private static final PseudoClass ACTIVE = PseudoClass.getPseudoClass("active");
    private final Stage window = new Stage();
    private final BorderPane root = new BorderPane();
    private enum Page { PAPER, QUIZ, PLAN }
    private final Button paperTab = button("作业排版", "编辑和预览作业，Ctrl + 1", "nav", () -> select(Page.PAPER));
    private final Button quizTab = button("小测助手", "解析题目与核对候选，Ctrl + 2", "nav", () -> select(Page.QUIZ));
    private final Button planTab = button("作业助手", "整理提纲、起草与核对要求，Ctrl + 3", "nav", () -> select(Page.PLAN));
    private final Button save = button("保存草稿", "加密保存到离线工作区，Ctrl + S", "change-status", () -> save(false));
    private final Label status = label("", "small");
    private final Label note = paragraph("", "muted");
    private final HBox confirm = new HBox(10);
    private final WorkspaceStudy study;
    private final Optional<WorkspaceStudy.CourseQuiz> course;
    private final Optional<UUID> slot;
    private final String taskTitle;
    private final StudyPaperPane paper;
    private final StudyQuizPane quiz;
    private final StudyAssignmentPane assignment;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("study-workbench").factory());
    private long version;
    private boolean ready;
    private boolean dirty;
    private boolean busy;
    private boolean disposed;
    private boolean invalidated;
    private Runnable confirmAction;

    static Path chooseFolder(Window owner) {
        var dialog = new DirectoryChooser();
        dialog.setTitle("选择目标目录，所有页面将写到一个新文件夹");
        var chosen = dialog.showDialog(owner);
        return chosen == null ? null : chosen.toPath();
    }

    StudyWindow(Scene parent, boolean dark, WorkspaceStudy study, Optional<Task> task, Clock clock,
                Function<Window, Path> choose) {
        this(parent, dark, study, task, clock, choose, Optional.empty());
    }

    StudyWindow(Scene parent, boolean dark, WorkspaceStudy study, Optional<Task> task, Clock clock,
                Function<Window, Path> choose, Optional<WorkspaceStudy.CourseQuiz> course) {
        this.study = study;
        this.course = course;
        this.slot = task.map(Task::id);
        this.taskTitle = task.map(Task::title).orElse("");
        paper = new StudyPaperPane(this, clock, choose);
        quiz = new StudyQuizPane(this, this::append, course.<WorkspaceStudy.PracticeQuiz>map(value -> value)
                .or(study::sampleQuiz));
        assignment = new StudyAssignmentPane(this, this::transfer);
        window.initOwner(parent.getWindow());
        window.initModality(Modality.WINDOW_MODAL);
        window.setTitle("QuietCampus · 作业与小测");
        root.getStyleClass().add("study");
        root.pseudoClassStateChanged(PseudoClass.getPseudoClass("dark"), dark);
        var title = label("作业与小测", "heading");
        title.setGraphic(WorkspaceIcon.STUDY.graphic());
        var scope = label(course.isPresent() ? "课程练习" : slot.isEmpty() ? "离线练习" : "任务草稿", "badge", "accent");
        var header = new HBox(12, title, scope, spacer(), status, save);
        if (course.isPresent()) {
            var name = label(taskTitle, "small");
            name.setMinWidth(0);
            name.setMaxWidth(360);
            name.visibleProperty().bind(window.widthProperty().greaterThan(690));
            name.managedProperty().bind(name.visibleProperty());
            header.getChildren().add(2, name);
        }
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("study-bar");
        paperTab.setId("study-paper-tab");
        quizTab.setId("study-quiz-tab");
        planTab.setId("study-plan-tab");
        save.setId("study-save");
        var privacy = label(assistant().isPresent() ? "草稿在本机 · 联网需确认" : "仅保存在本机", "small");
        privacy.visibleProperty().bind(window.widthProperty().greaterThan(610));
        privacy.managedProperty().bind(privacy.visibleProperty());
        scope.visibleProperty().bind(window.widthProperty().greaterThan(500));
        scope.managedProperty().bind(scope.visibleProperty());
        var tabs = new HBox(6, paperTab, quizTab, planTab, spacer(), privacy);
        tabs.setAlignment(Pos.CENTER_LEFT);
        tabs.getStyleClass().add("study-tabs");
        root.setTop(new VBox(header, tabs));
        note.setId("study-note");
        note.getStyleClass().add("study-tip");
        confirm.getStyleClass().add("study-confirm");
        confirm.setAlignment(Pos.CENTER_LEFT);
        confirm.managedProperty().bind(confirm.visibleProperty());
        confirm.setVisible(false);
        root.setBottom(new VBox(confirm, note));
        var screen = Screen.getScreensForRectangle(parent.getWindow().getX(), parent.getWindow().getY(),
                parent.getWidth(), parent.getHeight()).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        var scene = new Scene(root, Math.min(1180, screen.getWidth() * .92), Math.min(810, screen.getHeight() * .9));
        scene.getStylesheets().addAll(parent.getStylesheets());
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::keys);
        window.setMinWidth(415);
        window.setMinHeight(490);
        window.setScene(scene);
        window.setOnCloseRequest(e -> {
            e.consume();
            requestClose();
        });
        window.setOnHidden(e -> dispose());
        select(course.isPresent() || task.isPresent() && (taskTitle.contains("测验") || taskTitle.contains("小测"))
                ? Page.QUIZ : Page.PAPER);
    }

    void open() {
        window.show();
        note(course.isPresent() ? "正在核对课程、题面和本地草稿…" : "正在读取本地草稿…", false);
        work(() -> {
            var saved = study.load(slot).toCompletableFuture().get();
            var draft = saved.draft().orElseGet(this::initialDraft);
            StudyQuizRun run = draft.answers().isEmpty() && draft.quizFingerprint().isEmpty() ? null
                    : StudyQuizRun.read(draft.questions(), draft.answers(), draft.quizFingerprint());
            if (course.isPresent()) {
                var fresh = course.get().read().toCompletableFuture().get();
                if (run == null && draft.questions().isBlank()) run = StudyQuizRun.from(fresh);
                else if (run != null && run.fingerprint().isPresent()) run.verify(fresh);
                else throw new ConcurrentModificationException();
            }
            return new Loaded(saved, draft, run, StudyAssignmentPane.recover(draft));
        }, loaded -> {
            version = loaded.snapshot.version();
            paper.load(loaded.draft);
            quiz.load(course.isPresent() ? loaded.run.source() : loaded.draft.questions(), loaded.run);
            assignment.load(loaded.draft, loaded.plan);
            ready = true;
            status();
            if (course.isPresent()) note((version == 0 ? "已核对课程题面。" : "已核对题面并恢复加密草稿。")
                    + (course.get().canRehearse() ? "可填写答案并在本机试填，未连接真实平台。"
                    : "可保存个人草稿。此来源不支持本机试填。"), false);
            else if (loaded.run != null) note("已恢复小测草稿。请核对题目和已选答案。", false);
            else if (version != 0) note("已恢复加密草稿。", false);
            else if (slot.isEmpty()) note("已载入示例。可直接修改或粘贴自己的练习。", false);
            else note("此草稿单独保存，不会更新任务状态。", false);
            if (!loaded.draft.body().isBlank()) paper.preview(false);
        }, course.isPresent() ? "未能确认最新题面，未打开旧答案。请核对来源后重试。"
                : "无法读取草稿，原内容已保留。请关闭后重试。");
    }

    private record Loaded(Snapshot snapshot, Draft draft, StudyQuizRun run, StudyAssignment.Plan plan) {}

    private Draft initialDraft() {
        if (slot.isEmpty()) return StudyExamples.notebook(StudyQuiz.sample());
        String title = taskTitle.replaceAll("\\p{Cntrl}", " ").strip();
        if (title.length() > 110) title = title.substring(0, Character.isHighSurrogate(title.charAt(109)) ? 109 : 110) + "…";
        return new Draft(title, "", WorkspaceStudy.Paper.RULED, true, "", List.of());
    }

    void dispose() {
        if (disposed) return;
        disposed = true;
        paper.cancelHandwriting();
        worker.shutdownNow();
        if (window.isShowing()) window.hide();
    }

    /** Withdraw a stale sheet immediately without discarding edits to the local notebook. */
    void invalidateCourse() {
        paper.cancelHandwriting();
        if (!dirty) {
            dispose();
            return;
        }
        invalidated = true;
        cancelConfirm();
        paperTab.setDisable(true);
        quizTab.setDisable(true);
        planTab.setDisable(true);
        root.setCenter(paragraph("课程状态已变化，已隐藏原题。可将修改保存在本机，"
                + "下次打开会重新核对题面。", "warning-text"));
        note("请保存草稿或关闭窗口。", true);
    }

    private void select(Page page) {
        if (invalidated) return;
        cancelConfirm();
        paperTab.pseudoClassStateChanged(ACTIVE, page == Page.PAPER);
        quizTab.pseudoClassStateChanged(ACTIVE, page == Page.QUIZ);
        planTab.pseudoClassStateChanged(ACTIVE, page == Page.PLAN);
        root.setCenter(switch (page) {
            case PAPER -> paper.content();
            case QUIZ -> quiz.content();
            case PLAN -> assignment.content();
        });
    }

    private void keys(KeyEvent e) {
        if (e.getCode() == KeyCode.ESCAPE && !ready) {
            e.consume();
            dispose();
            return;
        }
        if (busy || !ready) return;
        if (invalidated && e.getCode() != KeyCode.ESCAPE && e.getCode() != KeyCode.S) return;
        if (e.getCode() == KeyCode.ESCAPE) {
            if (confirm.isVisible()) cancelConfirm();
            else requestClose();
        } else if (e.isShortcutDown() && e.getCode() == KeyCode.S) {
            save(false);
        } else if (e.isShortcutDown() && e.getCode() == KeyCode.DIGIT1) {
            select(Page.PAPER);
        } else if (e.isShortcutDown() && e.getCode() == KeyCode.DIGIT2) {
            select(Page.QUIZ);
        } else if (e.isShortcutDown() && e.getCode() == KeyCode.DIGIT3) {
            select(Page.PLAN);
        } else if (e.isShortcutDown() && e.getCode() == KeyCode.ENTER) {
            if (root.getCenter() == quiz.content()) quiz.parse();
            else if (root.getCenter() == assignment.content()) assignment.prepare();
            else paper.preview(true);
        } else return;
        e.consume();
    }

    private void append(String text) {
        if (!paper.append(text)) return;
        select(Page.PAPER);
        paper.content().show(false);
        note("已将当前答案追加到正文。未填写的题目标为待补充，请在预览后核对。", false);
    }

    void appendDraft(String text, boolean pending) {
        if (!paper.append(text)) return;
        select(Page.PAPER);
        paper.content().show(false);
        note(pending ? "已追加草稿。请逐项补全标为【待补】的内容。"
                : "已追加草稿，原文保留。请核对推导和结论。", pending);
    }

    private void transfer(StudyAssignment.Plan plan, boolean replace) {
        Runnable apply = () -> {
            if (replace) paper.outline(plan.title(), plan.outline());
            else if (!paper.append("## " + plan.title() + "\n\n" + plan.outline())) return;
            select(Page.PAPER);
            paper.content().show(false);
            note("提纲已放入文稿。请补充各项内容，并在提交前对照原始要求核对。", false);
        };
        if (replace && paper.hasText()) ask("替换当前标题和正文？小测与清单将保留。", "替换文稿", apply);
        else apply.run();
    }

    void changed() {
        if (!ready) return;
        cancelConfirm();
        dirty = true;
        status();
    }

    private void status() {
        status.setText(!ready ? "加载中" : dirty ? "未保存" : version == 0 ? "新草稿" : "已保存");
        save.setDisable(!ready || !dirty && version != 0);
    }

    private void requestClose() {
        if (busy && ready) return;
        if (!dirty) {
            dispose();
            return;
        }
        ask("保留这次修改？", "保存并关闭", () -> save(true));
        var discard = button("放弃修改", "不保留未保存的修改并关闭", "text-button", this::dispose);
        discard.setId("study-discard");
        confirm.getChildren().add(2, discard);
    }

    void ask(String text, String action, Runnable confirmed) {
        var hint = paragraph(text, "warning-text");
        HBox.setHgrow(hint, Priority.ALWAYS);
        confirmAction = confirmed;
        var ok = button(action, action, "change-status", () -> {
            var target = confirmAction;
            cancelConfirm();
            if (target != null) target.run();
        });
        ok.setId("study-confirm");
        var cancel = button("取消", "保留当前编辑", "theme", this::cancelConfirm);
        confirm.getChildren().setAll(hint, ok, cancel);
        confirm.setVisible(true);
    }

    private void cancelConfirm() {
        confirmAction = null;
        confirm.setVisible(false);
        confirm.getChildren().clear();
    }

    void note(String text, boolean warning) {
        note.setText(text);
        note.getStyleClass().removeAll("warning-text", "muted");
        note.getStyleClass().add(warning ? "warning-text" : "muted");
    }

    void limit(TextInputControl field, int maximum) {
        field.setTextFormatter(new TextFormatter<String>(change -> {
            var text = change.getControlNewText();
            if (text.length() > maximum || text.codePoints().anyMatch(c -> Character.isISOControl(c)
                    && c != '\n' && c != '\t')) {
                note("输入超过 " + maximum + " 字符或包含不可用的控制符，原内容已保留。", true);
                return null;
            }
            return change;
        }));
    }

    private void save(boolean close) {
        if (!ready || busy) return;
        Draft draft;
        try {
            draft = paper.draft(quiz.text(), quiz.answers(), assignment.text(), assignment.reviewed(), quiz.fingerprint());
        } catch (IllegalStateException stale) {
            select(Page.QUIZ);
            note("题目有变化，先重新解析或还原原题再保存。", true);
            return;
        } catch (IllegalArgumentException invalid) {
            note("请核对草稿长度和文字格式。", true);
            return;
        }
        long expected = version;
        note("正在保存…", false);
        work(() -> study.save(slot, expected, draft).toCompletableFuture().get(), saved -> {
            version = saved.version();
            dirty = false;
            status();
            if (close || invalidated) dispose();
            else note("已加密保存到离线工作区。重开同一入口即可继续编辑。", false);
        }, "保存失败，编辑内容仍在当前窗口。");
    }

    <T> void work(Callable<T> action, Consumer<T> complete, String failure) {
        if (busy || disposed) return;
        cancelConfirm();
        busy = true;
        root.setDisable(true);
        worker.execute(() -> {
            try {
                T value = action.call();
                Platform.runLater(() -> {
                    if (finish(true)) complete.accept(value);
                });
            } catch (Exception | LinkageError problem) {
                Throwable cause = problem;
                while ((cause instanceof CompletionException || cause instanceof ExecutionException)
                        && cause.getCause() != null) cause = cause.getCause();
                String feedback = cause instanceof PaperFormula.LayoutError || cause instanceof StudyAssistant.Failure
                        || cause instanceof WorkspaceStudy.NoPreview
                        ? cause.getMessage()
                        : cause instanceof ConcurrentModificationException ? "内容已发生变化。请保留当前修改，重新读取后再核对。"
                        : failure;
                Platform.runLater(() -> {
                    if (finish(false)) note(feedback, true);
                });
            }
        });
    }

    private boolean finish(boolean success) {
        if (disposed) return false;
        busy = false;
        root.setDisable(false);
        if (!ready && !success) {
            status.setText("载入失败");
            paperTab.setDisable(true);
            quizTab.setDisable(true);
            planTab.setDisable(true);
            assignment.content().setDisable(true);
            paper.content().setDisable(true);
            quiz.content().setDisable(true);
            save.setDisable(true);
        }
        return true;
    }

    Optional<WorkspaceStudy.CourseQuiz> course() { return course; }
    Optional<StudyAssistant> assistant() { return course.isPresent() ? Optional.empty() : study.assistant(); }
    Optional<StudyHandwriting> handwriting() { return study.handwriting(); }
    Stage stage() { return window; }
}
