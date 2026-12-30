package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import org.quietcampus.domain.SourceKey;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.quietcampus.desktop.Controls.*;

/** Local list first. Only the explicit directory button can read remote conversation names. */
final class ChatWindow {
    private final Stage stage = new Stage();
    private final VBox body = new VBox(12);
    private final Label note = paragraph("", "muted");
    private final Button close = button("关闭", "放弃未确认的修改", "theme", stage::close);
    private final WorkspaceChats api;
    private final Map<SourceKey, SourceActivity> current = new LinkedHashMap<>();
    private final Map<SourceKey, CheckBox> stop = new LinkedHashMap<>();
    private final Map<WorkspaceChats.Choice, CheckBox> add = new LinkedHashMap<>();
    private final Button review = button("核对变更", "查看新增与停止同步的会话", "change-status", this::review);
    private final Label count = label("", "body");
    private final VBox directory = new VBox(8);
    private final VBox cards = new VBox(10);
    private final TextField search = new TextField();
    private boolean saving;

    ChatWindow(Scene owner, boolean dark, WorkspaceChats api, WorkspaceSnapshot data) {
        this.api = api;
        stage.initOwner(owner.getWindow());
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("QuietCampus · 钉钉会话");
        var header = new HBox(8, label("钉钉会话", "heading"), spacer(), close);
        header.setAlignment(Pos.CENTER_LEFT);
        var pane = scroll("已授权会话与可添加目录");
        pane.setContent(body);
        body.setPadding(new Insets(14, 8, 14, 0));
        var actions = new HBox(10, count, spacer(), review);
        actions.setAlignment(Pos.CENTER_LEFT);
        var root = new BorderPane(pane, header, null, new VBox(8, note, actions), null);
        root.setPadding(new Insets(22));
        root.pseudoClassStateChanged(PseudoClass.getPseudoClass("dark"), dark);
        var bounds = Screen.getPrimary().getVisualBounds();
        var scene = new Scene(root, Math.min(640, bounds.getWidth() * .94), Math.min(630, bounds.getHeight() * .88));
        scene.getStylesheets().setAll(owner.getStylesheets());
        stage.setScene(scene);
        close.setId("chat-close");
        close.setCancelButton(true);
        review.setId("chat-review");
        count.setId("chat-count");
        stage.setOnCloseRequest(event -> { if (saving) event.consume(); });
        stage.setOnHidden(event -> {
            api.discard();
            add.clear();
            stop.clear();
            current.clear();
            search.clear();
            directory.getChildren().clear();
            cards.getChildren().clear();
            body.getChildren().clear();
        });
        data.activity().entrySet().stream().filter(e -> e.getKey().pluginId().equals("dingtalk"))
                .sorted(Map.Entry.comparingByKey(java.util.Comparator.comparing(SourceKey::scope)))
                .forEach(e -> current.put(e.getKey(), e.getValue()));
        current.forEach(this::card);
        search.setPromptText("搜索可添加的群或私聊");
        search.setId("chat-search");
        search.textProperty().addListener((o, old, value) -> filter());
        edit();
        stage.show();
    }

    private String name(SourceKey key) {
        String value = current.get(key).preferences().displayName();
        if (value.isBlank()) return SourceHealth.name(key);
        String alias = value + "  ·  "
                + key.scope().substring(Math.max(0, key.scope().length() - 6));
        return (current.get(key).groupMode().isPresent() ? "群聊 · " : "私聊 · ") + alias;
    }

    private static String name(WorkspaceChats.Choice option) {
        return (option.direct() ? "私聊 · " : "群聊 · ") + option.name();
    }

    private CheckBox box(String caption, String id) {
        var box = new CheckBox(caption);
        box.setWrapText(true);
        box.setId(id);
        box.selectedProperty().addListener((o, old, value) -> total());
        return box;
    }

    private void card(SourceKey key, SourceActivity activity) {
        var row = new VBox(8, paragraph(name(key), "section-title"));
        row.getStyleClass().add("source-card");
        var remove = box("停止同步", "chat-stop-" + stop.size());
        stop.put(key, remove);
        var actions = new FlowPane(12, 6);
        if (activity.groupMode().isPresent()) {
            var mode = new ChoiceBox<GroupMode>();
            mode.getItems().setAll(GroupMode.values());
            mode.setId("group-mode-" + stop.size());
            mode.setAccessibleText("群提醒规则");
            mode.setValue(activity.groupMode().get());
            var save = button("保存规则", "只调整此群后续消息的提醒方式", "theme", () -> {
                var expected = current.get(key).groupMode().orElseThrow();
                var desired = mode.getValue();
                run(() -> api.setGroupMode(key, expected, desired).whenComplete((ignored, error) -> {
                    if (error != null) Platform.runLater(() -> mode.setValue(expected));
                }), true, result -> {
                    var saved = result.activity().get(key);
                    if (saved == null || saved.groupMode().isEmpty()) {
                        mode.setValue(expected);
                        note.setText("会话已变化，请关闭窗口后重新核对。");
                        return;
                    }
                    current.put(key, saved);
                    mode.setValue(saved.groupMode().orElseThrow());
                    note.setText(mode.getValue() == desired ? "已保存。已有消息不会重新提醒。"
                            : "保存结果与选择不一致，已显示实际规则，请重新核对。");
                });
            });
            save.setId("save-mode-" + stop.size());
            actions.getChildren().addAll(mode, save);
        } else {
            actions.getChildren().add(label("收到私聊即时提醒", "accent-text"));
        }
        actions.getChildren().add(remove);
        row.getChildren().add(actions);
        cards.getChildren().add(row);
    }

    private void edit() {
        review.setVisible(true);
        var load = button("同意读取并选择会话", "读取当前组织的群聊与私聊名称", "theme",
                () -> run(api::load, false, this::loaded));
        load.setId("chat-load");
        body.getChildren().setAll(paragraph("已同步的会话可在来源页暂停或恢复。停止后隐藏历史，保留本机密文。", "muted"),
                cards, label("新增会话", "section-title"),
                paragraph("只读取当前组织的会话目录。新选择默认不勾选，确认后才从当时开始同步。", "body"),
                load, directory);
        total();
    }

    private void loaded(List<WorkspaceChats.Choice> choices) {
        add.clear();
        for (var choice : choices) add.put(choice, box(name(choice), "chat-add-" + add.size()));
        search.clear();
        filter();
        total();
        note.setText(add.isEmpty() ? "没有可添加的会话。" : "目录在 3 分钟内有效，确认时会复核账号和会话。");
        search.requestFocus();
    }

    private void filter() {
        String query = search.getText().strip().toLowerCase(Locale.ROOT);
        var rows = add.values().stream().filter(box -> box.getText().toLowerCase(Locale.ROOT).contains(query)).toList();
        directory.getChildren().setAll(search);
        directory.getChildren().addAll(rows);
        if (rows.isEmpty()) directory.getChildren().add(label("无匹配会话", "muted"));
    }

    private int total() {
        int remove = (int) stop.values().stream().filter(CheckBox::isSelected).count();
        int extra = (int) add.values().stream().filter(CheckBox::isSelected).count();
        int n = current.size() - remove + extra;
        count.setText("已选 " + n + " / 64    新增 " + extra + "    停止 " + remove);
        review.setDisable(n > 64 || remove + extra == 0);
        return n;
    }

    private void review() {
        if (total() > 64) return;
        var removed = stop.keySet().stream().filter(key -> stop.get(key).isSelected()).collect(Collectors.toUnmodifiableSet());
        var added = add.keySet().stream().filter(key -> add.get(key).isSelected()).toList();
        review.setVisible(false);
        body.getChildren().setAll(label("确认同步范围", "section-title"));
        removed.forEach(key -> body.getChildren().add(paragraph("停止    " + name(key), "warning-text")));
        added.forEach(choice -> body.getChildren().add(paragraph("新增    " + name(choice), "accent-text")));
        body.getChildren().add(paragraph("新增会话只读同步，断线最多补拉 24 小时，不下载附件。消息和任务在本机加密保存。停止同步后不会删除历史。", "body"));
        var confirm = button("确认变更", "按上述范围变更本机同步", "change-status",
                () -> run(() -> api.change(Set.copyOf(current.keySet()), removed, added), true, snapshot -> stage.close()));
        confirm.setId("chat-confirm");
        body.getChildren().add(new HBox(10, button("返回修改", "重新选择会话", "theme", this::edit), confirm));
        note.setText("未列出的会话保持原状。");
    }

    private <T> void run(Supplier<CompletionStage<T>> operation, boolean save, Consumer<T> success) {
        saving = save;
        close.setDisable(save);
        body.setDisable(true);
        review.setDisable(true);
        note.setText(save ? "正在核对并保存…" : "正在读取目录，可以关闭窗口取消选择…");
        operation.get().whenComplete((value, error) -> Platform.runLater(() -> {
            if (!stage.isShowing()) return;
            saving = false;
            close.setDisable(false);
            body.setDisable(false);
            total();
            if (error == null) success.accept(value);
            else {
                api.discard();
                add.clear();
                directory.getChildren().clear();
                edit();
                note.setText("变更未确认。请检查登录与同名会话。目录超过 3 分钟请重新读取并选择。");
            }
        }));
    }
}
