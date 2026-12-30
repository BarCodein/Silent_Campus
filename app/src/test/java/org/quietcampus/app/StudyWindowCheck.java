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
import com.google.gson.JsonParser;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.CourseConnector;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.desktop.SampleSelection;
import org.quietcampus.desktop.WorkspaceWindow;
import org.quietcampus.desktop.WorkspaceCommand;
import org.quietcampus.desktop.WorkspaceSettings;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.spec.SecretKeySpec;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Real practice host with a synthetic provider response, isolated budget and local folder picker. */
public final class StudyWindowCheck {
    private static final SecretKeySpec KEY = new SecretKeySpec(new byte[32], "AES");
    private final Path directory;
    private final Path outputs;
    private final Clock clock = Clock.systemDefaultZone();
    private final Instant profileStart = clock.instant().minusSeconds(90);
    private final AtomicInteger sends = new AtomicInteger();
    private PersonalHost currentHost;
    private int checks;

    private StudyWindowCheck(Path directory) throws Exception {
        this.directory = directory;
        this.outputs = Files.createDirectory(directory.resolve("pages"));
        Files.writeString(directory.resolve("reviews-v1.json"),
                "{\"version\":1,\"count\":0,\"microYuan\":0,\"uncertain\":0}");
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Empty fixture path required");
        Path directory = Files.createDirectory(Path.of(args[0]).toAbsolutePath());
        try {
            var checks = new StudyWindowCheck(directory);
            if (Boolean.getBoolean("qc.onlyChatWindows")) {
                Platform.startup(() -> Platform.setImplicitExit(false));
                checks.verifyChatCenter();
            } else if (Boolean.getBoolean("qc.onlyCourseWindows")) {
                Platform.startup(() -> Platform.setImplicitExit(false));
                checks.verifyLiveCourses();
            } else {
                checks.run();
            }
        } finally {
            Platform.exit();
        }
    }

    private WorkspaceWindow.Handle start() {
        return start(null);
    }

    private WorkspaceWindow.Handle start(CourseSources courses) {
        var db = new PrivateWorkspace(directory.resolve("practice.qc"), KEY);
        var sync = courses == null ? WorkspaceApplication.practice(db, clock, profileStart)
                : WorkspaceApplication.practice(db, clock, profileStart, courses);
        var service = new DeepSeekStudy(directory, (p, request) -> () -> {
            if (Platform.isFxApplicationThread()) throw new AssertionError("Model call on FX thread");
            sends.incrementAndGet();
            var json = JsonParser.parseString(new String(request, StandardCharsets.UTF_8)).getAsJsonObject();
            var md = json.getAsJsonArray("messages").get(1).getAsJsonObject().get("content").getAsString();
            String id = md.lines().findFirst().orElseThrow().substring("requestId: ".length());
            String response = md.contains("# 小测") ? StudyModelSamples.quiz(id)
                    : StudyModelSamples.assignment(id);
            return StudyModelSamples.envelope(response).getBytes(StandardCharsets.UTF_8);
        });
        var host = new PersonalHost(db, directory.resolve("local.db"), WorkspaceApplication.samples(),
                clock, sync, receive -> { throw new AssertionError("Unexpected foreground capture"); }, service);
        currentHost = host;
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
            click("quiz-model");
            until("preview only", () -> field("study-model-preview").contains("## [Q1]")
                    && node("study-model-run").isDisabled() && sends.get() == 0);
            screenshot("quiz-consent", "study-model-dialog");
            click("study-model-cancel");
            until("cancel preserved", () -> !visible("study-model-dialog") && sends.get() == 0
                    && ((RadioButton) node("quiz-choice-C")).isSelected());
            click("quiz-model");
            click("study-model-consent");
            click("study-model-run");
            until("only draft", () -> field("study-model-result").contains("6.5") && sends.get() == 1
                    && ((Label) node("quiz-progress")).getText().contains("已填 1 题"));
            screenshot("quiz-proposal", "study-model-dialog");
            click("study-model-accept");
            expect("quiz-progress", "已填 4 题");
            until("preserved user choice", () -> ((RadioButton) node("quiz-choice-C")).isSelected());
            screenshot("quiz");
            edit("study-questions", "[填空] 1 + 1 = ____");
            until("changed question", () -> node("quiz-append").isDisabled());
            until("no stale model", () -> node("quiz-model").isDisabled());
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
            click("study-plan-tab");
            click("requirements-calculation");
            click("study-confirm");
            until("calculation sample", () -> field("study-requirements").startsWith("小车做直线运动"));
            click("requirements-model");
            until("requirements only", () -> field("study-model-preview").contains("平均速度")
                    && !field("study-model-preview").contains("独立任务草稿") && sends.get() == 1);
            click("study-model-consent");
            click("study-model-run");
            until("proposal", () -> field("study-model-result").contains("8.00 m/s") && sends.get() == 2);
            screenshot("assignment-proposal", "study-model-dialog");
            click("study-model-accept");
            until("append with consent", () -> field("study-body").startsWith("独立任务草稿")
                    && field("study-body").contains("8.00 m/s"));
            click("study-save");
            expect("study-note", "已加密保存");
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
            if (tasks.stream().noneMatch(t -> notes.read(Optional.of(t.id())).draft()
                    .filter(d -> d.body().startsWith("独立任务草稿") && d.body().contains("8.00 m/s")).isPresent())) {
                throw new AssertionError("Accepted assignment not restored");
            }
            if (sends.get() != 2 || StudyBudget.used(directory) != 800) throw new AssertionError("Unexpected usage");
        }
        System.out.println("STUDY_WINDOW_OK checks=" + checks + " paste=5 plugin=5 png=1 pdf=1 reopened=true taskDraft=true");
        verifyCourses();
        verifyInstalledPlatforms();
        verifyLiveCourses();
    }

    private void verifyCourses() throws Exception {
        var first = start();
        try {
            first.ready().toCompletableFuture().get(18, TimeUnit.SECONDS);
            clickText("来源");
            click("load-course-samples");
            until("course activation", () -> !visible("load-course-samples"));
            clickText("简报");
            edit("workspace-search", "波的叠加");
            until("lesson in briefing", () -> node("entries") instanceof ListView<?> entries
                    && entries.getItems().size() == 1 && !visible("study-course-quiz"));
            expect("detail-title", "波的叠加");
            until("lesson is informational", () -> node("detail-title").getScene().getRoot()
                    .lookupAll(".label").stream().anyMatch(n -> n instanceof Label label
                            && visible(label) && label.getText().contains("无法据此确认本人")));
            screenshot("course-briefing", "entries");
            openCourse();
            expect("study-note", "已核对课程题面");
            until("passive source", () -> node("study-questions") instanceof TextInputControl text
                    && !text.isEditable() && text.getText().contains("二加三")
                    && !visible("quiz-model") && !visible("quiz-import"));
            click("quiz-rehearse-example");
            expect("study-note", "示例答案 · 本地回读一致，已填 2 题，未动 1 题");
            expect("quiz-progress", "已填 0 题");
            click("quiz-choice-B");
            click("quiz-next");
            click("quiz-choice-A");
            click("quiz-choice-C");
            click("quiz-rehearse");
            expect("study-note", "我的答案 · 本地回读一致，已填 2 题，未动 1 题");
            screenshot("course-rehearsal");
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
            openCourse();
            expect("study-note", "已核对题面并恢复加密草稿");
            until("same option B", () -> node("quiz-choice-B") instanceof RadioButton b && b.isSelected());
            click("quiz-next");
            until("same two choices", () -> node("quiz-choice-A") instanceof CheckBox a && a.isSelected()
                    && node("quiz-choice-C") instanceof CheckBox c && c.isSelected());
            click("quiz-next");
            until("review untouched", () -> node("quiz-choice-A") instanceof RadioButton a && !a.isSelected()
                    && node("quiz-choice-B") instanceof RadioButton b && !b.isSelected());
            click("quiz-choice-A");
            currentHost.setPaused(PracticeCourses.COURSE, true).toCompletableFuture().get(8, TimeUnit.SECONDS);
            until("revoked sheet hidden", () -> study() != null && !visible("study-questions"));
            fx(() -> { requestClose(); return null; });
            click("study-discard");
            until("discard required for unsaved edits", () -> study() == null);
            currentHost.setPaused(PracticeCourses.COURSE, false).toCompletableFuture().get(8, TimeUnit.SECONDS);
        } finally {
            second.close();
            second.closed().toCompletableFuture().get(18, TimeUnit.SECONDS);
        }
        verifyDelayedPreview();
        if (sends.get() != 2 || StudyBudget.used(directory) != 800) throw new AssertionError("Course used a model");
        System.out.println("COURSE_WINDOW_OK totalChecks=" + checks + " filled=2 untouched=1 reopened=true sends=0");
    }

    private void openCourse() throws Exception {
        selectCourse();
        expect("quiz-count", "1 / 3");
    }

    private void selectCourse() throws Exception {
        selectCourse("数学小测");
    }

    private void selectCourse(String query) throws Exception {
        clickText("任务");
        edit("workspace-search", query);
        until("course selected", () -> {
            if (!(node("entries") instanceof ListView<?> entries) || entries.getItems().size() != 1) return false;
            entries.getSelectionModel().selectFirst();
            return true;
        });
        click("study-course-quiz");
    }

    private void verifyInstalledPlatforms() throws Exception {
        var first = start();
        String[] queries = {"公开课 基础运算测验", "SPOC 基础运算测验", "雨课堂 数学基础"};
        String written = "首项为 2，公差为 3。\n第十项为 2 + 9 × 3 = 29。";
        try {
            first.ready().toCompletableFuture().get(18, TimeUnit.SECONDS);
            clickText("来源");
            until("independent platform buttons", () -> visible("load-platform-mooc")
                    && visible("load-platform-yuketang") && !visible("load-course-samples"));
            screenshot("platform-choices", "source-summary");
            click("load-platform-mooc");
            until("only classroom still offered", () -> visible("load-platform-yuketang")
                    && !visible("load-platform-mooc"));
            click("load-platform-yuketang");
            until("classroom active", () -> !visible("load-platform-yuketang"));
            clickText("简报");
            edit("workspace-search", "量子力学");
            expect("detail-title", "量子力学");
            for (int index = 0; index < queries.length; index++) {
                selectCourse(queries[index]);
                expect("study-note", "已核对课程题面");
                expect("quiz-count", "1 / 3");
                expect("quiz-progress", "已填 0 题");
                click("quiz-rehearse-example");
                expect("study-note", "已填 2 题，未动 1 题");
                click(index == 1 ? "quiz-choice-A" : "quiz-choice-B");
                if (index == 2) {
                    click("quiz-next");
                    click("quiz-choice-A");
                    click("quiz-choice-C");
                }
                click("quiz-rehearse");
                expect("study-note", index == 2 ? "我的答案 · 本地回读一致，已填 2 题" : "我的答案 · 本地回读一致，已填 1 题");
                if (index == 2) screenshot("platform-yuketang");
                click("study-save");
                expect("study-note", "已加密保存");
                closeStudy();
            }
            selectCourse("SPOC 等差数列作业");
            expect("quiz-count", "1 / 2");
            until("no unrelated example answer", () -> !visible("quiz-rehearse-example"));
            edit("quiz-answer", "14");
            click("quiz-next");
            edit("quiz-answer", written);
            click("quiz-rehearse");
            expect("study-note", "本地回读一致，已填 2 题，未动 0 题");
            screenshot("platform-written");
            click("study-save");
            expect("study-note", "已加密保存");
            closeStudy();
        } finally {
            first.close();
            first.closed().toCompletableFuture().get(18, TimeUnit.SECONDS);
        }
        var reopened = start();
        try {
            reopened.ready().toCompletableFuture().get(18, TimeUnit.SECONDS);
            clickText("来源");
            until("all choices restored", () -> !visible("load-platform-mooc") && !visible("load-platform-yuketang"));
            for (int index = 0; index < queries.length; index++) {
                selectCourse(queries[index]);
                expect("study-note", "已核对题面并恢复加密草稿");
                String choice = index == 1 ? "quiz-choice-A" : "quiz-choice-B";
                until("answer isolated by binding", () -> node(choice) instanceof RadioButton b && b.isSelected());
                expect("quiz-progress", index == 2 ? "已填 2 题" : "已填 1 题");
                closeStudy();
            }
            selectCourse("SPOC 等差数列作业");
            expect("study-note", "已核对题面并恢复加密草稿");
            until("fill text recovered", () -> field("quiz-answer").equals("14"));
            click("quiz-next");
            until("multiline recovered", () -> field("quiz-answer").equals(written));
            closeStudy();
            edit("workspace-search", "公开课 基础运算测验");
            expect("detail-title", "基础运算测验");
            screenshot("platform-mooc", "entries");
        } finally {
            reopened.close();
            reopened.closed().toCompletableFuture().get(18, TimeUnit.SECONDS);
        }
        if (sends.get() != 2 || StudyBudget.used(directory) != 800) throw new AssertionError("Unexpected model call");
        System.out.println("PLATFORM_WINDOW_OK totalChecks=" + checks + " scopes=3 reopened=true sends=0");
    }

    /** No platform credentials, browser, DWS, application data directory, or model provider. */
    static class SyntheticCourses implements CourseConnector {
        final String platform;
        final AtomicInteger reads = new AtomicInteger();
        final AtomicInteger closed = new AtomicInteger();
        volatile Context opened;
        volatile boolean notices;
        volatile boolean reversed;
        volatile boolean empty;
        volatile long revision = 1;
        volatile InputFailure.Reason failure;
        volatile String account = "合成账号";
        volatile CountDownLatch blockRead;
        final CountDownLatch entered = new CountDownLatch(1);

        SyntheticCourses(String platform) { this.platform = platform; }

        @Override public String id() { return platform; }

        @Override public Match match(Selection selection) throws InputFailure, InterruptedException {
            if (Platform.isFxApplicationThread()) throw new AssertionError("Directory on UI thread");
            if (failure != null) throw new InputFailure(failure);
            return new Match(account, selection.courseHint(), selection.groupHint().orElse("合成期次"));
        }

        @Override public Session open(Context context) {
            opened = context;
            return new SampleSession(context);
        }

        class SampleSession implements Session, QuizDiscovery {
            private final Context context;

            SampleSession(Context context) { this.context = context; }
            @Override public String id() { return platform; }
            @Override public Origin origin() { return Origin.LIVE; }
            @Override public int apiMajor() { return API_MAJOR; }
            @Override public void close() { closed.incrementAndGet(); }

            @Override public Page pull(SourceKey key, Optional<String> cursor) throws InputFailure, InterruptedException {
                if (failure != null) throw new InputFailure(failure);
                if (context.bindings().stream().noneMatch(b -> b.source().equals(key))) throw new AssertionError();
                if (!context.accountLabel().equals(account)) throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                var when = context.clock().instant().minusSeconds(2);
                var start = java.time.LocalDate.now(context.clock()).atStartOfDay(context.clock().getZone()).toInstant();
                if (empty) return new Page(List.of(), Optional.empty(), false);
                if (platform.equals("yuketang")) {
                    var log = new RawItem(new ItemKey(key, "same"), 1, RawItem.Kind.LESSON, "合成课堂日志",
                            "本节讲解作业和随堂小测", when, Optional.empty(), RawItem.Progress.UNKNOWN);
                    var notice = new RawItem(new ItemKey(key, "event"), revision, RawItem.Kind.ANNOUNCEMENT,
                            "随堂小测开放", "请立即查看，本条不代表签到", when, Optional.empty(), RawItem.Progress.OPEN);
                    return new Page(notices ? List.of(log, notice) : List.of(log), Optional.empty(), false);
                }
                var actual = reversed ? CourseConnectorHost.Slot.CLASS.source : key;
                var quiz = new RawItem(new ItemKey(actual, "same"), revision, RawItem.Kind.QUIZ,
                        "合成单元测验 " + key.scope(), "目录", when, Optional.of(start.plusSeconds(86400 * (1 + revision))),
                        "spoc".equals(key.scope()) ? RawItem.Progress.DONE : RawItem.Progress.OPEN);
                var work = new RawItem(new ItemKey(key, "work"), 1, RawItem.Kind.ASSIGNMENT, "合成课程作业",
                        "目录", when, Optional.of(start.plusSeconds(259200)), RawItem.Progress.OPEN);
                return new Page(List.of(quiz, work), Optional.of("version-" + revision), false);
            }

            @Override public Optional<Target> locate(RawItem item) {
                return Optional.of(new Target(item.key(), item.revision(), "review"));
            }

            @Override public Sheet read(Target target) throws InterruptedException {
                reads.incrementAndGet();
                entered.countDown();
                if (blockRead != null && !blockRead.await(6, TimeUnit.SECONDS)) throw new AssertionError();
                return new Sheet(target, List.of(new Question("one", Kind.SINGLE, "只在内存中的合成问题",
                        List.of(new Choice("a", "四"), new Choice("b", "五")))));
            }
        }
    }

    static PersonalHost personal(Path root, Clock clock, List<CourseConnector> factories) throws Exception {
        Files.createDirectories(root.resolve("MOOC-P0/Chrome"));
        Files.createDirectories(root.resolve("Yuketang-P0/Chrome"));
        var db = new PrivateWorkspace(root.resolve("private.qc"), KEY);
        var teaching = new CourseConnectorHost(db, clock, root, factories);
        var samples = WorkspaceApplication.samples();
        var sync = PersonalSync.connected(query -> new HistoryReader.Batch(query.source(), List.of(),
                HistoryReader.Coverage.COMPLETE, Optional.empty()), samples.keySet(), db, clock,
                clock.instant().minusSeconds(90), null, teaching);
        return new PersonalHost(db, root.resolve("state.db"), samples, clock, sync,
                receive -> { throw new AssertionError("Unexpected monitor"); }, null);
    }

    private void verifyLiveCourses() throws Exception {
        var root = directory.resolve("synthetic");
        var mooc = new SyntheticCourses("mooc");
        var lesson = new SyntheticCourses("yuketang");
        var host = personal(root, clock, List.of(mooc, lesson));
        var first = host.open();
        int before = sends.get();
        try {
            first.ready().toCompletableFuture().get(18, TimeUnit.SECONDS);
            clickText("来源");
            for (String section : List.of("mooc", "classroom")) {
                click("manage-courses");
                click("find-" + section);
                until("label and visible account field", () -> node("course-account-label") instanceof Label caption
                        && node("course-account") instanceof javafx.scene.control.TextField field
                        && caption.getLabelFor() == field && visible(field)
                        && field.getBorder() != null && !field.getBorder().getStrokes().isEmpty());
                edit("course-account", "合成账号");
                until("needs explicit consent", () -> node("confirm-course").isDisabled());
                edit("course-account", "  \u3000");
                click("agree-course");
                until("blank name rejected even with consent", () -> node("confirm-course").isDisabled());
                edit("course-account", "合成账号");
                click("confirm-course");
                until("bound", () -> host.courses().orElseThrow().options().stream().anyMatch(o ->
                        o.id().equals(section) && o.state() == org.quietcampus.desktop.WorkspaceCourses.State.ENABLED));
                click("close-course");
            }
            selectLiveTask();
            click("course-preview");
            click("read-course-question");
            expect("course-question", "只在内存中的合成问题");
            Label original = fx(() -> (Label) node("course-question"));
            click("close-course");
            until("question cleared", () -> original.getText().isEmpty() && !visible("course-question")
                    && !visible("study-for-task"));
            clickText("简报");
            edit("workspace-search", "合成课堂日志");
            until("lesson briefing", () -> node("entries") instanceof ListView<?> rows && rows.getItems().size() == 1);
        } finally {
            first.close();
            first.closed().toCompletableFuture().get(18, TimeUnit.SECONDS);
        }
        var next = personal(root, clock, List.of(mooc, lesson)).open();
        try {
            next.ready().toCompletableFuture().get(18, TimeUnit.SECONDS);
            clickText("来源");
            click("manage-courses");
            until("bindings restored", () -> !visible("find-mooc") && visible("find-spoc") && !visible("find-classroom"));
            click("close-course");
            selectLiveTask();
            click("course-preview");
            click("read-course-question");
            expect("course-problem", "读取机会已用完");
            click("close-course");
        } finally {
            next.close();
            next.closed().toCompletableFuture().get(18, TimeUnit.SECONDS);
        }
        if (mooc.reads.get() != 1 || sends.get() != before) throw new AssertionError("Unexpected read or send");
        System.out.println("COURSE_HOST_WINDOW_OK synthetic=true checks=" + checks + " reopened=true sends=0");
    }

    private void selectLiveTask() throws Exception {
        clickText("任务");
        edit("workspace-search", "合成单元测验");
        until("personal task", () -> {
            if (!(node("entries") instanceof ListView<?> rows) || rows.getItems().size() != 1) return false;
            rows.getSelectionModel().selectFirst();
            return true;
        });
    }
    private void verifyDelayedPreview() throws Exception {
        var original = PracticeCourses.examples(profileStart).preview(PracticeCourses.COURSE).orElseThrow();
        var reader = (QuizDiscovery) original.input();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var returned = new CountDownLatch(1);
        class Delayed implements PullInput, QuizDiscovery {
            boolean missing = true;
            public String id() { return reader.id(); }
            public int apiMajor() { return API_MAJOR; }
            public Origin origin() { return Origin.DEMO; }
            public Page pull(SourceKey key, Optional<String> cursor) throws InputFailure, InterruptedException {
                return original.input().pull(key, cursor);
            }
            public Optional<Target> locate(RawItem item) throws InputFailure, InterruptedException {
                if (!missing) return reader.locate(item);
                missing = false;
                return Optional.empty();
            }
            public Sheet read(Target target) throws InputFailure, InterruptedException {
                entered.countDown();
                if (!release.await(8, TimeUnit.SECONDS)) throw new AssertionError("Preview blocked close");
                var sheet = reader.read(target);
                returned.countDown();
                return sheet;
            }
        }
        var handle = start(new CourseSources(new CourseSources.Provider(new Delayed(), original.labels(), Optional.empty())));
        try {
            handle.ready().toCompletableFuture().get(18, TimeUnit.SECONDS);
            selectCourse();
            expect("study-note", "没有安全的只读预览");
            until("no stale answers", () -> field("study-questions").isBlank() && !visible("quiz-choice-B"));
            closeStudy();
            click("study-course-quiz");
            if (!entered.await(5, TimeUnit.SECONDS)) throw new AssertionError("No passive read");
            closeStudy();
            release.countDown();
            if (!returned.await(5, TimeUnit.SECONDS)) throw new AssertionError("Missing delayed result");
            clickText("来源");
            until("late result ignored", () -> study() == null && !visible("study-questions"));
        } finally {
            release.countDown();
            handle.close();
            handle.closed().toCompletableFuture().get(18, TimeUnit.SECONDS);
        }
    }

    private void verifyChatCenter() throws Exception {
        var fixture = new ChatFixture(directory);
        fixture.add(ChatFixture.GROUP, "group", "今天实验室开放", false);
        fixture.add(ChatFixture.DIRECT, "private", "请在今天 23:59 前提交实验作业", false);
        var host = fixture.host();
        var window = host.open();
        try {
            window.ready().toCompletableFuture().get(18, TimeUnit.SECONDS);
            until("private popup", () -> Window.getWindows().stream().anyMatch(w -> w instanceof Stage s
                    && s.getTitle().equals("QuietCampus · 紧急提醒") && s.isShowing()
                    && s.getScene().getRoot().lookupAll(".label").stream()
                    .anyMatch(n -> n instanceof Label l && l.getText().equals("有紧急消息待查看"))));
            clickText("查看原文");
            clickText("标为已读");
            expect("feedback", "已标为已读");
            selectChoice("inbox-category", "私聊");
            rowCount(1);
            selectChoice("inbox-folder", "未读");
            rowCount(0);
            selectChoice("inbox-category", "普通群");
            rowCount(1);
            clickText("来源");
            click("manage-chats");
            expect("chat-count", "2 / 64");
            selectChoice("group-mode-2", "白名单群 · 即时提醒");
            click("save-mode-2");
            until("mode saved", () -> node("chat-close") != null && !node("chat-close").isDisabled());
            if (fixture.loads.get() != 0) throw new AssertionError("Directory read without consent");
            click("chat-load");
            click("chat-add-0");
            expect("chat-count", "3 / 64");
            screenshot("chat-manager", "chat-count");
            click("chat-review");
            clickText("返回修改");
            click("chat-review");
            click("chat-confirm");
            until("selection committed", () -> !visible("chat-close"));
            clickText("收件箱");
            selectChoice("inbox-category", "白名单群");
            rowCount(1);
            screenshot("chat-inbox", "entries");
            clickText("来源");
            var main = fx(() -> Window.getWindows().stream().filter(w -> w instanceof Stage s
                    && s.getTitle().equals("QuietCampus")).map(Stage.class::cast).findFirst().orElseThrow());
            fx(() -> { main.setIconified(true); return null; });
            until("minimized", main::isIconified);
            fixture.advance(15);
            fixture.add(ChatFixture.GROUP, "background", "后台窗口定位样本", false);
            host.execute(new WorkspaceCommand.Refresh()).toCompletableFuture().get(10, TimeUnit.SECONDS);
            until("background popup", () -> main.isIconified() && Window.getWindows().stream()
                    .anyMatch(w -> w instanceof Stage s && s.isShowing() && s.getTitle().equals("QuietCampus · 紧急提醒")));
            clickText("查看原文");
            until("restored to original", () -> main.isShowing() && !main.isIconified()
                    && main.getScene().getRoot().lookupAll(".label").stream()
                    .anyMatch(n -> n instanceof Label label && visible(n) && label.getText() != null
                            && label.getText().contains("后台窗口定位样本")));
            clickText("标为已读");
            expect("feedback", "已标为已读");
            host.execute(new WorkspaceCommand.Settings(new WorkspaceSettings(false, true, false, 10, List.of())))
                    .toCompletableFuture().get(10, TimeUnit.SECONDS);
            fixture.advance(10);
            fixture.add(ChatFixture.DIRECT, "disabled", "关闭提醒样本", false);
            host.execute(new WorkspaceCommand.Refresh()).toCompletableFuture().get(10, TimeUnit.SECONDS);
            selectChoice("inbox-category", "私聊");
            rowCount(2);
            if (fx(() -> Window.getWindows().stream().anyMatch(w -> w instanceof Stage s
                    && s.getTitle().equals("QuietCampus · 紧急提醒") && s.isShowing()))) {
                throw new AssertionError("Unexpected notice while disabled");
            }
            host.execute(new WorkspaceCommand.Settings(WorkspaceSettings.defaults()))
                    .toCompletableFuture().get(10, TimeUnit.SECONDS);
        } finally {
            window.close();
            window.closed().toCompletableFuture().get(18, TimeUnit.SECONDS);
        }
        fixture.advance(30);
        var reopened = fixture.host().open();
        try {
            reopened.ready().toCompletableFuture().get(18, TimeUnit.SECONDS);
            clickText("收件箱");
            selectChoice("inbox-category", "私聊");
            selectChoice("inbox-folder", "已读");
            rowCount(1);
            clickText("来源");
            click("manage-chats");
            expect("chat-count", "3 / 64");
            click("chat-stop-0");
            click("chat-review");
            click("chat-confirm");
            until("stopped", () -> !visible("chat-close"));
            click("manage-chats");
            expect("chat-count", "2 / 64");
            click("chat-close");
            until("no replay", () -> Window.getWindows().stream().noneMatch(w -> w instanceof Stage s
                    && s.getTitle().equals("QuietCampus · 紧急提醒") && s.isShowing()));
        } finally {
            reopened.close();
            reopened.closed().toCompletableFuture().get(18, TimeUnit.SECONDS);
        }
        until("clean exit", () -> Window.getWindows().stream().noneMatch(Window::isShowing));
        System.out.println("CHAT_WINDOWS_OK checks=" + checks + " directoryReads=" + fixture.loads.get());
    }

    private void selectChoice(String id, String label) throws Exception {
        until(id + " " + label, () -> {
            if (!(node(id) instanceof javafx.scene.control.ChoiceBox<?> c) || !visible(c) || c.isDisabled()) return false;
            for (int index = 0; index < c.getItems().size(); index++) {
                if (label.equals(c.getItems().get(index).toString())) {
                    c.getSelectionModel().select(index);
                    return true;
                }
            }
            return false;
        });
    }

    private void rowCount(int size) throws Exception {
        until("filtered rows " + size, () -> node("entries") instanceof javafx.scene.control.ListView<?> rows
                && rows.getItems().size() == size);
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
        screenshot(name, null);
    }

    private void screenshot(String name, String rootId) throws Exception {
        var image = fx(() -> {
            var scene = rootId == null ? study().getScene() : node(rootId).getScene();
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
