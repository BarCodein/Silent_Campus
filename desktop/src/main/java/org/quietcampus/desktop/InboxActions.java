package org.quietcampus.desktop;

import javafx.beans.property.BooleanProperty;
import javafx.scene.control.Button;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static org.quietcampus.desktop.Controls.*;

/** 收件箱交互与来源的进度、提醒确认完全独立。按钮和键盘共用相同的校验及提交路径。 */
final class InboxActions {
    record Access(boolean marks, boolean followUp, boolean editFollowUp) {}

    enum Filter {
        ACTIVE("未归档"), UNREAD("未读"), READ("已读"), ARCHIVED("已归档"), ALL("所有记录");

        private final String text;
        Filter(String text) { this.text = text; }
        public String toString() { return text; }

        boolean matches(InboxMark mark) {
            return switch (this) {
                case ACTIVE -> !mark.archived();
                case UNREAD -> !mark.archived() && !mark.read();
                case READ -> !mark.archived() && mark.read();
                case ARCHIVED -> mark.archived();
                case ALL -> true;
            };
        }
    }

    enum Action { READ, ARCHIVE, FOLLOW_UP }

    record Change(RawItem item, InboxMark expected, boolean read, boolean archived) {
        boolean accepted(WorkspaceSnapshot snapshot) {
            if (!current(snapshot, item)) {
                return false;
            }
            var actual = snapshot.inbox().get(item.key());
            return actual != null && actual.read() == read && actual.archived() == archived
                    && (expected.version() == 0 || actual.version() > expected.version());
        }

        String result() {
            if (read != expected.read()) {
                return read ? "已标为已读" : "已标为未读";
            }
            return archived ? "已归档，可在“已归档”中恢复" : "已恢复到收件箱";
        }
    }

    private final Access access;
    private final BooleanProperty busy;
    private final WorkspaceEditors.Runner runner;
    private final BiConsumer<String, Boolean> feedback;
    private final Runnable changed;
    private final Consumer<RawItem> create;
    private final Consumer<UUID> reveal;
    private WorkspaceSnapshot data;
    private Agenda agenda;
    private Change pending;
    private boolean awaiting;

    InboxActions(Access access, BooleanProperty busy, WorkspaceEditors.Runner runner,
                 BiConsumer<String, Boolean> feedback, Runnable changed, Consumer<RawItem> create, Consumer<UUID> reveal) {
        this.access = access;
        this.busy = busy;
        this.runner = runner;
        this.feedback = feedback;
        this.changed = changed;
        this.create = create;
        this.reveal = reveal;
    }

    boolean update(WorkspaceSnapshot data, Agenda agenda) {
        this.data = data;
        this.agenda = agenda;
        if (!awaiting && pending != null) {
            pending = null;
            return true;
        }
        return false;
    }

    boolean supportsMarks() { return access.marks() || !data.inbox().isEmpty(); }

    InboxMark mark(ItemKey key) {
        // 宿主可能先广播提交快照再完成回调。只暂缓目标修订的标记，不阻塞其他来源或权限推送。
        if (pending != null && pending.item().key().equals(key)
                && agenda.evidence(key).filter(pending.item()::equals).isPresent()) {
            return pending.expected();
        }
        return data.inbox().getOrDefault(key, InboxMark.unread());
    }

    static boolean current(WorkspaceSnapshot data, RawItem item) {
        return data.items().stream().filter(raw -> raw.key().equals(item.key()))
                .max(Comparator.comparingLong(RawItem::revision)).filter(item::equals).isPresent();
    }

    static Optional<UUID> followUp(WorkspaceSnapshot data, ItemKey key) {
        var linked = data.inbox().getOrDefault(key, InboxMark.unread()).followUp();
        return linked.isPresent() ? linked : data.tasks().stream()
                .filter(task -> task.evidence().contains(key)).map(Task::id).findFirst();
    }

    boolean canEdit(Task task) {
        return access.editFollowUp() && editable(data, task);
    }

    static boolean editable(WorkspaceSnapshot data, Task task) {
        return task.evidence().size() == 1 && (task.status() == Task.Status.OPEN || task.status() == Task.Status.COMPLETED)
                && data.inbox().getOrDefault(task.evidence().getFirst(), InboxMark.unread()).followUp()
                        .filter(task.id()::equals).isPresent();
    }

    String caption(AgendaEntry row) {
        if (row.localTask() || !supportsMarks()) {
            return "";
        }
        var mark = mark(row.evidence().getFirst());
        return (mark.archived() ? "归档 · " : "") + (mark.read() ? "已读" : "未读");
    }

    private Button action(AgendaEntry row, String text, String shortcut, Action action) {
        var button = button(text, text + "，" + shortcut, "theme");
        button.disableProperty().bind(busy);
        button.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getClickCount() > 1) {
                event.consume();
            }
        });
        button.setOnAction(event -> {
            if (button.getScene() != null) {
                perform(row, action);
            }
        });
        return button;
    }

    void controls(AgendaEntry row, VBox content) {
        var key = row.evidence().getFirst();
        var mark = mark(key);
        var buttons = new FlowPane(8, 6);
        if (access.marks()) {
            buttons.getChildren().addAll(
                    action(row, mark.read() ? "标为未读" : "标为已读", "Ctrl + M", Action.READ),
                    action(row, mark.archived() ? "恢复到收件箱" : "归档", "Ctrl + E", Action.ARCHIVE));
        }
        if (access.followUp() && followUp(data, key).isEmpty()) {
            buttons.getChildren().add(action(row, "创建跟进任务", "Ctrl + T", Action.FOLLOW_UP));
        }
        if (!buttons.getChildren().isEmpty()) {
            var info = caption(row);
            content.getChildren().add(3, new VBox(7, buttons,
                    paragraph((info.isEmpty() ? "" : info + "    ·    ") + "仅在本地生效，不改变平台进度。", "small")));
        }
    }

    boolean perform(AgendaEntry row, Action action) {
        if (row == null || row.localTask() || busy.get()) {
            return false;
        }
        var key = row.evidence().getFirst();
        var raw = agenda.evidence(key);
        if (raw.isEmpty()) {
            return false;
        }
        if (action == Action.FOLLOW_UP) {
            if (!access.followUp()) {
                return false;
            }
            followUp(data, key).ifPresentOrElse(id -> {
                if (data.tasks().stream().anyMatch(task -> task.id().equals(id))) {
                    reveal.accept(id);
                } else {
                    feedback.accept("跟进任务不在当前快照中，请刷新核对。", true);
                }
            }, () -> create.accept(raw.orElseThrow()));
            return true;
        }
        if (!access.marks()) {
            return false;
        }
        var original = mark(key);
        var change = new Change(raw.orElseThrow(), original,
                action == Action.READ ? !original.read() : original.read(),
                action == Action.ARCHIVE ? !original.archived() : original.archived());
        pending = change;
        awaiting = true;
        runner.run(host -> host.updateInbox(change.item(), original, change.read(), change.archived())
                .thenApply(snapshot -> {
                    if (!change.accepted(snapshot)) {
                        throw new IllegalStateException("Inbox update not confirmed");
                    }
                    return snapshot;
                }), success -> {
            awaiting = false;
            boolean applied = change.accepted(data);
            boolean confirmed = success && applied;
            if (confirmed || !applied) {
                pending = null;
            }
            changed.run();
            feedback.accept(confirmed ? change.result() : "未能确认收件箱更改，请刷新后核对。", !confirmed);
        });
        return true;
    }
}
