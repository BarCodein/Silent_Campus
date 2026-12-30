package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import static org.quietcampus.desktop.Controls.*;

/** 仅用于未配置的个人工作区。目录访问和仅新建写入均由宿主在后台实现。 */
public final class WorkspaceSetup {
    private static final int MAX_SOURCES = 64;

    public interface Directory {
        /** 必须延迟到此调用才读取目录。返回本轮临时标识及供用户辨认的名称。 */
        CompletionStage<List<Choice>> load();

        /** 保存前复核当前组织、映射与未初始化状态。已有配置必须拒绝覆盖。 */
        CompletionStage<Void> create(List<Choice> selected);
    }

    public record Choice(String id, String name, boolean direct) {
        public Choice {
            if (id.isBlank() || name.isBlank()) {
                throw new IllegalArgumentException("Missing choice identity or label");
            }
        }

        String label() {
            return (direct ? "私聊" : "群聊") + "    ·    " + name.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}]+", " ");
        }

        @Override
        public String toString() { return "Choice[redacted]"; }
    }

    private enum Step { CONSENT, READING, FAILED, EMPTY, SELECT, REVIEW, SAVING }

    private final Directory directory;
    private final Result result = new Result();
    private final Set<String> selected = new HashSet<>();
    private List<Choice> choices = List.of();
    private Stage stage;
    private BorderPane root;
    private ListView<Choice> list;
    private TextField search;
    private Label count;
    private Label status;
    private Button next;
    private Button cancel;
    private Button back;
    private CheckBox confirmed;
    private Step step;
    private Thread loading;

    private WorkspaceSetup(Directory directory) {
        this.directory = Objects.requireNonNull(directory);
    }

    /** 在启动器后台回调中调用。true 为已创建，false 为用户取消。不要在 JavaFX 线程等待返回值。 */
    public static CompletableFuture<Boolean> open(Directory directory) {
        var setup = new WorkspaceSetup(directory);
        try {
            WorkspaceWindow.startFx(() -> {
                if (setup.result.isDone()) {
                    return;
                }
                try {
                    setup.show();
                } catch (RuntimeException | LinkageError unavailable) {
                    setup.failed();
                }
            });
        } catch (RuntimeException | LinkageError unavailable) {
            setup.failed();
        }
        return setup.result;
    }

    /** 取消与最终提交不能同时胜出。提交中等待真实结果，不能把已经落盘的配置表示为已取消。 */
    private static final class Result extends CompletableFuture<Boolean> {
        private boolean saving;

        synchronized boolean begin() {
            if (isDone() || saving) {
                return false;
            }
            saving = true;
            return true;
        }

        synchronized void retry() { saving = false; }

        @Override
        public synchronized boolean cancel(boolean interrupt) {
            return !saving && super.cancel(interrupt);
        }
    }

    private void failed() {
        result.completeExceptionally(new IllegalStateException("Workspace setup unavailable"));
    }

    private void show() {
        stage = new Stage();
        stage.initModality(Modality.APPLICATION_MODAL);
        stage.setTitle("QuietCampus · 首次配置");
        root = new BorderPane();
        var header = label("个人工作区    /    首次配置", "section-title");
        header.setGraphic(WorkspaceIcon.PERSONAL.graphic());
        var top = new HBox(header);
        top.getStyleClass().add("header");
        root.setTop(top);
        status = paragraph("", "warning-text");
        status.setId("setup-notice");
        status.managedProperty().bind(status.textProperty().isNotEmpty());
        status.visibleProperty().bind(status.managedProperty());
        next = button("", "继续", "change-status", this::advance);
        next.setId("setup-next");
        back = button("返回修改", "返回修改范围", "theme", () -> {
            if (step == Step.REVIEW) {
                select(false);
            }
        });
        back.managedProperty().bind(back.visibleProperty());
        cancel = button("取消", "取消首次配置，Esc", "text-button", this::cancel);
        var bottom = new VBox(9, status, new FlowPane(8, 6, next, back, cancel));
        bottom.getStyleClass().add("notification");
        root.setBottom(bottom);
        var bounds = Screen.getPrimary().getVisualBounds();
        var scene = new Scene(root, Math.min(650, bounds.getWidth() * .91), Math.min(610, bounds.getHeight() * .88));
        scene.getStylesheets().add(getClass().getResource("inbox.css").toExternalForm());
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::keys);
        stage.setMinWidth(365);
        stage.setMinHeight(Math.min(510, bounds.getHeight()));
        stage.setScene(scene);
        stage.setOnCloseRequest(event -> {
            event.consume();
            cancel();
        });
        result.whenComplete((value, error) -> {
            if (Platform.isFxApplicationThread()) {
                cleanup();
            } else {
                Platform.runLater(this::cleanup);
            }
        });
        explain(Step.CONSENT, "选择要同步的来源",
                "同意后，QuietCampus 将读取钉钉当前组织的群聊和私聊目录，供你选择。此步骤只读取目录，不拉取聊天正文。",
                "请先单独安装并登录钉钉官方命令行工具（DWS），核对当前组织。无需退出钉钉客户端。",
                "默认不选任何来源，最后确认后才会启用同步。",
                "这里仅新建个人工作区，不覆盖已有配置。无需输入或保存登录凭据。");
        if (result.isDone()) {
            return;
        }
        stage.show();
        cancel.requestFocus();
    }

    private void keys(KeyEvent event) {
        if (event.getCode() == KeyCode.ESCAPE) {
            cancel();
        } else if (step == Step.SELECT && event.isShortcutDown() && event.getCode() == KeyCode.F) {
            search.requestFocus();
            search.selectAll();
        } else if (step == Step.SELECT && search.isFocused() && event.getCode() == KeyCode.DOWN) {
            list.requestFocus();
            if (list.getSelectionModel().isEmpty()) {
                list.getSelectionModel().selectFirst();
            }
        } else if (step == Step.SELECT && list.isFocused() && event.getCode() == KeyCode.SPACE) {
            toggle(list.getSelectionModel().getSelectedItem());
        } else {
            return;
        }
        event.consume();
    }

    private void state(Step nextStep, String caption) {
        step = nextStep;
        status.setText("");
        next.setText(caption);
        next.setAccessibleText(caption);
        next.setTooltip(new Tooltip(caption));
        boolean saving = step == Step.SAVING;
        next.setDisable(saving || step == Step.READING);
        cancel.setDisable(saving);
        back.setVisible(step == Step.REVIEW || saving);
        back.setDisable(saving);
    }

    private void explain(Step nextStep, String heading, String... details) {
        state(nextStep, switch (nextStep) {
            case CONSENT -> "同意并读取目录";
            case READING -> "正在读取…";
            case EMPTY -> "重新读取目录";
            default -> "重试读取目录";
        });
        var content = new VBox(18, paragraph(heading, "title"));
        content.getStyleClass().add("sources");
        for (String detail : details) {
            content.getChildren().add(paragraph(detail, "body"));
        }
        if (nextStep == Step.CONSENT) {
            var title = paragraph("确认后的同步范围", "section-title");
            title.setGraphic(WorkspaceIcon.SOURCES.graphic());
            var limits = new VBox(10, title, paragraph("只读同步已选来源。本地加密保存，断连后最多补拉 24 小时。"
                    + "可在来源页暂停同步。", "muted"));
            limits.getStyleClass().add("source-card");
            content.getChildren().add(limits);
        }
        var panel = scroll(heading);
        panel.setContent(content);
        root.setCenter(panel);
    }

    private void advance() {
        if (result.isDone()) {
            return;
        }
        switch (step) {
            case CONSENT, EMPTY, FAILED -> load();
            case SELECT -> review();
            case REVIEW -> save();
            case READING, SAVING -> { }
        }
    }

    private void load() {
        explain(Step.READING, "正在读取目录", "只读取当前组织的群聊和私聊目录。可以随时取消。");
        loading = Thread.ofVirtual().name("workspace-directory").start(() -> {
            try {
                if (result.isDone()) {
                    return;
                }
                var request = directory.load().toCompletableFuture();
                List<Choice> entries;
                try {
                    entries = List.copyOf(request.get());
                } catch (InterruptedException cancelled) {
                    request.cancel(true);
                    Thread.currentThread().interrupt();
                    return;
                }
                var ids = new HashSet<String>();
                if (!entries.stream().allMatch(choice -> ids.add(choice.id()))) {
                    throw new IllegalArgumentException("Ambiguous identity");
                }
                deliver(() -> {
                    choices = entries;
                    if (choices.isEmpty()) {
                        explain(Step.EMPTY, "没有可选来源", "本轮目录为空。请核对当前组织和可读范围后重试。未创建工作区。");
                    } else {
                        select(true);
                    }
                });
            } catch (Exception | LinkageError unavailable) {
                deliver(() -> explain(Step.FAILED, "未能读取目录",
                        "未创建工作区。钉钉官方命令行工具（DWS）需要单独安装并登录，无需退出钉钉客户端。",
                        "请将受信任的 dws.exe 放在以下位置，或将环境变量 QUIETCAMPUS_DWS 设为该文件的绝对路径。",
                        "%LOCALAPPDATA%\\QuietCampus\\Tools\\dws.exe",
                        "核对 DWS 登录的组织和网络连接后重试。更改环境变量后请重新启动 QuietCampus。"));
            }
        });
    }

    private void deliver(Runnable action) {
        if (!result.isDone()) {
            Platform.runLater(() -> {
                if (!result.isDone()) {
                    action.run();
                }
            });
        }
    }

    private void select(boolean first) {
        if (first) {
            selected.clear();
            search = new TextField();
            search.setAccessibleText("搜索群聊或私聊名称");
            search.setPromptText("搜索名称或类型    Ctrl + F");
            HBox.setHgrow(search, Priority.ALWAYS);
            search.textProperty().addListener((o, old, value) -> filter());
        }
        state(Step.SELECT, "核对范围");
        var input = new HBox(8, WorkspaceIcon.SEARCH.graphic(), search);
        input.getStyleClass().add("search");
        input.setAlignment(Pos.CENTER_LEFT);
        count = paragraph("", "accent-text");
        var reset = button("清空已选", "取消所有已选来源", "text-button", () -> {
            selected.clear();
            list.refresh();
            updateCount();
        });
        var actions = new HBox(6, count, spacer(), reset);
        actions.setAlignment(Pos.CENTER_LEFT);
        var content = new VBox(10, paragraph("勾选需要同步的群聊和私聊", "heading"),
                paragraph("最多选择 " + MAX_SOURCES + " 个来源。筛选会保留已选项。方向键移动，空格勾选。", "muted"),
                input, actions, rows(true));
        content.getStyleClass().add("notice");
        root.setCenter(content);
        filter();
        search.requestFocus();
    }

    private ListView<Choice> rows(boolean editable) {
        list = new ListView<>();
        list.setAccessibleText(editable ? "可选来源" : "即将启用的全部来源");
        list.setId("setup-choices");
        list.setMinHeight(45);
        VBox.setVgrow(list, Priority.ALWAYS);
        list.setPlaceholder(paragraph("当前搜索没有匹配项", "muted"));
        list.setCellFactory(owner -> new ListCell<>() {
            private final CheckBox check = new CheckBox();
            private final Label text = label("", "body");

            {
                check.setFocusTraversable(false);
                check.setMaxWidth(Double.MAX_VALUE);
                check.setWrapText(true);
                check.prefWidthProperty().bind(owner.widthProperty().subtract(56));
                check.setOnAction(event -> toggle(getItem()));
                text.setMaxWidth(Double.MAX_VALUE);
                text.setWrapText(true);
                text.prefWidthProperty().bind(owner.widthProperty().subtract(56));
                setOnMouseClicked(event -> {
                    if (editable && !isEmpty() && event.getTarget() == this) {
                        toggle(getItem());
                    }
                });
            }

            @Override
            protected void updateItem(Choice item, boolean empty) {
                super.updateItem(item, empty);
                setText(null);
                setGraphic(null);
                setTooltip(null);
                setAccessibleText(null);
                if (empty || item == null) {
                    check.setText("");
                    text.setText("");
                    return;
                }
                String caption = item.label();
                boolean chosen = selected.contains(item.id());
                if (editable) {
                    check.setSelected(chosen);
                    check.setText(caption);
                    check.setAccessibleText(caption);
                    setGraphic(check);
                } else {
                    text.setText(caption);
                    setGraphic(text);
                }
                setAccessibleText((chosen ? "已选，" : "未选，") + caption);
                var tooltip = new Tooltip(caption);
                tooltip.setWrapText(true);
                tooltip.setMaxWidth(360);
                setTooltip(tooltip);
            }
        });
        return list;
    }

    private void filter() {
        if (step != Step.SELECT) {
            return;
        }
        String term = search.getText().strip().toLowerCase(Locale.ROOT);
        list.getItems().setAll(choices.stream()
                .filter(choice -> choice.label().toLowerCase(Locale.ROOT).contains(term)).toList());
        updateCount();
    }

    private void toggle(Choice choice) {
        if (choice == null || step != Step.SELECT) {
            return;
        }
        if (!selected.add(choice.id())) {
            selected.remove(choice.id());
        }
        list.refresh();
        updateCount();
    }

    private void updateCount() {
        count.setText("已选 " + selected.size() + " 项    ·    当前显示 " + list.getItems().size() + " 项");
        boolean excess = selected.size() > MAX_SOURCES;
        status.setText(excess ? "超出上限，请取消勾选至少 " + (selected.size() - MAX_SOURCES) + " 项。" : "");
        next.setDisable(selected.isEmpty() || excess);
    }

    private List<Choice> selection() {
        return choices.stream().filter(choice -> selected.contains(choice.id())).toList();
    }

    private void review() {
        if (selected.isEmpty() || selected.size() > MAX_SOURCES) {
            return;
        }
        state(Step.REVIEW, "确认新建并启用");
        var chosen = selection();
        var summary = paragraph("仅启用以下 " + chosen.size() + " 个来源", "heading");
        var policy = paragraph("仅从启用时起只读同步，断连后最多补拉最近 24 小时，且不会早于启用时间。"
                + "数据在本机加密保存。运行期间可临时订阅实时更新，随时可在来源页暂停。", "body");
        confirmed = new CheckBox("我已核对上述范围，仅新建工作区");
        confirmed.setId("confirm-scope");
        confirmed.setWrapText(true);
        confirmed.setOnAction(event -> next.setDisable(!confirmed.isSelected()));
        next.setDisable(true);
        var content = new VBox(12, summary, policy, rows(false), confirmed);
        list.getItems().setAll(chosen);
        content.getStyleClass().add("notice");
        var panel = scroll("核对所选范围和同步限制");
        panel.setFitToHeight(true);
        panel.setContent(content);
        root.setCenter(panel);
        back.requestFocus();
    }

    private void save() {
        var chosen = selection();
        if (!confirmed.isSelected() || chosen.isEmpty() || !result.begin()) {
            return;
        }
        state(Step.SAVING, "正在新建…");
        confirmed.setDisable(true);
        Thread.ofVirtual().name("workspace-create").start(() -> {
            try {
                directory.create(chosen).toCompletableFuture().get();
                deliver(() -> result.complete(true));
            } catch (Exception | LinkageError failure) {
                deliver(() -> {
                    result.retry();
                    state(Step.REVIEW, "重试新建");
                    confirmed.setDisable(false);
                    confirmed.setSelected(false);
                    next.setDisable(true);
                    status.setText("未能确认新建结果。请先核对本地是否已有配置，已有工作区不会被覆盖。");
                });
            }
        });
    }

    private void cancel() {
        if (step != Step.SAVING) {
            result.complete(false);
        }
    }

    private void cleanup() {
        if (loading != null) {
            loading.interrupt();
        }
        if (list != null) {
            list.getItems().clear();
        }
        choices = List.of();
        selected.clear();
        if (stage != null) {
            stage.hide();
        }
    }
}
