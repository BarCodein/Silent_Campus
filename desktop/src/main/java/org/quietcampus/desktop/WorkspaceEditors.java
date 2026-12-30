package org.quietcampus.desktop;

import javafx.beans.property.BooleanProperty;
import javafx.css.PseudoClass;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import static org.quietcampus.desktop.Controls.*;

/** 编辑窗口保留用户确认时的身份和字段，不用后台推送静默改写表单。 */
final class WorkspaceEditors {
    @FunctionalInterface
    interface Runner {
        void run(Function<WorkspaceHost, CompletionStage<WorkspaceSnapshot>> operation, Consumer<Boolean> receipt);
    }

    private final Scene owner;
    private final ZoneId zone;
    private final BooleanProperty busy;
    private final Runner runner;
    private final BiConsumer<String, Boolean> feedback;
    private final Consumer<UUID> reveal;
    private Stage dialog;
    private WorkspaceSnapshot data;
    private SourceHealth editing;

    WorkspaceEditors(Scene owner, ZoneId zone, BooleanProperty busy, Runner runner,
                     BiConsumer<String, Boolean> feedback, Consumer<UUID> reveal) {
        this.owner = owner;
        this.zone = zone;
        this.busy = busy;
        this.runner = runner;
        this.feedback = feedback;
        this.reveal = reveal;
    }

    void update(WorkspaceSnapshot data) {
        this.data = data;
        if (editing != null && !authorized(editing)) {
            close();
            feedback.accept("来源权限已变化，请重新查看来源设置。", true);
        }
    }

    private boolean authorized(SourceHealth source) {
        var current = data.activity().get(source.key());
        return data.states().containsKey(source.key()) && current != null && current.canConfigure()
                && current.canLabelContact() == source.activity().canLabelContact();
    }

    void close() {
        if (dialog != null) {
            dialog.close();
        }
    }

    private static TextField field(String id, String value, String description) {
        var field = new TextField(value);
        field.setId(id);
        field.getStyleClass().add("editor-input");
        field.setAccessibleText(description);
        return field;
    }

    void task(Task expected, boolean cancel) {
        task(expected, cancel, null);
    }

    void followUp(RawItem item) {
        task(null, false, item);
    }

    private void task(Task expected, boolean cancel, RawItem item) {
        boolean create = expected == null;
        boolean editFollowUp = !create && !expected.evidence().isEmpty();
        String heading = item != null ? "创建跟进任务" : editFollowUp ? "编辑跟进任务"
                : create ? "新建任务" : cancel ? "取消任务" : "编辑任务";
        String name = create ? "" : expected.title();
        String localDue = ManualChange.showDate(expected, zone);
        if (item != null) {
            var preview = AgendaEntry.from(item).preview();
            name = preview.isBlank() ? item.title() : preview;
            localDue = item.dueAt().map(time -> TimeLabels.full(time, zone)).orElse("");
        }
        var title = field("manual-title", name, "任务标题");
        var due = field("manual-due", localDue, "本地截止时间，留空表示无截止");
        due.setPromptText("例如 2027-01-08 18:00");
        var content = cancel
                ? new VBox(12, paragraph(expected.title(), "section-title"),
                        paragraph("取消后会保留本地记录，不再提醒。此操作无法在窗口内撤销。", "warning-text"))
                : new VBox(10, paragraph("任务标题", "section-title"), title,
                        paragraph("截止时间    ·    " + zone, "section-title"), due,
                        paragraph("留空表示无截止。只保存在本地，不修改平台。", "muted"));
        if (item != null) {
            content.getChildren().addFirst(paragraph("跟进所选消息    ·    " + item.title(), "muted"));
        }
        var form = new Form(heading, content, cancel ? "确认取消任务" : "保存任务");
        title.textProperty().addListener((o, old, text) -> form.warn(""));
        due.textProperty().addListener((o, old, text) -> form.warn(""));
        form.confirm.setOnAction(event -> {
            try {
                if (item != null) {
                    if (!InboxActions.current(data, item)) {
                        form.warn("原文已更新，请关闭后重新核对。");
                        return;
                    }
                    if (InboxActions.followUp(data, item.key()).isPresent()) {
                        form.warn("此消息已有任务，请关闭后查看关联任务。");
                        return;
                    }
                    var change = ManualChange.fields(null, title.getText(), due.getText(), zone, item.dueAt());
                    form.submit(host -> host.createFollowUp(item, change.id(), change.title(), change.dueAt()),
                            snapshot -> InboxActions.followUp(snapshot, item.key())
                                    .filter(id -> snapshot.tasks().stream().anyMatch(task -> task.id().equals(id))).isPresent(),
                            () -> {
                                var id = InboxActions.followUp(data, item.key()).orElseThrow();
                                reveal.accept(id);
                                feedback.accept("已关联跟进任务", false);
                            });
                    return;
                }
                if (!create && !data.tasks().contains(expected)) {
                    form.warn("该任务已变化，请关闭后重新核对。");
                    return;
                }
                if (editFollowUp) {
                    if (!InboxActions.editable(data, expected)) {
                        form.warn("跟进关系已变化，请关闭后重新核对。");
                        return;
                    }
                    var change = ManualChange.fields(expected, title.getText(), due.getText(), zone, expected.dueAt());
                    var updated = new Task(expected.id(), change.title(), change.dueAt(), expected.status(),
                            expected.urgency(), expected.handler(), expected.evidence());
                    form.submit(host -> host.editFollowUp(expected, change.title(), change.dueAt()),
                            result -> result.tasks().contains(updated) && InboxActions.editable(result, updated),
                            () -> feedback.accept("跟进任务已更新", false));
                    return;
                }
                var change = ManualChange.prepare(expected, title.getText(), due.getText(), zone, cancel);
                form.submit(change::submit, change::confirmed, () -> {
                    if (create) {
                        reveal.accept(change.id());
                    }
                    feedback.accept(cancel ? "本地任务已取消" : create ? "已新建本地任务" : "本地任务已更新", false);
                });
            } catch (IllegalArgumentException invalid) {
                form.warn(invalid.getMessage());
            }
        });
        form.show();
        if (!cancel) {
            title.requestFocus();
        }
    }

    void source(SourceHealth source) {
        if (!authorized(source)) {
            return;
        }
        editing = source;
        boolean direct = source.activity().canLabelContact();
        var base = source.activity().preferences();
        var name = field("source-name", base.displayName(), "来源本地显示名");
        name.setPromptText("留空恢复默认名称");
        var important = new CheckBox("重要联系人");
        var teacher = new CheckBox("教师来源");
        important.setSelected(base.importantContact());
        teacher.setSelected(base.teacher());
        var content = new VBox(10, paragraph(source.name(), "section-title"), paragraph("本地显示名", "muted"), name);
        if (direct) {
            content.getChildren().addAll(important, teacher,
                    paragraph("仅标记这个私聊对端。请先核实身份，设置只影响本地规则。", "muted"));
        } else {
            content.getChildren().add(paragraph("此来源仅能设置本地显示名，不会标记群内成员身份。", "muted"));
        }
        var form = new Form("来源设置", content, "保存来源设置");
        name.textProperty().addListener((o, old, text) -> form.warn(""));
        form.confirm.setOnAction(event -> {
            if (!authorized(source)
                    || !data.activity().get(source.key()).preferences().equals(base)) {
                form.warn("此来源或设置已变化，请关闭后重新核对。");
                return;
            }
            try {
                var desired = new SourcePreferences(name.getText(), direct && important.isSelected(),
                        direct && teacher.isSelected());
                form.submit(host -> host.configureSource(source.key(), base, desired),
                        result -> result.states().containsKey(source.key()) && result.activity().containsKey(source.key())
                                && result.activity().get(source.key()).preferences().equals(desired),
                        () -> feedback.accept("来源设置已保存", false));
            } catch (IllegalArgumentException invalid) {
                form.warn("请使用不超过 128 个字符的单行显示名。");
            }
        });
        form.show();
        name.requestFocus();
    }

    private final class Form {
        private final Stage stage = new Stage();
        private final VBox fields;
        private final Button confirm;
        private final Button dismiss = button("放弃并返回", "放弃编辑并返回", "theme", stage::close);
        private final javafx.scene.control.Label warning = paragraph("", "warning-text");

        Form(String heading, VBox fields, String caption) {
            this.fields = fields;
            confirm = button(caption, caption, "change-status");
            confirm.disableProperty().bind(busy);
            warning.managedProperty().bind(warning.textProperty().isNotEmpty());
            warning.visibleProperty().bind(warning.managedProperty());
            var content = new VBox(15, paragraph(heading, "heading"), fields, warning,
                    new FlowPane(8, 6, confirm, dismiss));
            content.getStyleClass().add("notice");
            var pane = scroll(heading);
            pane.setContent(content);
            var scene = new Scene(pane, Math.min(owner.getWidth(), 450), Math.min(owner.getHeight(), 430));
            scene.getStylesheets().addAll(owner.getStylesheets());
            var dark = PseudoClass.getPseudoClass("dark");
            pane.pseudoClassStateChanged(dark, owner.getRoot().getPseudoClassStates().contains(dark));
            scene.setOnKeyPressed(event -> {
                if (event.getCode() == KeyCode.ESCAPE) {
                    stage.close();
                    event.consume();
                }
            });
            stage.setTitle("QuietCampus · " + heading);
            stage.initOwner(owner.getWindow());
            stage.initModality(Modality.WINDOW_MODAL);
            stage.setMinWidth(320);
            stage.setScene(scene);
            stage.setOnHidden(event -> {
                dialog = null;
                editing = null;
            });
        }

        void show() {
            dialog = stage;
            stage.show();
        }

        void warn(String message) {
            warning.setText(message);
        }

        void submit(Function<WorkspaceHost, CompletionStage<WorkspaceSnapshot>> operation,
                    Predicate<WorkspaceSnapshot> matches, Runnable success) {
            if (busy.get() || !stage.isShowing()) {
                return;
            }
            fields.setDisable(true);
            warn("正在保存，关闭窗口不会撤销本次操作。");
            dismiss.setText("关闭");
            dismiss.setAccessibleText("关闭编辑窗口");
            confirm.setOnAction(event -> submit(operation, matches, success));
            runner.run(operation, ok -> {
                if (ok && matches.test(data)) {
                    if (stage.isShowing()) {
                        stage.close();
                        success.run();
                    } else {
                        feedback.accept("本地更改已保存", false);
                    }
                } else {
                    feedback.accept("未能确认保存结果，请刷新核对。", true);
                    confirm.setText("重试");
                    confirm.setAccessibleText("使用原请求重试");
                    warn("未能确认保存结果。可用原请求重试，或关闭后刷新核对。");
                }
            });
        }
    }
}
