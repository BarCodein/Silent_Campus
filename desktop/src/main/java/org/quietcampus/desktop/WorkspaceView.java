package org.quietcampus.desktop;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.util.Duration;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.time.Clock;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static org.quietcampus.desktop.Controls.*;
import static org.quietcampus.desktop.WorkspaceCommand.Kind.*;

final class WorkspaceView {
    private enum MessageFilter {
        ALL("全部消息", row -> true),
        PRIVATE("私聊", row -> row.flags().filter(MessageFlags::privateChat).isPresent()),
        MENTION("提及我", row -> row.flags().filter(MessageFlags::mentioned).isPresent()),
        IMPORTANT("重要联系人", row -> row.flags().filter(MessageFlags::importantContact).isPresent()),
        SILENT("已静默", AgendaEntry::silent),
        ATTENDANCE("签到卡片", row -> row.flags()
                .filter(value -> value.card() != MessageFlags.CardHint.NONE).isPresent()),
        WHITE("白名单群", GroupMode.IMPORTANT), NORMAL("普通群", GroupMode.NORMAL), BLACK("黑名单群", GroupMode.MUTED);

        final String caption;
        final Predicate<AgendaEntry> matches;
        private GroupMode mode;

        MessageFilter(String caption, GroupMode mode) {
            this(caption, entry -> true);
            this.mode = mode;
        }

        boolean accepts(AgendaEntry row, WorkspaceSnapshot snapshot) {
            if (mode == null) return matches.test(row);
            var activity = snapshot.activity().get(row.evidence().getFirst().source());
            return activity != null && activity.groupMode().filter(mode::equals).isPresent();
        }

        MessageFilter(String caption, Predicate<AgendaEntry> matches) {
            this.caption = caption;
            this.matches = matches;
        }

        public String toString() { return caption; }
    }

    private enum Page {
        TODAY("今日", WorkspaceIcon.CALENDAR), INBOX("收件箱", WorkspaceIcon.INBOX),
        TASKS("任务", WorkspaceIcon.TASKS), BRIEFING("简报", WorkspaceIcon.BRIEFING),
        SOURCES("来源", WorkspaceIcon.SOURCES), FOCUS_TIME("专注", WorkspaceIcon.FOCUS),
        PREFERENCES("设置", WorkspaceIcon.SETTINGS);

        final String caption;
        final WorkspaceIcon icon;
        Page(String caption, WorkspaceIcon icon) {
            this.caption = caption;
            this.icon = icon;
        }
    }

    private final Clock clock;
    private final WorkspaceServices services;
    private StudyWindow studyWindow;
    private CourseWindow courseWindow;
    private final Set<SourceKey> expandedCourses = new java.util.HashSet<>();
    private RawItem openEvidence;
    private Task openTask;
    private final Set<WorkspaceCommand.Kind> available;
    private final Consumer<WorkspaceCommand> submit;
    private final BiConsumer<SourceKey, Boolean> pause;
    private final ChoiceBox<MessageFilter> category = new ChoiceBox<>();
    private final ChoiceBox<InboxActions.Filter> folder = new ChoiceBox<>();
    private final InboxActions inbox;
    private boolean hasFlags;
    private final BooleanProperty busy = new SimpleBooleanProperty();
    private final Timeline timer;
    private final Scene scene;
    private final BorderPane root = new BorderPane();
    private final BorderPane split = new BorderPane();
    private final ListView<AgendaEntry> list = new ListView<>();
    private final Label heading = label("", "heading");
    private final Label brand = label("QuietCampus", "brand");
    private final Label count = label("", "muted");
    private final Label status = paragraph("", "muted");
    private final Label feedback = paragraph("", "accent-text");
    private final Label policy = label("关闭窗口将退出", "small");
    private final TextField search = new TextField();
    private final CheckBox deadlines = new CheckBox("只看有截止的事项");
    private final Button scope = button("", "取消来源筛选", "text-button");
    private final Button theme = button("深色", "切换明暗主题", "theme");
    private final Button alerts = button("", "查看待阅紧急提醒", "text-button");
    private final EnumMap<Page, Button> tabs = new EnumMap<>(Page.class);
    private final VBox sidebar = new VBox(13);
    private final Button back = button("‹  返回列表", "返回事项列表，Esc", "text-button", this::back);
    private final WorkspaceTools tools;
    private final WorkspaceEditors editors;
    private final boolean manual;
    private final Button create;
    private ReadingPane reading;
    private Agenda agenda;
    private WorkspaceSnapshot previous;
    private WorkspaceCourses.ExerciseUpdate exerciseUpdate;
    private boolean transientBusyMessage;
    private final Set<SourceKey> recoveryGaps = new java.util.HashSet<>();
    private Page page = Page.TODAY;
    private Optional<SourceKey> source = Optional.empty();
    private boolean compact;
    private boolean detailOpen;
    private boolean changing;
    private boolean refreshing;
    private boolean dark;
    private ZonedDateTime now;
    private Place origin;
    private Runnable firstLink;

    private record Place(Page page, String query, boolean deadlines, Optional<SourceKey> source,
                         MessageFilter category, InboxActions.Filter folder, UUID task, ItemKey item, double scroll) {}

    WorkspaceView(Clock clock, Set<WorkspaceCommand.Kind> available, Consumer<WorkspaceCommand> submit,
                  BiConsumer<SourceKey, Boolean> pause, Runnable exit, boolean manual, InboxActions.Access access,
                  WorkspaceEditors.Runner runner, WorkspaceServices services) {
        this.clock = clock;
        this.services = services;
        this.available = available;
        this.submit = submit;
        this.pause = pause;
        now = ZonedDateTime.now(clock);
        tools = new WorkspaceTools(available, submit, busy, () -> navigate(Page.PREFERENCES),
                services, clock, this::message);
        var bounds = Screen.getPrimary().getVisualBounds();
        scene = new Scene(root, Math.min(1120, bounds.getWidth() * .91), Math.min(760, bounds.getHeight() * .89));
        scene.getStylesheets().add(getClass().getResource("inbox.css").toExternalForm());
        this.manual = manual;
        editors = new WorkspaceEditors(scene, clock.getZone(), busy, runner, this::message, this::showTask);
        inbox = new InboxActions(access, busy, runner, this::message, this::filter, editors::followUp,
                id -> jumpFromSelection(() -> showTask(id)));
        create = button("新建任务", "新建本地手工任务，Ctrl + N", "change-status", () -> editors.task(null, false));
        create.disableProperty().bind(busy);
        create.managedProperty().bind(create.visibleProperty());
        var header = new HBox(8, brand, spacer());
        brand.setGraphic(WorkspaceIcon.CAMPUS.graphic());
        header.setAlignment(Pos.CENTER_LEFT);
        theme.setOnAction(event -> {
            dark = !dark;
            root.pseudoClassStateChanged(PseudoClass.getPseudoClass("dark"), dark);
            theme.setText(dark ? "浅色" : "深色");
        });
        if (available.contains(REFRESH)) {
            var refresh = button("刷新", "刷新工作区，F5", "text-button", this::refresh);
            refresh.setGraphic(WorkspaceIcon.REFRESH.graphic());
            refresh.disableProperty().bind(busy);
            header.getChildren().add(refresh);
        }
        header.getChildren().addAll(theme, button("退出", "退出 QuietCampus", "text-button", exit));
        var navigation = new FlowPane(4, 3);
        for (Page tab : Page.values()) {
            var button = button(tab.caption, tab.caption + "，Ctrl + " + (tab.ordinal() + 1),
                    "nav", () -> navigate(tab));
            button.setGraphic(tab.icon.graphic());
            tabs.put(tab, button);
            navigation.getChildren().add(button);
        }
        if (services.study().isPresent()) {
            var study = button("作业与小测", "打开离线作业与小测工作台，Ctrl + 8", "nav", () -> openStudy(null));
            study.setId("study-open");
            study.setGraphic(WorkspaceIcon.STUDY.graphic());
            navigation.getChildren().add(study);
        }
        var top = new VBox(8, header, navigation);
        top.getStyleClass().add("header");
        root.setTop(top);
        alerts.setVisible(false);
        alerts.setGraphic(WorkspaceIcon.BELL.graphic());
        alerts.managedProperty().bind(alerts.visibleProperty());
        var footer = new HBox(10, alerts, status, spacer(), policy);
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("footer");
        status.setId("source-summary");
        feedback.setId("feedback");
        feedback.getStyleClass().add("notification");
        feedback.managedProperty().bind(feedback.textProperty().isNotEmpty());
        feedback.visibleProperty().bind(feedback.managedProperty());
        root.setBottom(new VBox(feedback, footer));
        setupList();
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::keys);
        scene.widthProperty().addListener((observable, previous, width) -> resize(width.doubleValue()));
        resize(scene.getWidth());
        timer = new Timeline(new KeyFrame(Duration.seconds(1), event -> tick()));
        timer.setCycleCount(Timeline.INDEFINITE);
        timer.play();
    }

    Scene scene() { return scene; }
    InboxMark mark(ItemKey key) { return inbox.mark(key); }
    void markOffline() { brand.setText("离线体验"); }
    void stop() {
        timer.stop();
        if (studyWindow != null) studyWindow.dispose();
        if (courseWindow != null) courseWindow.dispose();
        editors.close();
    }

    private void openStudy(Task task) {
        openStudy(task, null, Optional.empty());
    }

    private void openStudy(Task task, RawItem item, Optional<WorkspaceStudy.CourseQuiz> course) {
        services.study().ifPresent(study -> {
            openEvidence = item;
            openTask = task;
            studyWindow = new StudyWindow(scene, dark, study, Optional.ofNullable(task), clock, services.studyFolder(), course);
            studyWindow.open();
        });
    }

    static boolean available(WorkspaceSnapshot snapshot, RawItem evidence) {
        var source = evidence.key().source();
        var activity = snapshot.activity().get(source);
        var state = snapshot.states().get(source);
        return activity != null && !activity.paused() && state != null
                && state.status() == org.quietcampus.core.SourceState.Status.CURRENT
                && snapshot.items().contains(evidence);
    }

    private void liveReview(Task task, VBox actions, WorkspaceCourses courses) {
        if (task.evidence().size() != 1) return;
        previous.items().stream().filter(item -> task.evidence().contains(item.key()) && courses.canPreview(item))
                .findFirst().ifPresent(item -> {
                    var read = button("只读回顾一题", "核对回顾权限，不打开练习草稿", "theme", () -> {
                        if (!available(previous, item) || !previous.tasks().contains(task)) return;
                        courseWindow = new CourseWindow(scene, dark, courses);
                        courseWindow.preview(task, item);
                    });
                    read.setId("course-preview");
                    read.setDisable(!available(previous, item) || previous.activity().get(item.key().source()).syncing());
                    actions.getChildren().add(read);
                });
    }

    private void studyAction(Task task, VBox actions, WorkspaceStudy study) {
        if (task.evidence().size() == 1) {
            var item = previous.items().stream().filter(i -> task.evidence().contains(i.key())).findFirst();
            if (item.isPresent()) {
                var evidence = item.get();
                var course = study.courseQuiz(task, evidence);
                if (course.isPresent()) {
                    var source = previous.activity().get(evidence.key().source());
                    var read = button(evidence.kind() == RawItem.Kind.QUIZ ? "查看课程测验" : "查看作业题面",
                            "读取此任务的只读题面和本地答题草稿", "theme",
                            () -> openStudy(task, evidence, course));
                    read.setId("study-course-quiz");
                    read.setDisable(!available(previous, evidence) || source.syncing());
                    actions.getChildren().addAll(read, paragraph(read.isDisabled()
                            ? "预览暂不可用，请在来源页恢复同步并等待本轮完成。"
                            : "仅在本机练习，答案不会提交。", "small"));
                    return;
                }
            }
        }
        var notebook = button("打开任务草稿", "在离线工作台编辑此任务的作业与小测", "theme", () -> openStudy(task));
        notebook.setId("study-for-task");
        actions.getChildren().add(notebook);
    }
    void trayStatus(String text) { policy.setText(text); }
    void onNotices(Runnable action) { alerts.setOnAction(event -> action.run()); }
    void noticeCount(int size) {
        alerts.setText("提醒 " + size);
        alerts.setVisible(size > 0);
    }

    private void setupList() {
        sidebar.getStyleClass().add("sidebar");
        var title = new HBox(8, heading, spacer(), count);
        if (manual) {
            title.getChildren().add(create);
        }
        title.setAlignment(Pos.CENTER_LEFT);
        search.setId("workspace-search");
        search.setPromptText("搜索标题、原文或来源     Ctrl + F");
        search.setAccessibleText("搜索当前列表");
        var searchBox = new HBox(8, WorkspaceIcon.SEARCH.graphic(), search);
        searchBox.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(search, Priority.ALWAYS);
        searchBox.getStyleClass().add("search");
        search.focusedProperty().addListener((o, old, value) ->
                searchBox.pseudoClassStateChanged(PseudoClass.getPseudoClass("focused"), value));
        search.textProperty().addListener((o, old, value) -> filter());
        deadlines.setOnAction(event -> filter());
        scope.setOnAction(event -> {
            source = Optional.empty();
            filter();
        });
        scope.setMinWidth(0);
        scope.managedProperty().bind(scope.visibleProperty());
        list.setId("entries");
        list.setFixedCellSize(104);
        list.setCellFactory(ignored -> {
            var cell = new AgendaCell(() -> now, true, row -> page == Page.INBOX ? inbox.caption(row) : "");
            cell.setOnMouseClicked(event -> {
                if (compact && !cell.isEmpty() && event.getButton() == MouseButton.PRIMARY) {
                    openDetail();
                }
            });
            return cell;
        });
        list.getSelectionModel().selectedItemProperty().addListener((o, old, entry) -> {
            if (!changing) {
                display(entry);
            }
        });
        list.setMinHeight(0);
        VBox.setVgrow(list, Priority.ALWAYS);
        category.getItems().setAll(MessageFilter.values());
        category.setId("inbox-category");
        category.setValue(MessageFilter.ALL);
        category.setAccessibleText("仅在当前收件箱按本地分类筛选");
        category.setOnAction(event -> filter());
        category.managedProperty().bind(category.visibleProperty());
        folder.setId("inbox-folder");
        folder.getItems().setAll(InboxActions.Filter.values());
        folder.setValue(InboxActions.Filter.ACTIVE);
        folder.setAccessibleText("本地收件箱状态，Ctrl + U 切换未读");
        folder.setOnAction(event -> filter());
        folder.managedProperty().bind(folder.visibleProperty());
        sidebar.getChildren().addAll(title, searchBox, new FlowPane(8, 6, deadlines, category, folder), scope, list);
    }

    void render(WorkspaceSnapshot data, Agenda agenda) {
        var before = previous;
        previous = data;
        if (source.isPresent() && !data.states().containsKey(source.get())) source = Optional.empty();
        if (courseWindow != null) courseWindow.update(data);
        if (openEvidence != null && studyWindow != null
                && (!available(data, openEvidence) || !data.tasks().contains(openTask))) {
            if (studyWindow.stage().isShowing()) {
                studyWindow.invalidateCourse();
                message("任务或课程来源已变化，预览已停止。请重新核对来源。", true);
            }
            openEvidence = null;
            openTask = null;
        }
        editors.update(data);
        boolean recheck = inbox.update(data, agenda);
        var priorTime = now;
        now = ZonedDateTime.now(clock);
        tools.update(data, now);
        // Keep the warning after a successful catch-up replaces the previous success time.
        recoveryGaps.retainAll(data.states().keySet());
        boolean newGap = false;
        for (var entry : agenda.sources()) {
            if (entry.beyondRecovery(now.toInstant(), before == null ? null : before.states().get(entry.key()))) {
                newGap |= recoveryGaps.add(entry.key());
            }
        }
        // A read-only lookup changes neither the inbox nor the course sync timestamp.
        var update = services.courses().flatMap(WorkspaceCourses::exerciseUpdate)
                .filter(event -> data.items().contains(event.item())).orElse(null);
        boolean exerciseChanged = !java.util.Objects.equals(exerciseUpdate, update);
        if (!exerciseChanged && !newGap && before != null && !recheck && before.inbox().equals(data.inbox())
                && before.items().equals(data.items()) && before.tasks().equals(data.tasks())
                && before.states().equals(data.states()) && before.flags().equals(data.flags())
                && before.activity().equals(data.activity())
                && before.deadlineCandidates().equals(data.deadlineCandidates()) && !agenda.timeChanged(priorTime, now)) {
            return;
        }
        this.agenda = agenda;
        if (exerciseChanged) {
            exerciseUpdate = update;
            refreshing = false;
            if (update == null) clearFeedback();
            else showExerciseUpdate(update);
        } else if (refreshing && !busy.get()) {
            refreshStatus();
        }
        hasFlags = !data.flags().isEmpty();
        status.setText(agenda.summary());
        status.setGraphic((agenda.sources().isEmpty() || agenda.sources().stream().anyMatch(s -> !s.current())
                ? WorkspaceIcon.NOTICE : WorkspaceIcon.CHECK).graphic());
        status.getStyleClass().remove("warning-text");
        if (agenda.sources().stream().anyMatch(source -> !source.current())) {
            status.getStyleClass().add("warning-text");
        }
        boolean readingFocused = reading != null && reading.detail().isFocusWithin();
        double scroll = reading == null ? 0 : reading.detail().getVvalue();
        double health = reading == null ? 0 : reading.health().getVvalue();
        reading = new ReadingPane(agenda, clock.getZone(), selected -> {
            navigate(Page.INBOX);
            source = Optional.of(selected.key());
            filter();
        }, null, null, this::pauseButton, this::configureButton, recoveryGaps);
        services.courses().ifPresent(courses -> {
            var manage = button("管理教学来源", "核对课程，启用只读同步", "theme", () -> {
                courseWindow = new CourseWindow(scene, dark, courses);
                courseWindow.manage();
            });
            manage.setId("manage-courses");
            manage.disableProperty().bind(busy);
            var panel = new VBox(8, label("课程与课堂", "section-title"),
                    paragraph("分别核对 MOOC 和雨课堂。课堂日志仅供回顾。", "small"), manage);
            expandedCourses.retainAll(data.states().keySet());
            for (var course : agenda.sources()) {
                if (course.key().pluginId().equals("mooc") && course.key().scope().equals("mooc")) {
                    addAssessments(panel, course, data);
                }
            }
            panel.getStyleClass().add("source-card");
            ((VBox) reading.health().getContent()).getChildren().add(2, panel);
        });
        services.chats().ifPresent(chats -> {
            var manage = button("管理钉钉会话", "新增、停止同步或设置群提醒规则", "change-status",
                    () -> new ChatWindow(scene, dark, chats, previous));
            manage.setId("manage-chats");
            manage.disableProperty().bind(busy);
            var panel = new VBox(8, label("钉钉消息", "section-title"),
                    paragraph("私聊和白名单群即时提醒，普通群进简报，黑名单群只进收件箱。无法确认发送者时，自己的私聊也可能提醒。", "body"),
                    paragraph("断线最多补拉 24 小时，超出范围可能遗漏。实时连接轮流监听，其余会话定时补拉。退出应用后同步停止。", "muted"),
                    manage);
            panel.getStyleClass().add("source-card");
            ((VBox) reading.health().getContent()).getChildren().add(2, panel);
        });
        services.study().ifPresent(study -> {
            var choices = study.platformExamples();
            if (choices.isEmpty()) return;
            var buttons = new FlowPane(10, 8);
            choices.forEach((id, title) -> {
                var load = button("加载" + title, "用内置样本运行" + title + "插件", "theme",
                        () -> services.runner().query(() -> study.enablePlatformExample(id), result -> {
                            boolean ok = Boolean.TRUE.equals(result);
                            message(ok ? "已启用" + title + "样本。同步后可在任务中打开测验。"
                                    : "无法启用此样本，请稍后重试。", !ok);
                        }));
                load.setId("load-platform-" + id);
                load.disableProperty().bind(busy);
                buttons.getChildren().add(load);
            });
            var panel = new VBox(8, paragraph("平台插件 · 离线体验", "section-title"),
                    paragraph("样本来自本机，不登录平台。启用后可单独暂停，重启保留。", "small"), buttons);
            panel.getStyleClass().add("source-card");
            ((VBox) reading.health().getContent()).getChildren().add(2, panel);
        });
        services.study().filter(WorkspaceStudy::offersCourses).ifPresent(study -> {
            var load = button("加载教学样本", "添加离线数学小测和物理课堂日志，重启后保留", "theme",
                    () -> services.runner().query(study::enableCourses, result -> {
                        boolean ok = Boolean.TRUE.equals(result);
                        message(ok ? "已添加离线教学样本。打开任务中的数学小测即可练习。" : "无法加载教学样本，请重试。", !ok);
                    }));
            load.setId("load-course-samples");
            load.disableProperty().bind(busy);
            var row = new FlowPane(10, 6, load, paragraph("数学小测与物理课堂日志 · 仅本机，重启保留", "small"));
            ((VBox) reading.health().getContent()).getChildren().add(2, row);
        });
        if (available.contains(REFRESH) && agenda.sources().stream().anyMatch(source ->
                !source.current() && source.state().isPresent() && !source.activity().paused()
                        && !source.activity().syncing())) {
            var retry = button("刷新工作区（F5）", "刷新整个工作区并核对各来源状态", "theme", this::refresh);
            retry.disableProperty().bind(busy);
            ((VBox) reading.health().getContent()).getChildren().add(2, retry);
        }
        var old = selected();
        filter();
        if (old != null && old.sameIdentity(selected())) {
            reading.detail().setVvalue(scroll);
        }
        reading.health().setVvalue(health);
        layout();
        if (readingFocused && listing()) {
            if (compact && !detailOpen || selected() == null) {
                list.requestFocus();
            } else {
                reading.detail().requestFocus();
            }
        }
    }

    static java.util.List<RawItem> assessmentRecords(WorkspaceSnapshot data, SourceKey source) {
        return data.items().stream()
                .filter(item -> item.key().source().equals(source))
                .filter(item -> item.kind() == RawItem.Kind.QUIZ || item.kind() == RawItem.Kind.ASSIGNMENT)
                .sorted(java.util.Comparator.comparing((RawItem item) -> item.dueAt().orElse(Instant.MAX))
                        .thenComparing(RawItem::title)).toList();
    }

    private void addAssessments(VBox panel, SourceHealth course, WorkspaceSnapshot data) {
        var records = assessmentRecords(data, course.key());
        var activity = course.activity();
        String note = activity.paused() ? "同步已暂停" : activity.syncing() ? "正在同步"
                : course.current() ? "" : "同步未完成";
        panel.getChildren().add(paragraph(course.name(), "section-title"));
        course.lastSuccess().ifPresent(last -> {
            var stamp = paragraph("上次成功读取清单  " + TimeLabels.full(last, clock.getZone()), "small");
            stamp.setId("mooc-last-success");
            panel.getChildren().add(stamp);
        });
        if (!note.isEmpty()) panel.getChildren().add(paragraph(note + "，以下仅为本机记录。", "muted"));
        if (records.isEmpty()) {
            panel.getChildren().add(paragraph("本机暂无测验或作业记录。", "muted"));
            return;
        }
        var rows = new VBox(6);
        rows.setId("mooc-assessments");
        rows.setVisible(expandedCourses.contains(course.key()));
        rows.managedProperty().bind(rows.visibleProperty());
        var toggle = button("", "显示或收起本机测验与作业记录", "text-button");
        toggle.setId("mooc-assessments-toggle");
        String counts = WorkspaceCourses.Summary.count(records, false).counts();
        toggle.textProperty().bind(javafx.beans.binding.Bindings.when(rows.visibleProperty())
                .then("收起 · " + counts).otherwise("查看 · " + counts));
        Runnable populate = () -> {
            if (!rows.getChildren().isEmpty()) return;
            for (var item : records) {
                String status = switch (item.progress()) {
                    case UNKNOWN -> "进度未知";
                    case OPEN -> "待完成";
                    case DONE -> "已完成";
                };
                String due = item.dueAt().map(t -> "截止 " + TimeLabels.full(t, clock.getZone()))
                        .orElse("截止时间未知");
                rows.getChildren().addAll(paragraph(item.title(), "body"), paragraph(due + " · " + status, "muted"));
                services.courses().ifPresent(api -> addExercise(rows, course, api, item));
            }
        };
        if (rows.isVisible()) populate.run();
        toggle.setOnAction(event -> {
            if (expandedCourses.add(course.key())) populate.run();
            else expandedCourses.remove(course.key());
            rows.setVisible(expandedCourses.contains(course.key()));
        });
        panel.getChildren().addAll(toggle, rows);
    }

    private void addExercise(VBox rows, SourceHealth course, WorkspaceCourses api, RawItem item) {
        var state = api.exercise(item);
        if (state == WorkspaceCourses.Exercise.UNAVAILABLE) return;
        boolean spoc = api.supportsSpoc(item);
        boolean eligible = state == WorkspaceCourses.Exercise.ELIGIBLE
                || state == WorkspaceCourses.Exercise.LOGIN_REQUIRED;
        if (state == WorkspaceCourses.Exercise.RUNNING && exerciseUpdate != null && exerciseUpdate.item().equals(item))
            rows.getChildren().add(paragraph(runningText(exerciseUpdate.action()), "small"));
        else if (state == WorkspaceCourses.Exercise.CHECK_PLATFORM && api.stoppedBeforeDispatch(item))
            rows.getChildren().add(paragraph(BEFORE_SUBMIT_STOP, "small"));
        else if (state != WorkspaceCourses.Exercise.ELIGIBLE)
            rows.getChildren().add(paragraph(exerciseText(state), "small"));
        if (spoc) {
            String receipt = api.receipt(item);
            if (!receipt.isBlank()) rows.getChildren().add(paragraph(receipt, "small"));
            if (!course.current() || course.activity().paused() || course.activity().syncing()
                    || state == WorkspaceCourses.Exercise.RUNNING) return;
            var lookup = button("核对 SPOC 成绩", "只读核对" + item.title(), "theme",
                    () -> requestSpoc(course, api, item, true));
            lookup.disableProperty().bind(busy);
            rows.getChildren().add(lookup);
            if (api.canConfirmSpoc(item)) {
                var confirm = button("人工确认收口", "按平台记录人工确认收口，不会重新交卷", "theme",
                        () -> requestConfirmSpoc(course, api, item));
                confirm.disableProperty().bind(busy);
                rows.getChildren().add(confirm);
            }
            if (api.canRetakeSpoc(item)) {
                String action = api.stoppedBeforeDispatch(item) ? "继续第二次作答" : "第二次作答";
                var second = button(action, action + item.title(), "theme",
                        () -> requestRetake(course, api, item));
                second.disableProperty().bind(busy);
                rows.getChildren().add(second);
            }
            boolean resume = api.canResumeSpoc(item);
            if ((eligible || resume)
                    && item.progress() != RawItem.Progress.DONE
                    && item.dueAt().filter(clock.instant()::isBefore).isPresent()) {
                var enroll = button(resume ? "继续自动处理" : "加入自动处理名单", (resume ? "继续自动处理" : "一次性授权") + item.title(), "theme",
                        () -> requestSpoc(course, api, item, false));
                enroll.disableProperty().bind(busy);
                rows.getChildren().add(enroll);
            }
        }
        if (!eligible || !api.supportsExpiredPractice(item)
                || !course.current() || course.activity().paused() || course.activity().syncing()
                || item.dueAt().filter(clock.instant()::isAfter).isEmpty()) return;
        var authorize = button("加入自动处理名单", "仅允许本次处理" + item.title(), "theme", () -> {
            var accept = new javafx.scene.control.ButtonType("授权一次");
            var dialog = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.CONFIRMATION,
                    "仅限已截止、不计分的本次练习。可能用掉最后一次机会。"
                    + "程序将向 DeepSeek 发送去标识的纯文字题干和选项，费用上限 1 元。"
                    + "答案完整时自动回填并交卷一次，网页可能自动保存。请在官网核对结果不明的操作。",
                    javafx.scene.control.ButtonType.CANCEL, accept);
            dialog.initOwner(scene.getWindow());
            dialog.setTitle("确认自动处理");
            dialog.setHeaderText(course.name() + "\n" + item.title());
            dialog.getDialogPane().setPrefWidth(480);
            if (dialog.showAndWait().orElse(null) != accept) return;
            services.runner().query(() -> api.enrollExercise(item), queued -> {
                if (!Boolean.TRUE.equals(queued)) message("未加入自动处理名单，请核对课程状态。", true);
            });
        });
        authorize.setId("enroll-mooc-exercise");
        authorize.disableProperty().bind(busy);
        rows.getChildren().add(authorize);
    }

    private void requestRetake(SourceHealth course, WorkspaceCourses api, RawItem item) {
        if (!api.canRetakeSpoc(item)) return;
        boolean draft = api.stoppedBeforeDispatch(item);
        var accept = new javafx.scene.control.ButtonType(draft ? "授权继续草稿并交卷" : "授权第二次作答并交卷");
        var dialog = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.CONFIRMATION,
                api.receipt(item) + "\n这是最后一次计分机会。仅在课程允许 AI 作答和自动提交时授权。"
                + "\n程序将去标识整题图发给 DeepSeek 深度思考一次，最多 1 元。"
                + (draft ? "\n只续已有草稿，不重新开考。已有勾选与新答案不符时停止。" : "程序会自动勾选说明页复选框并开始，遇计时就停。")
                + "回填可能触发保存，交卷一次后核对 SPOC 第二条成绩。",
                javafx.scene.control.ButtonType.CANCEL, accept);
        dialog.initOwner(scene.getWindow());
        dialog.setTitle("确认第二次作答");
        dialog.setHeaderText(course.name() + "\n" + item.title());
        dialog.getDialogPane().setPrefWidth(620);
        if (dialog.showAndWait().orElse(null) == accept)
            services.runner().query(() -> api.retakeSpoc(item), queued -> {
                if (!Boolean.TRUE.equals(queued)) message("未启动第二次作答，请核对课程状态。", true);
            });
    }

    private void requestSpoc(SourceHealth course, WorkspaceCourses api, RawItem item, boolean lookup) {
        String title = lookup ? "只读核对 SPOC 成绩" : "确认自动处理一次";
        String header = course.name() + "\n" + item.title();
        String details = lookup
                ? "只查提交记录和成绩，不进卷、不交卷。"
                : "仅在课程允许 AI 作答和自动提交时授权。本次会计分，可能用掉一次机会。\n"
                + (api.canResumeSpoc(item) ? "程序会自动处理说明页并开始；仅在本课程允许 AI 作答和自动提交时继续。\n" : "")
                + "单选、多选每题发送一张去标识的整题重排图给 DeepSeek，开启深度思考，费用上限 1 元。\n"
                + "答案完整后自动回填、提交并确认一次，再核对 SPOC 成绩。网页可能自动保存。";
        String action = lookup ? "只查成绩" : "授权一次并自动交卷";
        var saved = api.spocAddress(item);
        if (saved.isPresent()) {
            var accept = new javafx.scene.control.ButtonType(action);
            var change = new javafx.scene.control.ButtonType("更换列表网址");
            var dialog = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.CONFIRMATION,
                    details + "\n\n已配对本期 SPOC 列表，执行时会再次核对本人和课期。",
                    javafx.scene.control.ButtonType.CANCEL, change, accept);
            dialog.initOwner(scene.getWindow());
            dialog.setTitle(title);
            dialog.setHeaderText(header);
            dialog.getDialogPane().setPrefWidth(620);
            var choice = dialog.showAndWait().orElse(null);
            if (choice == accept) {
                startSpoc(api, item, saved.get(), lookup);
                return;
            }
            if (choice != change) return;
            // Changing the course setting can only trigger a read-only check.
            requestListAddress(api, item, header, "只读核对 SPOC 成绩", "只查成绩，不会开始作答。", "核对并更换", true);
            return;
        }
        requestListAddress(api, item, header, title, details, action, lookup);
    }

    private void requestListAddress(WorkspaceCourses api, RawItem item, String header, String title,
                                    String details, String action, boolean lookup) {
        var dialog = new javafx.scene.control.TextInputDialog();
        dialog.initOwner(scene.getWindow());
        dialog.setTitle(title);
        dialog.setHeaderText(header + "\n" + details + "\n核验通过后，本机将加密保存本期课程入口，后续无需重复填写。");
        dialog.setContentText("SPOC 测验与作业列表网址");
        dialog.getEditor().setPromptText("https://www.icourse163.org/spoc/learn/…#/learn/testlist");
        dialog.getDialogPane().setPrefWidth(620);
        var ok = (javafx.scene.control.Button) dialog.getDialogPane().lookupButton(javafx.scene.control.ButtonType.OK);
        ok.setText(action);
        ok.disableProperty().bind(dialog.getEditor().textProperty().isEmpty());
        if (!lookup) ok.setDefaultButton(false);
        String url = dialog.showAndWait().orElse("").strip();
        if (!url.isEmpty()) startSpoc(api, item, url, lookup);
    }

    private void startSpoc(WorkspaceCourses api, RawItem item, String url, boolean lookup) {
        services.runner().query(() -> api.spocExercise(item, url, lookup), queued -> {
            if (!Boolean.TRUE.equals(queued)) message("未启动，请核对 SPOC 列表网址和课程状态。", true);
        });
    }

    private void requestConfirmSpoc(SourceHealth course, WorkspaceCourses api, RawItem item) {
        if (!api.canConfirmSpoc(item)) return;
        var receipt = api.receipt(item).strip();
        var accept = new javafx.scene.control.ButtonType("确认收口");
        var dialog = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.CONFIRMATION,
                (receipt.isEmpty() ? "" : "当前平台记录：\n" + receipt + "\n\n")
                + "原自动操作结果仍未知，不会被改为成功。\n"
                + "确认后程序会再只读核对一次平台记录；只有仍能核实有效提交，才把本任务标记为已核对/已完成并停止自动处理。\n"
                + "不会重新交卷，也不会修改平台。",
                javafx.scene.control.ButtonType.CANCEL, accept);
        dialog.initOwner(scene.getWindow());
        dialog.setTitle("人工确认收口");
        dialog.setHeaderText(course.name() + "\n" + item.title());
        dialog.getDialogPane().setPrefWidth(520);
        if (dialog.showAndWait().orElse(null) != accept) return;
        services.runner().query(() -> api.confirmSpoc(item), queued -> {
            if (!Boolean.TRUE.equals(queued))
                message("未发起人工确认收口，请先重新核对 SPOC 成绩。", true);
        });
    }

    private static String runningText(WorkspaceCourses.ExerciseAction action) {
        return switch (action) {
            case LOOKUP -> "正在核对 SPOC 成绩";
            case CONFIRM -> "正在复核 SPOC 提交记录并确认完成";
            case RETAKE -> "正在处理第二次作答";
            case RESUME -> "正在继续自动作答";
            case AUTOMATE -> "正在自动作答";
        };
    }

    private static final String BEFORE_SUBMIT_STOP = "回填或提交前检查中断，程序未点击交卷，不会自动重试。";

    private void showExerciseUpdate(WorkspaceCourses.ExerciseUpdate update) {
        String name = update.item().title() + " · ";
        var state = update.status();
        if (state == WorkspaceCourses.Exercise.RUNNING) {
            message(name + runningText(update.action()), false);
            feedback.setGraphic(WorkspaceIcon.REFRESH.graphic());
        } else if (state == WorkspaceCourses.Exercise.CHECK_PLATFORM
                && services.courses().filter(api -> api.stoppedBeforeDispatch(update.item())).isPresent()) {
            String lookup = update.action() != WorkspaceCourses.ExerciseAction.LOOKUP ? ""
                    : update.receiptRead() ? "已核对 SPOC 成绩。" : "未能核对 SPOC 成绩。";
            message(name + lookup + BEFORE_SUBMIT_STOP, true);
        } else if (update.action() == WorkspaceCourses.ExerciseAction.LOOKUP) {
            if (!update.receiptRead()) message(name + "未能核对 SPOC 成绩，请检查登录状态和列表地址。", true);
            else if (state == WorkspaceCourses.Exercise.CHECK_PLATFORM)
                message(name + "已读取 SPOC 成绩，尚未确认本次提交。程序不会重试。", true);
            else if (state == WorkspaceCourses.Exercise.COMPLETED) message(name + exerciseText(state), false);
            else message(name + "已核对 SPOC 成绩。", false);
        } else {
            message(name + exerciseText(state), state != WorkspaceCourses.Exercise.COMPLETED
                    && state != WorkspaceCourses.Exercise.OWNER_CONFIRMED);
        }
    }

    static String exerciseText(WorkspaceCourses.Exercise status) {
        return switch (status) {
            case RUNNING -> "正在后台处理，请稍候。";
            case RECORDED -> "平台已有有效提交记录。本次只核对了成绩。";
            case MANUAL -> "自动处理已停止，未交卷。请查看该测验的停止位置。";
            case LOGIN_REQUIRED -> "平台登录已失效，自动处理尚未开始，未作答或交卷。请在专用浏览器重新登录后再发起。";
            case START_PAGE -> "已停在测验说明页，程序未点击开始。请到官网查看作答要求。";
            case PLEDGE -> "页面出现诚信或独立完成声明。程序未作答或交卷，请本人到官网处理。";
            case GRADE -> "测验页有计分提示。程序未作答或交卷，请到官网核对。";
            case PLEDGE_AND_GRADE -> "页面出现诚信或独立完成声明及计分提示。程序未作答或交卷，请本人到官网核对。";
            case CHECK_PLATFORM -> "操作结果待核对。请查看官网提交记录，程序不会重试。";
            case OWNER_CONFIRMED -> "平台记录已由本人确认，本任务已收口；原自动操作结果仍未知，程序不会重交。";
            case COMPLETED -> "本次交卷已获平台记录确认。";
            default -> throw new IllegalArgumentException();
        };
    }

    void exerciseResult(WorkspaceCourses.Exercise status) {
        message(exerciseText(status), status != WorkspaceCourses.Exercise.COMPLETED
                && status != WorkspaceCourses.Exercise.OWNER_CONFIRMED);
    }

    private Button pauseButton(SourceHealth source) {
        boolean paused = source.activity().paused();
        String title = paused ? "恢复同步" : "暂停同步";
        var action = button(title, title + "，仅对此来源生效", "theme");
        action.setGraphic((paused ? WorkspaceIcon.PLAY : WorkspaceIcon.PAUSE).graphic());
        if (source.activity().syncing() && (paused || services.courses().isEmpty()
                || !Set.of("mooc", "yuketang").contains(source.key().pluginId()))) {
            action.setDisable(true);
        } else {
            action.disableProperty().bind(busy);
        }
        action.setOnAction(event -> {
            if (action.getScene() == scene && agenda.sources().contains(source)) {
                pause.accept(source.key(), !paused);
            }
        });
        return action;
    }

    private Button configureButton(SourceHealth source) {
        var configure = button("来源设置", "修改此来源的本地显示名与身份标记", "theme", () -> editors.source(source));
        configure.setGraphic(WorkspaceIcon.SETTINGS.graphic());
        configure.disableProperty().bind(busy);
        return configure;
    }

    void pauseResult(SourceKey key, boolean paused, boolean success) {
        boolean updated = success && agenda.sources().stream().anyMatch(source -> source.key().equals(key)
                && source.activity().paused() == paused && source.state().isPresent());
        if (updated) {
            message(paused ? "此来源已暂停同步" : "此来源已恢复同步", false);
        } else {
            message("未能确认来源状态，请核对后重试。", true);
        }
    }

    void busy(boolean value) {
        busy.set(value);
        if (value) {
            refreshing = false;
            message("正在处理…", false);
            transientBusyMessage = true;
        } else if (transientBusyMessage) {
            if (exerciseUpdate != null && exerciseUpdate.status() == WorkspaceCourses.Exercise.RUNNING)
                showExerciseUpdate(exerciseUpdate);
            else clearFeedback();
        }
    }

    void result(WorkspaceCommand command, boolean success) {
        if (command instanceof WorkspaceCommand.Status status) {
            success &= previous.tasks().stream().anyMatch(task -> task.id().equals(status.task().id())
                    && task.status() == status.target());
        } else if (command instanceof WorkspaceCommand.Deadline deadline) {
            success &= previous.tasks().stream().anyMatch(task -> task.id().equals(deadline.task().id())
                    && task.status() == Task.Status.OPEN && task.dueAt().equals(Optional.of(deadline.dueAt())));
        } else if (command instanceof WorkspaceCommand.Focus focus) {
            success &= previous.focus().until().filter(end -> end.isAfter(clock.instant())).isPresent()
                    == (focus.minutes() > 0);
        }
        if (command instanceof WorkspaceCommand.Settings save && success) {
            tools.saved(save.settings());
            success = previous.settings().equals(save.settings());
        }
        if (!success) {
            message("操作未确认，已保留当前数据。请核对后重试。", true);
        } else {
            switch (command) {
                case WorkspaceCommand.Refresh ignored -> refreshStatus();
                case WorkspaceCommand.Status ignored -> message("本地任务状态已保存", false);
                case WorkspaceCommand.Deadline ignored -> message("本地截止时间已确认", false);
                case WorkspaceCommand.Settings save -> message("设置已保存    ·    "
                        + (save.settings().collectUsage() ? "已允许专注期间统计应用时长" : "前台应用统计已关闭"), false);
                case WorkspaceCommand.Reminder reminder -> message(reminder.snoozeUntil()
                        .map(time -> "已推迟提醒至 " + TimeLabels.full(time, clock.getZone()))
                        .orElse("已确认提醒，任务状态保持不变"), false);
                case WorkspaceCommand.Focus focus -> message(focus.minutes() > 0
                        ? "已开始 " + focus.minutes() + " 分钟专注" : "本轮专注已结束", false);
            }
        }
    }

    private void refreshStatus() {
        long running = agenda.sources().stream().filter(source -> source.activity().syncing()).count();
        refreshing = running > 0;
        if (refreshing) {
            message(running + " 个来源正在同步，仍可浏览已有记录。", false);
        } else if (agenda.sources().stream().anyMatch(s -> !s.current() && !s.activity().paused())) {
            message("部分来源未同步完成，请在来源页核对。", true);
        } else {
            message("工作区已刷新", false);
        }
    }

    private void clearFeedback() {
        transientBusyMessage = false;
        feedback.setText("");
        feedback.setGraphic(null);
    }

    private void message(String text, boolean warning) {
        transientBusyMessage = false;
        feedback.getStyleClass().remove("warning-text");
        if (warning) {
            feedback.getStyleClass().add("warning-text");
        }
        feedback.setText(text);
        feedback.setGraphic((warning ? WorkspaceIcon.NOTICE : busy.get() || refreshing
                ? WorkspaceIcon.REFRESH : WorkspaceIcon.CHECK).graphic());
    }

    private void tick() {
        var next = ZonedDateTime.now(clock);
        tools.tick(next);
        if (agenda != null && (!next.toLocalDate().equals(now.toLocalDate())
                || next.toEpochSecond() / 60 != now.toEpochSecond() / 60)) {
            boolean changed = agenda.timeChanged(now, next);
            now = next;
            if (changed) {
                filter();
            }
        }
    }

    private void navigate(Page target) {
        origin = null;
        if (target != page) {
            page = target;
            reset();
        }
        detailOpen = false;
        filter();
        layout();
        if (listing()) {
            list.requestFocus();
        } else if (page == Page.PREFERENCES) {
            tools.focusSettings();
        } else {
            root.getCenter().requestFocus();
        }
    }

    private void reset() {
        changing = true;
        search.clear();
        deadlines.setSelected(false);
        category.setValue(MessageFilter.ALL);
        folder.setValue(InboxActions.Filter.ACTIVE);
        source = Optional.empty();
        changing = false;
    }

    private boolean listing() { return page.ordinal() <= Page.BRIEFING.ordinal(); }
    private AgendaEntry selected() { return list.getSelectionModel().getSelectedItem(); }

    private void filter() {
        if (changing || !listing()) {
            return;
        }
        var old = selected();
        var section = switch (page) {
            case TASKS -> Agenda.Section.TASKS;
            case INBOX -> Agenda.Section.RECORDS;
            default -> Agenda.Section.TODAY;
        };
        List<AgendaEntry> rows = page == Page.BRIEFING ? agenda.briefing(now, search.getText(), deadlines.isSelected())
                : agenda.select(now, section, search.getText(), deadlines.isSelected(), source);
        boolean byCategory = category.getValue() != MessageFilter.ALL;
        category.setVisible(page == Page.INBOX && (hasFlags || byCategory));
        if (byCategory && page == Page.INBOX) {
            rows = rows.stream().filter(row -> category.getValue().accepts(row, previous)).toList();
        }
        folder.setVisible(page == Page.INBOX && inbox.supportsMarks());
        String unread = "";
        if (folder.isVisible()) {
            rows = rows.stream().filter(row -> folder.getValue().matches(inbox.mark(row.evidence().getFirst()))).toList();
            long unreadCount = rows.stream().filter(row -> !inbox.mark(row.evidence().getFirst()).read()).count();
            unread = "    ·    " + unreadCount + " 未读";
        }
        boolean filtered = deadlines.isSelected() || !search.getText().isBlank() || source.isPresent() || byCategory
                || folder.isVisible() && folder.getValue() != InboxActions.Filter.ACTIVE;
        heading.setText(page.caption);
        create.setVisible(manual && page == Page.TASKS);
        count.setText((page == Page.TODAY ? TimeLabels.day(now) + "    " : "") + rows.size() + " 项" + unread);
        list.setAccessibleText(page.caption + "，" + rows.size() + " 项");
        scope.setVisible(source.isPresent());
        scope.setText(source.map(key -> "×  " + agenda.sourceName(key)).orElse(""));
        list.setPlaceholder(paragraph(page == Page.BRIEFING && !filtered ? "暂无简报"
                : agenda.empty(section, filtered), "muted"));
        int index = -1;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).sameIdentity(old)) {
                index = i;
                break;
            }
        }
        if (index < 0 && compact && detailOpen) {
            detailOpen = false;
            layout();
        }
        changing = true;
        list.setFixedCellSize(rows.stream().anyMatch(row -> !row.preview().isEmpty()) ? 128 : 104);
        list.getItems().setAll(rows);
        if (!rows.isEmpty()) {
            list.getSelectionModel().select(Math.max(0, index));
            list.scrollTo(Math.max(0, index));
        }
        changing = false;
        display(selected());
    }

    private void display(AgendaEntry entry) {
        reading.display(entry, now);
        firstLink = null;
        if (entry == null) {
            var empty = (VBox) reading.detail().getContent();
            empty.getChildren().clear();
            empty.getChildren().addAll(paragraph("当前列表没有事项", "heading"),
                    paragraph(agenda.summary(), "body"),
                    paragraph("可按 Esc 清除筛选，或查看来源状态与最近成功时间。", "muted"),
                    button("查看来源状态", "查看来源状态，Ctrl + 5", "theme", () -> navigate(Page.SOURCES)));
            return;
        }
        var content = (VBox) reading.detail().getContent();
        if (page == Page.INBOX && !entry.localTask()) {
            inbox.controls(entry, content);
        }
        if (entry.localTask()) {
            Task task = entry.task().orElseThrow();
            var actions = new VBox(8);
            if (task.status() == Task.Status.NEEDS_CONFIRMATION) {
                confirmation(task, actions);
            } else if (available.contains(STATUS)
                    && (task.status() == Task.Status.OPEN || task.status() == Task.Status.COMPLETED)) {
                boolean open = task.status() == Task.Status.OPEN;
                String text = open ? "标记完成" : "重新打开";
                var change = button(text, text + "，仅修改本地任务", "change-status");
                change.disableProperty().bind(busy);
                change.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
                    if (event.getClickCount() > 1) {
                        event.consume();
                    }
                });
                change.setOnAction(event -> {
                    if (change.getScene() != null) {
                        submit.accept(new WorkspaceCommand.Status(task, open ? Task.Status.COMPLETED : Task.Status.OPEN));
                    }
                });
                actions.getChildren().addAll(change, paragraph("仅修改本地任务，不影响平台。", "small"));
            }
            if (manual && ManualChange.editable(task)) {
                var edit = button("编辑任务", "编辑手工任务的标题和截止时间", "theme", () -> editors.task(task, false));
                var cancel = button("取消任务", "取消手工任务，需再次确认", "text-button", () -> editors.task(task, true));
                edit.disableProperty().bind(busy);
                cancel.disableProperty().bind(busy);
                actions.getChildren().add(new FlowPane(8, 6, edit, cancel));
            } else if (inbox.canEdit(task)) {
                var edit = button("编辑跟进任务", "编辑跟进任务的标题和截止时间", "theme", () -> editors.task(task, false));
                edit.disableProperty().bind(busy);
                actions.getChildren().add(edit);
            }
            if (task.status() != Task.Status.CANCELLED) services.study().ifPresent(study -> studyAction(task, actions, study));
            if (task.status() != Task.Status.CANCELLED) services.courses().ifPresent(api -> liveReview(task, actions, api));
            if (!actions.getChildren().isEmpty()) {
                content.getChildren().add(4, actions);
            }
        }
        if (compact) {
            content.getChildren().addFirst(back);
        }
        links(entry, content);
    }

    private void links(AgendaEntry entry, VBox content) {
        var links = new VBox(6);
        if (entry.localTask()) {
            int number = 0;
            for (var key : entry.evidence()) {
                number++;
                var raw = agenda.evidence(key);
                if (raw.isPresent()) {
                    link(links, "查看原文 " + number + "  ·  " + raw.get().title(), () -> showRecord(key));
                }
            }
            var id = entry.task().orElseThrow().id();
            previous.inbox().forEach((key, mark) -> {
                if (mark.followUp().filter(id::equals).isPresent() && !entry.evidence().contains(key)) {
                    agenda.evidence(key).ifPresent(item -> link(links,
                            "查看跟进原文  ·  " + item.title(), () -> showRecord(key)));
                }
            });
        } else {
            var key = entry.evidence().getFirst();
            var follow = inbox.mark(key).followUp();
            follow.ifPresent(id -> previous.tasks().stream().filter(task -> task.id().equals(id)).findFirst()
                    .ifPresentOrElse(task -> link(links, "查看跟进任务  ·  " + task.title(), () -> showTask(id)),
                            () -> links.getChildren().add(paragraph("跟进任务不在当前快照中，请刷新核对。", "muted"))));
            for (var linked : agenda.linkedTasks(key)) {
                var task = linked.task().orElseThrow();
                if (follow.filter(task.id()::equals).isEmpty()) {
                    link(links, "查看任务  ·  " + task.title(), () -> showTask(task.id()));
                }
            }
        }
        if (!links.getChildren().isEmpty()) {
            content.getChildren().add(compact ? 5 : 4, links);
        }
        if (origin != null) {
            content.getChildren().addFirst(button("‹  返回上次查看", "返回上次查看，Alt + 左方向键",
                    "text-button", this::returnToOrigin));
        }
    }

    private void jumpFromSelection(Runnable open) {
        var row = selected();
        if (row == null) {
            return;
        }
        var from = new Place(page, search.getText(), deadlines.isSelected(), source, category.getValue(), folder.getValue(),
                row.task().map(Task::id).orElse(null), row.localTask() ? null : row.evidence().getFirst(),
                reading.detail().getVvalue());
        open.run();
        origin = from;
        display(selected());
    }

    private void link(VBox area, String caption, Runnable open) {
        Runnable jump = () -> jumpFromSelection(open);
        if (firstLink == null) {
            firstLink = jump;
        }
        var action = button(caption.replaceAll("\\s+", " "), caption, "text-button", jump);
        action.setMinWidth(0);
        action.setMaxWidth(Double.MAX_VALUE);
        action.setAlignment(Pos.CENTER_LEFT);
        area.getChildren().add(action);
    }

    private void returnToOrigin() {
        var from = origin;
        if (from == null) {
            return;
        }
        navigate(from.page());
        changing = true;
        search.setText(from.query());
        deadlines.setSelected(from.deadlines());
        source = from.source();
        category.setValue(from.category());
        folder.setValue(from.folder());
        changing = false;
        filter();
        if (reveal(row -> from.task() == null ? !row.localTask() && row.evidence().getFirst().equals(from.item())
                : row.task().map(Task::id).filter(from.task()::equals).isPresent())) {
            reading.detail().setVvalue(from.scroll());
        } else {
            message("先前的事项已不在当前列表中。", true);
        }
    }

    private void confirmation(Task task, VBox area) {
        var choices = new TreeSet<Instant>();
        if (previous.deadlineCandidates().containsKey(task.id())) {
            choices.addAll(previous.deadlineCandidates().get(task.id()));
        } else {
            task.dueAt().ifPresent(choices::add);
            task.evidence().forEach(key -> agenda.evidence(key).flatMap(item -> item.dueAt()).ifPresent(choices::add));
        }
        area.getChildren().add(paragraph("待确认  ·  请对照下方依据核实截止时间。", "warning-text"));
        if (!available.contains(DEADLINE) || choices.isEmpty()) {
            area.getChildren().add(paragraph("当前无法确认截止时间，请在原平台核实。", "muted"));
            return;
        }
        var group = new ToggleGroup();
        for (Instant choice : choices) {
            var option = new RadioButton(choice.atZone(clock.getZone()).toOffsetDateTime().toString().replace('T', ' '));
            option.setToggleGroup(group);
            option.setUserData(choice);
            area.getChildren().add(option);
        }
        var confirm = button("确认本地截止时间", "确认所选截止时间，仅影响本地任务", "change-status");
        confirm.disableProperty().bind(busy.or(group.selectedToggleProperty().isNull()));
        confirm.setOnAction(event -> {
            if (confirm.getScene() != null && group.getSelectedToggle() != null) {
                submit.accept(new WorkspaceCommand.Deadline(task, (Instant) group.getSelectedToggle().getUserData()));
            }
        });
        area.getChildren().add(confirm);
    }

    private void resize(double width) {
        boolean narrow = width < 790;
        tabs.values().forEach(tab -> tab.setContentDisplay(width < 620 ? ContentDisplay.TEXT_ONLY : ContentDisplay.LEFT));
        brand.setContentDisplay(width < 460 ? ContentDisplay.TEXT_ONLY : ContentDisplay.LEFT);
        sidebar.setPrefWidth(narrow ? VBox.USE_COMPUTED_SIZE : Math.min(430, width * .4));
        if (compact != narrow) {
            compact = narrow;
            root.pseudoClassStateChanged(PseudoClass.getPseudoClass("compact"), compact);
            if (reading != null) {
                display(selected());
                layout();
            }
        }
    }

    private void layout() {
        tabs.forEach((key, tab) -> tab.pseudoClassStateChanged(PseudoClass.getPseudoClass("active"), page == key));
        if (page == Page.SOURCES) {
            root.setCenter(reading.health());
        } else if (page == Page.PREFERENCES) {
            root.setCenter(tools.settings());
        } else if (page == Page.FOCUS_TIME) {
            root.setCenter(tools.focus());
        } else {
            if (!compact && split.getLeft() != sidebar) {
                split.setCenter(null);
                split.setLeft(sidebar);
            } else if (compact && split.getLeft() != null) {
                split.setLeft(null);
            }
            split.setCenter(compact && !detailOpen ? sidebar : reading.detail());
            root.setCenter(split);
        }
    }

    void showTask(UUID id) {
        reset();
        navigate(Page.TASKS);
        reveal(row -> row.task().orElseThrow().id().equals(id));
    }

    void showRecord(ItemKey key) {
        reset();
        navigate(Page.INBOX);
        if (inbox.mark(key).archived()) {
            folder.setValue(InboxActions.Filter.ARCHIVED);
        }
        reveal(row -> row.evidence().getFirst().equals(key));
    }

    private boolean reveal(Predicate<AgendaEntry> match) {
        for (var row : list.getItems()) {
            if (match.test(row)) {
                list.getSelectionModel().select(row);
                list.scrollTo(row);
                openDetail();
                return true;
            }
        }
        return false;
    }

    private void openDetail() {
        if (selected() != null) {
            detailOpen = true;
            layout();
            reading.detail().requestFocus();
        }
    }

    private void back() {
        detailOpen = false;
        layout();
        list.requestFocus();
    }

    private void refresh() {
        if (available.contains(REFRESH) && !busy.get()) {
            submit.accept(new WorkspaceCommand.Refresh());
        }
    }

    private void keys(KeyEvent event) {
        var key = event.getCode();
        if (page == Page.INBOX && folder.isVisible() && event.isShortcutDown() && key == KeyCode.U) {
            folder.setValue(folder.getValue() == InboxActions.Filter.UNREAD
                    ? InboxActions.Filter.ACTIVE : InboxActions.Filter.UNREAD);
            back();
        } else if (page == Page.INBOX && event.isShortcutDown()
                && (scene.getFocusOwner() == list || reading.detail().isFocusWithin())
                && (key == KeyCode.M || key == KeyCode.E || key == KeyCode.T)) {
            var action = key == KeyCode.M ? InboxActions.Action.READ
                    : key == KeyCode.E ? InboxActions.Action.ARCHIVE : InboxActions.Action.FOLLOW_UP;
            inbox.perform(selected(), action);
        } else if (manual && !busy.get() && event.isShortcutDown() && key == KeyCode.N) {
            editors.task(null, false);
        } else if (listing() && event.isAltDown() && key == KeyCode.LEFT && origin != null) {
            returnToOrigin();
        } else if (listing() && event.isShortcutDown() && key == KeyCode.ENTER && firstLink != null) {
            firstLink.run();
        } else if (listing() && reading.detail().isFocused() && scrollDetail(key)) {
            event.consume();
            return;
        } else if (event.isShortcutDown() && key.getCode() >= KeyCode.DIGIT1.getCode()
                && key.getCode() <= KeyCode.DIGIT7.getCode()) {
            navigate(Page.values()[key.getCode() - KeyCode.DIGIT1.getCode()]);
        } else if (event.isShortcutDown() && key == KeyCode.DIGIT8 && services.study().isPresent()) {
            openStudy(null);
        } else if (key == KeyCode.F5) {
            refresh();
        } else if (listing() && event.isShortcutDown() && key == KeyCode.F) {
            back();
            search.requestFocus();
            search.selectAll();
        } else if (listing() && key == KeyCode.ESCAPE) {
            if (!detailOpen && !reading.detail().isFocusWithin()) {
                reset();
                filter();
            }
            back();
        } else if (listing() && key == KeyCode.ENTER && list.isFocused()) {
            openDetail();
        } else if (listing() && search.isFocused() && (key == KeyCode.DOWN || key == KeyCode.ENTER)) {
            list.requestFocus();
        } else {
            return;
        }
        event.consume();
    }

    private boolean scrollDetail(KeyCode key) {
        var pane = reading.detail();
        double viewport = pane.getViewportBounds().getHeight();
        double range = pane.getContent().getBoundsInLocal().getHeight() - viewport;
        double step = range <= 0 ? 1 : viewport * .9 / range;
        double value = switch (key) {
            case HOME -> 0;
            case END -> 1;
            case PAGE_DOWN -> pane.getVvalue() + step;
            case PAGE_UP -> pane.getVvalue() - step;
            default -> Double.NaN;
        };
        if (Double.isNaN(value)) {
            return false;
        }
        pane.setVvalue(Math.clamp(value, 0, 1));
        return true;
    }
}
