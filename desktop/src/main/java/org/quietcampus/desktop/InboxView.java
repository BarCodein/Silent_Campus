package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.WindowEvent;
import org.quietcampus.domain.Task;

import java.time.Clock;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.function.BiFunction;

import static org.quietcampus.desktop.Controls.*;

/** 窗口内的交互状态。宽屏并排阅读，窄屏保留列表位置并单独展示详情。 */
final class InboxView {
    private enum Page { TODAY, INBOX, SOURCES }

    private static final PseudoClass ACTIVE = PseudoClass.getPseudoClass("active");
    private static final PseudoClass DARK = PseudoClass.getPseudoClass("dark");
    private static final PseudoClass COMPACT = PseudoClass.getPseudoClass("compact");
    private static final double COMPACT_WIDTH = 800;

    private final Clock clock;
    private ZonedDateTime now;
    private Agenda agenda;
    private final TaskActions actions;
    private final ReadingPane reading;
    private final BorderPane root = new BorderPane();
    private final BorderPane workspace = new BorderPane();
    private final BorderPane header = new BorderPane();
    private final HBox navigation = new HBox(6);
    private final Button today = button("今日", "今日  Ctrl+1", "nav", () -> navigate(Page.TODAY));
    private final Button inbox = button("收件箱", "收件箱  Ctrl+2", "nav", () -> navigate(Page.INBOX));
    private final Button sources = button("来源状态", "来源状态  Ctrl+3", "nav", () -> navigate(Page.SOURCES));
    private final Button theme = button("深色", "切换明暗主题  Ctrl+D", "theme", this::toggleTheme);
    private final Label heading = label("", "heading");
    private final Label date = label("", "muted");
    private final Button reload = button("刷新本地任务  F5", "仅读取本地任务  F5", "text-button", this::reloadTasks);
    private final Label count = label("", "muted");
    private final HBox sections = new HBox(6);
    private final Button records = button("来源记录", "查看所有来源记录", "section",
            () -> selectInbox(Agenda.Section.RECORDS));
    private final Button tasks = button("本地任务", "查看所有本地任务", "section",
            () -> selectInbox(Agenda.Section.TASKS));
    private Agenda.Section inboxSection = Agenda.Section.RECORDS;
    private final TextField search = new TextField();
    private final Button clear = button("清空", "清空全部筛选  Esc", "text-button", this::clearFilters);
    private final Label sourceFilter = label("", "accent-text");
    private Optional<SourceHealth> source = Optional.empty();
    private final CheckBox deadlines = new CheckBox("仅看有截止时间");
    private final ListView<AgendaEntry> list = new ListView<>();
    private final VBox sidebar = new VBox(14);
    private final Button back = button("‹  返回列表", "返回列表  Esc", "text-button", this::returnToList);
    private final Label hints = label("Ctrl + F  搜索      ↑ ↓  选择      Enter  详情", "small");
    private final HBox notification = new HBox(8);
    private final Scene scene;
    private Page page = Page.TODAY;
    private Page previousPage = Page.TODAY;
    private boolean dark;
    private boolean compact;
    private boolean showDetail;
    private boolean updating;

    InboxView(Agenda agenda, Clock clock, double width, double height) {
        this(agenda, clock, width, height, null);
    }

    InboxView(Agenda agenda, Clock clock, double width, double height,
              BiFunction<Task, Task.Status, CompletionStage<Task>> changeStatus) {
        this.clock = clock;
        this.now = ZonedDateTime.now(clock);
        this.agenda = agenda;
        if (agenda.recordCount() == 0 && agenda.taskCount() > 0) {
            inboxSection = Agenda.Section.TASKS;
        }
        actions = new TaskActions(changeStatus, Platform::runLater, this::finishChange);
        reading = new ReadingPane(agenda, clock.getZone(), this::showSource, actions, () -> reload.setDisable(true));
        notification.setVisible(false);
        notification.managedProperty().bind(notification.visibleProperty());
        notification.setAlignment(Pos.CENTER_LEFT);
        notification.getStyleClass().add("notification");
        buildHeader();
        buildSidebar();
        buildFooter();
        root.setCenter(workspace);
        scene = new Scene(root, width, height);
        scene.getStylesheets().add(Objects.requireNonNull(InboxView.class.getResource("inbox.css")).toExternalForm());
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::shortcut);
        scene.windowProperty().addListener((property, old, window) -> {
            if (window != null) {
                window.addEventHandler(WindowEvent.WINDOW_HIDDEN, event -> actions.close());
            }
        });
        scene.widthProperty().addListener((property, old, value) -> resize(value.doubleValue()));
        resize(width);
        navigate(Page.TODAY);
    }

    Scene scene() {
        return scene;
    }

    void verifyDemo() {
        navigate(Page.INBOX);
        selectInbox(Agenda.Section.RECORDS);
        requireSelection(3);
        deadlines.fire();
        requireSelection(2);
        deadlines.fire();
        requireSelection(3);
        if (agenda.taskCount() > 0) {
            tasks.fire();
            requireSelection(agenda.taskCount());
            records.fire();
            requireSelection(3);
        }
    }

    private void requireSelection(int expected) {
        if (list.getItems().size() != expected || selected() == null
                || deadlines.isSelected() && list.getItems().stream().anyMatch(entry -> entry.due().isEmpty())) {
            throw new IllegalStateException("Unexpected demo selection");
        }
    }

    private void buildHeader() {
        var brand = label("QuietCampus", "brand");
        brand.setGraphic(icon("M0 2 Q6 0 12 5 L12 23 Q7 19 0 20 Z "
                + "M15 5 Q21 0 27 2 L27 20 Q20 19 15 23 Z", "mark"));
        var identity = new HBox(12, brand, label("模拟数据", "badge", "accent"));
        identity.setAlignment(Pos.CENTER_LEFT);
        navigation.getChildren().addAll(today, inbox, sources);
        navigation.setAlignment(Pos.CENTER);
        header.getStyleClass().add("header");
        header.setLeft(identity);
        header.setRight(theme);
        BorderPane.setAlignment(theme, Pos.CENTER);
        root.setTop(header);
    }

    private void buildSidebar() {
        var caption = new HBox(8, heading, spacer(), date);
        caption.setAlignment(Pos.CENTER_LEFT);
        if (actions.supportsReload()) {
            caption.getChildren().add(reload);
            reload.managedProperty().bind(reload.visibleProperty());
            date.visibleProperty().bind(reload.visibleProperty().not());
            date.managedProperty().bind(date.visibleProperty());
        }
        records.setText("来源记录  " + agenda.recordCount());
        for (var button : List.of(records, tasks)) {
            button.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(button, Priority.ALWAYS);
        }
        sections.getChildren().addAll(records, tasks);
        sections.managedProperty().bind(sections.visibleProperty());
        sourceFilter.managedProperty().bind(sourceFilter.visibleProperty());
        sourceFilter.setMaxWidth(Double.MAX_VALUE);
        search.setPromptText("搜索标题、正文或来源");
        search.setAccessibleText("搜索标题、正文或来源");
        search.setMinWidth(0);
        search.textProperty().addListener((property, old, text) -> refresh());
        HBox.setHgrow(search, Priority.ALWAYS);
        clear.managedProperty().bind(clear.visibleProperty());
        var searchBox = new HBox(9, icon("M6 0 A6 6 0 1 0 6.01 0 Z M10.5 10.5 L15 15", "line-icon"),
                search, clear);
        searchBox.setAlignment(Pos.CENTER_LEFT);
        searchBox.getStyleClass().add("search");
        var focused = PseudoClass.getPseudoClass("focused");
        search.focusedProperty().addListener((property, old, value) -> searchBox.pseudoClassStateChanged(focused, value));
        deadlines.selectedProperty().addListener((property, old, value) -> refresh());
        var filters = new HBox(10, deadlines, spacer(), count);
        filters.setAlignment(Pos.CENTER_LEFT);
        list.setAccessibleText("事项列表，按上下键选择，回车查看详情");
        list.setMinHeight(0);
        list.setMinWidth(0);
        list.setFixedCellSize(104);
        list.setCellFactory(view -> {
            var cell = new AgendaCell(() -> now);
            cell.setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && !cell.isEmpty() && compact) {
                    openDetail();
                }
            });
            return cell;
        });
        list.getSelectionModel().selectedItemProperty().addListener((property, old, item) -> {
            if (!updating) {
                reading.display(item, now);
            }
        });
        VBox.setVgrow(list, Priority.ALWAYS);
        sidebar.getStyleClass().add("sidebar");
        sidebar.getChildren().addAll(caption, sections, sourceFilter, searchBox, filters, list);
    }

    private void buildFooter() {
        var health = button(agenda.summary(), "查看来源状态  Ctrl+3", "health", () -> navigate(Page.SOURCES));
        var healthy = !agenda.sources().isEmpty() && agenda.sources().stream().allMatch(SourceHealth::current);
        health.getStyleClass().add(healthy ? "accent-text" : "warning-text");
        health.setAccessibleText(agenda.summary() + "，查看来源状态");
        health.setGraphic(icon("M4 0 A4 4 0 1 0 4.01 0 Z", healthy ? "ok-dot" : "alert-dot"));
        health.setMinWidth(0);
        var footer = new HBox(8, health, spacer(), hints);
        footer.getStyleClass().add("footer");
        footer.setAlignment(Pos.CENTER_LEFT);
        root.setBottom(new VBox(notification, footer));
    }

    private void resize(double width) {
        boolean next = width < COMPACT_WIDTH;
        sidebar.setPrefWidth(next ? Region.USE_COMPUTED_SIZE : Math.min(430, width * 0.39));
        if (compact == next && navigation.getParent() != null) {
            return;
        }
        compact = next;
        root.pseudoClassStateChanged(COMPACT, compact);
        header.setCenter(null);
        header.setBottom(null);
        if (compact) {
            header.setBottom(navigation);
        } else {
            header.setCenter(navigation);
        }
        hints.setVisible(!compact);
        hints.setManaged(!compact);
        showDetail = reading.detail().isFocusWithin() && selected() != null;
        layoutPage();
    }

    private void layoutPage() {
        workspace.setCenter(null);
        workspace.setTop(null);
        workspace.setLeft(null);
        if (page == Page.SOURCES) {
            workspace.setCenter(reading.health());
            hints.setText("Esc  返回列表");
        } else if (compact && showDetail) {
            workspace.setTop(back);
            workspace.setCenter(reading.detail());
        } else if (compact) {
            workspace.setCenter(sidebar);
        } else {
            workspace.setLeft(sidebar);
            workspace.setCenter(reading.detail());
            hints.setText("Ctrl + F  搜索      ↑ ↓  选择      Enter  详情");
        }
    }

    private void navigate(Page next) {
        if (page != Page.SOURCES) {
            previousPage = page;
        }
        page = next;
        if (next == Page.TODAY) {
            source = Optional.empty();
        }
        today.pseudoClassStateChanged(ACTIVE, next == Page.TODAY);
        inbox.pseudoClassStateChanged(ACTIVE, next == Page.INBOX);
        sources.pseudoClassStateChanged(ACTIVE, next == Page.SOURCES);
        showDetail = false;
        layoutPage();
        if (next == Page.SOURCES) {
            reading.health().requestFocus();
        } else {
            refresh();
            list.requestFocus();
        }
    }

    private AgendaEntry selected() {
        return list.getSelectionModel().getSelectedItem();
    }

    private void selectInbox(Agenda.Section section) {
        inboxSection = section;
        if (section != Agenda.Section.RECORDS) {
            source = Optional.empty();
        }
        refresh();
        list.requestFocus();
    }

    private void showSource(SourceHealth selected) {
        resetFilters();
        source = Optional.of(selected);
        sourceFilter.setText("仅看    " + selected.name());
        sourceFilter.setTooltip(new Tooltip(selected.name()));
        inboxSection = Agenda.Section.RECORDS;
        navigate(Page.INBOX);
    }

    private void refresh() {
        refresh(false);
    }

    private void refresh(boolean afterSave) {
        if (updating) {
            return;
        }
        boolean inToday = page == Page.TODAY || page == Page.SOURCES && previousPage == Page.TODAY;
        var section = inToday ? Agenda.Section.TODAY : inboxSection;
        var matches = agenda.select(now, section, search.getText(), deadlines.isSelected(), source.map(SourceHealth::key));
        boolean filtered = !search.getText().isBlank() || deadlines.isSelected() || source.isPresent();
        sourceFilter.setVisible(source.isPresent());
        clear.setVisible(!search.getText().isEmpty() || filtered);
        heading.setText(inToday ? "今日" : "收件箱");
        date.setText(inToday ? TimeLabels.day(now)
                : section == Agenda.Section.RECORDS ? "最近采集优先" : "按优先级");
        tasks.setText("本地任务  " + agenda.taskCount());
        sections.setVisible(!inToday && (agenda.taskCount() > 0 || actions.supportsReload()));
        reload.setVisible(section == Agenda.Section.TASKS && actions.supportsReload());
        records.pseudoClassStateChanged(ACTIVE, section == Agenda.Section.RECORDS);
        tasks.pseudoClassStateChanged(ACTIVE, section == Agenda.Section.TASKS);
        count.setText(matches.size() + " 条");
        if (matches.isEmpty()) {
            list.setPlaceholder(paragraph(agenda.empty(section, filtered), "muted"));
        }
        var previous = selected();
        int index = indexOfIdentity(matches, previous);
        updating = true;
        try {
            list.getItems().setAll(matches);
            if (matches.isEmpty()) {
                list.getSelectionModel().clearSelection();
            } else {
                list.getSelectionModel().select(index);
                list.getFocusModel().focus(index);
                list.scrollTo(index);
            }
        } finally {
            updating = false;
        }
        if (matches.isEmpty()) {
            reading.empty(section, filtered);
        } else if (!afterSave || previous != selected() || !selected().localTask()) {
            reading.display(selected(), now);
        }
        if (compact && showDetail && (selected() == null || !selected().sameIdentity(previous))) {
            returnToList();
        }
    }

    // 内容相同的两个任务仍可独立选择。
    private int indexOfIdentity(List<AgendaEntry> matches, AgendaEntry previous) {
        for (int index = 0; index < matches.size(); index++) {
            if (matches.get(index).sameIdentity(previous)) {
                return index;
            }
        }
        return 0;
    }

    private void finishChange(Task original, Optional<Task> saved) {
        reload.setDisable(!actions.canReload());
        var before = selected();
        var readingActive = reading.detail().isFocusWithin();
        var position = reading.detail().getVvalue();
        if (saved.isPresent()) {
            agenda = agenda.replace(saved.get());
            reading.updateTasks(agenda);
            refresh(true);
        } else if (before != null && before.task().filter(original::equals).isPresent()) {
            reading.display(before, now);
        }
        if (before != null && before.sameIdentity(selected())) {
            reading.detail().setVvalue(position);
        } else if (readingActive) {
            returnToList();
        }
        showResult(saved.orElse(original), saved.isPresent());
    }

    private void reloadTasks() {
        if (!actions.reload(agenda, this::finishReload)) {
            return;
        }
        if (reload.isFocused()) {
            list.requestFocus();
        }
        reload.setDisable(true);
        reading.setReloading(true);
        notification.getChildren().setAll(label("正在刷新本地任务…", "muted"));
        notification.setVisible(true);
    }

    private void finishReload(Optional<Agenda> updated) {
        reload.setDisable(!actions.canReload());
        reading.setReloading(false);
        if (updated.isPresent()) {
            // 以回执到达时的选择和筛选为准，读取期间可以继续浏览。
            var previous = selected();
            boolean readingActive = reading.detail().isFocusWithin();
            double position = reading.detail().getVvalue();
            agenda = updated.get();
            reading.updateTasks(agenda);
            refresh();
            if (previous != null && previous.sameIdentity(selected())) {
                reading.detail().setVvalue(position);
            } else if (readingActive) {
                returnToList();
            }
        }
        var message = updated.isPresent()
                ? label("已刷新本地任务    ·    共 " + agenda.taskCount() + " 项", "accent-text")
                : label("刷新本地任务失败，已保留原列表。按 F5 重试。", "warning-text");
        HBox.setHgrow(message, Priority.ALWAYS);
        message.setMaxWidth(Double.MAX_VALUE);
        var dismiss = button("关闭", "关闭刷新提示", "text-button", () -> notification.setVisible(false));
        notification.getChildren().setAll(message, dismiss);
        notification.setVisible(true);
    }

    private void showResult(Task task, boolean success) {
        String result = success ? (task.status() == Task.Status.COMPLETED ? "本地已完成" : "已在本地重新打开")
                : actions.supportsReload() ? "保存未确认，F5 刷新本地任务" : "未确认保存，已保留原状态";
        var message = label(result + "    ·    " + task.title().replaceAll("\\R", " "),
                success ? "accent-text" : "warning-text");
        message.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(message, Priority.ALWAYS);
        var open = button("查看任务", "查看此任务", "text-button", () -> {
            notification.setVisible(false);
            resetFilters();
            inboxSection = Agenda.Section.TASKS;
            navigate(Page.INBOX);
            for (int index = 0; index < list.getItems().size(); index++) {
                var candidate = list.getItems().get(index).task();
                if (candidate.isPresent() && task.id().equals(candidate.get().id())) {
                    list.getSelectionModel().select(index);
                    list.scrollTo(index);
                    openDetail();
                    break;
                }
            }
        });
        var dismiss = button("关闭", "关闭保存提示", "text-button", () -> notification.setVisible(false));
        notification.getChildren().setAll(message, open, dismiss);
        notification.setVisible(true);
    }

    void tick() {
        var next = ZonedDateTime.now(clock);
        boolean changed = agenda.timeChanged(now, next);
        now = next;
        if (changed) {
            var previous = selected();
            double position = reading.detail().getVvalue();
            refresh();
            if (previous == selected()) {
                reading.detail().setVvalue(position);
            }
            list.refresh();
        }
    }

    private void toggleTheme() {
        dark = !dark;
        root.pseudoClassStateChanged(DARK, dark);
        theme.setText(dark ? "浅色" : "深色");
    }

    private void clearFilters() {
        resetFilters();
        refresh();
        search.requestFocus();
    }

    private void resetFilters() {
        updating = true;
        try {
            source = Optional.empty();
            search.clear();
            deadlines.setSelected(false);
        } finally {
            updating = false;
        }
    }

    private void openDetail() {
        if (selected() != null) {
            showDetail = true;
            if (compact) {
                layoutPage();
            }
            reading.detail().requestFocus();
        }
    }

    private void returnToList() {
        if (page == Page.SOURCES) {
            navigate(previousPage);
            return;
        }
        if (compact && showDetail) {
            showDetail = false;
            layoutPage();
        }
        list.requestFocus();
    }

    private void shortcut(KeyEvent event) {
        KeyCode code = event.getCode();
        if (event.isShortcutDown()) {
            switch (code) {
                case DIGIT1 -> navigate(Page.TODAY);
                case DIGIT2 -> navigate(Page.INBOX);
                case DIGIT3 -> navigate(Page.SOURCES);
                case D -> toggleTheme();
                case F -> {
                    returnToList();
                    search.requestFocus();
                    search.selectAll();
                }
                default -> { return; }
            }
        } else if (event.isAltDown() || event.isShiftDown()) {
            return;
        } else if (code == KeyCode.F5 && actions.supportsReload()) {
            reloadTasks();
        } else if (code == KeyCode.ESCAPE) {
            if (page == Page.SOURCES || compact && showDetail || reading.detail().isFocusWithin()) {
                returnToList();
            } else if (clear.isVisible()) {
                clearFilters();
            } else {
                list.requestFocus();
            }
        } else if (search.isFocused() && (code == KeyCode.DOWN || code == KeyCode.ENTER)) {
            list.requestFocus();
        } else if (list.isFocused() && code == KeyCode.ENTER) {
            openDetail();
        } else {
            return;
        }
        event.consume();
    }
}
