package org.quietcampus.desktop;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.quietcampus.core.MessageDecision;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.quietcampus.desktop.Controls.*;

/** 仅展示宿主投递的事件。关闭弹窗不等于确认，也不替宿主决定稍后重投的时机。 */
final class UrgentNotices {
    sealed interface Target {
        Optional<String> summary(WorkspaceSnapshot data);
    }

    record LocalTask(UUID id) implements Target {
        @Override
        public Optional<String> summary(WorkspaceSnapshot data) {
            return data.tasks().stream().filter(task -> task.id().equals(id)
                    && (task.status() == Task.Status.OPEN || task.status() == Task.Status.NEEDS_CONFIRMATION))
                    .map(task -> data.settings().hideTitles() ? "有紧急任务待处理" : task.title()).findFirst();
        }
    }

    record Message(ItemKey key) implements Target {
        @Override
        public Optional<String> summary(WorkspaceSnapshot data) {
            return summary(data, data.inbox().getOrDefault(key, InboxMark.unread()));
        }

        Optional<String> summary(WorkspaceSnapshot data, InboxMark mark) {
            var flags = data.flags().get(key);
            if (mark.read() || mark.archived() || flags == null || flags.delivery() != MessageDecision.Delivery.URGENT
                    || flags.conversationRule() && data.activity().get(key.source()).paused()
                    || !flags.conversationRule() && data.tasks().stream().anyMatch(task -> task.evidence().contains(key))) {
                return Optional.empty();
            }
            // 即使允许显示任务标题，私聊弹窗也不带正文、标题、来源和联系人。
            return data.items().stream().filter(item -> item.key().equals(key))
                    .max(java.util.Comparator.comparingLong(RawItem::revision))
                    .filter(item -> item.progress() != RawItem.Progress.DONE).map(item -> "有紧急消息待查看");
        }
    }

    private final Clock clock;
    private final boolean writable;
    private final Consumer<WorkspaceCommand> submit;
    private final Consumer<UUID> reveal;
    private final Consumer<ItemKey> revealMessage;
    private final Function<ItemKey, InboxMark> displayed;
    private final Map<String, Target> pending = new LinkedHashMap<>();
    private final Map<String, Instant> handled = new LinkedHashMap<>();
    private final Label headline = paragraph("", "heading");
    private final Label guidance = paragraph("", "muted");
    private final Label failure = paragraph("", "warning-text");
    private final Button snooze = button("", "稍后提醒", "theme");
    private final Button acknowledge = button("确认已读", "确认已读，保留任务状态", "change-status");
    private final Button details = button("查看任务", "打开工作区查看任务", "text-button");
    private final Consumer<Integer> count;
    private Stage popup;
    private WorkspaceSnapshot data;
    private String current;
    private final java.util.Set<String> presented = new java.util.HashSet<>();
    private final boolean diagnostics = Boolean.getBoolean("quietcampus.chatDiagnostics");

    UrgentNotices(Clock clock, boolean writable, Consumer<WorkspaceCommand> submit,
                  Consumer<UUID> reveal, Consumer<ItemKey> revealMessage, Consumer<Integer> count,
                  Function<ItemKey, InboxMark> displayed) {
        this.clock = clock;
        this.writable = writable;
        this.submit = submit;
        this.reveal = reveal;
        this.revealMessage = revealMessage;
        this.count = count;
        this.displayed = displayed;
        acknowledge.setOnAction(event -> send(Optional.empty()));
        snooze.setOnAction(event -> send(Optional.of(clock.instant().plus(data.settings().snoozeMinutes(),
                ChronoUnit.MINUTES))));
        details.setOnAction(event -> {
            if (current != null) {
                switch (pending.get(current)) {
                    case LocalTask task -> this.reveal.accept(task.id());
                    case Message message -> this.revealMessage.accept(message.key());
                }
                popup.hide();
            }
        });
    }

    private void send(Optional<Instant> until) {
        if (current != null && writable) {
            failure.setText("");
            submit.accept(new WorkspaceCommand.Reminder(current, until));
        }
    }

    void busy(boolean value) {
        snooze.setDisable(value);
        acknowledge.setDisable(value);
    }

    private Optional<String> summary(Target target) {
        return target instanceof Message message ? message.summary(data, displayed.apply(message.key())) : target.summary(data);
    }

    void offer(String eventId, Target target) {
        if (!data.settings().remindersEnabled() || summary(target).isEmpty() || pending.containsKey(eventId)
                || clock.instant().isBefore(handled.getOrDefault(eventId, Instant.MIN))) {
            return;
        }
        // 新修订可能使用新事件号。同一目标只显示一次，回执必须对应当前有效投递。
        pending.values().remove(target);
        pending.put(eventId, target);
        handled.remove(eventId);
        show();
        if (diagnostics && target instanceof Message && !eventId.equals(current)) {
            System.err.println("CHAT_PENDING count=" + pending.size());
        }
    }

    void update(WorkspaceSnapshot snapshot) {
        data = snapshot;
        reconcile();
    }

    void reconcile() {
        pending.values().removeIf(target -> !data.settings().remindersEnabled() || summary(target).isEmpty());
        sync();
    }

    private void sync() {
        presented.retainAll(pending.keySet());
        count.accept(pending.size());
        if (pending.isEmpty()) {
            current = null;
            if (popup != null) {
                popup.hide();
                headline.setText("");
            }
            return;
        }
        String first = pending.keySet().iterator().next();
        if (!first.equals(current)) {
            failure.setText("");
            current = first;
        }
        var settings = data.settings();
        var target = pending.get(current);
        details.setText(target instanceof Message ? "查看原文" : "查看任务");
        details.setAccessibleText(details.getText());
        String text = summary(target).orElseThrow().replaceAll("\\s+", " ");
        if (text.codePointCount(0, text.length()) > 80) {
            text = text.substring(0, text.offsetByCodePoints(0, 80)) + "…";
        }
        headline.setText(text);
        guidance.setText("待阅 " + pending.size() + " 条    ·    关闭弹窗后可从主窗口再次查看。");
        snooze.setText(settings.snoozeMinutes() + " 分钟后提醒");
        snooze.setAccessibleText(snooze.getText());
        if (popup != null && popup.isShowing()) {
            popup.sizeToScene();
            presented();
        }
    }

    private void presented() {
        if (!diagnostics || !popup.isShowing() || !(pending.get(current) instanceof Message message)
                || !presented.add(current)) return;
        var flags = data.flags().get(message.key());
        if (flags == null || !flags.conversationRule()) return;
        var now = clock.instant();
        var delay = data.items().stream().filter(item -> item.key().equals(message.key()))
                .max(java.util.Comparator.comparingLong(RawItem::revision)).map(RawItem::observedAt)
                .filter(at -> !at.isAfter(now)).map(at -> java.time.Duration.between(at, now).toMillis());
        System.err.println("CHAT_PRESENTED kind=" + (flags.privateChat() ? "DIRECT" : "GROUP")
                + delay.map(ms -> " captureToWindowMs=" + ms).orElse(""));
    }

    void show() {
        if (pending.isEmpty()) {
            return;
        }
        if (popup == null) {
            popup = new Stage();
            popup.setTitle("QuietCampus · 紧急提醒");
            var actions = new FlowPane(8, 8, details);
            if (writable) {
                actions.getChildren().addAll(snooze, acknowledge);
            }
            var heading = paragraph("紧急提醒", "urgent-text");
            heading.setGraphic(WorkspaceIcon.BELL.graphic());
            failure.managedProperty().bind(failure.textProperty().isNotEmpty());
            failure.visibleProperty().bind(failure.managedProperty());
            var content = new VBox(12, heading, headline, guidance, actions, failure);
            content.getStyleClass().add("notice");
            content.setPrefWidth(380);
            var scene = new Scene(content);
            scene.getStylesheets().add(getClass().getResource("inbox.css").toExternalForm());
            scene.setOnKeyPressed(event -> {
                if (event.getCode() == KeyCode.ESCAPE) {
                    popup.hide();
                }
            });
            popup.setScene(scene);
            popup.setResizable(false);
        }
        sync();
        if (!popup.isShowing()) {
            popup.sizeToScene();
            popup.show();
            presented();
            details.requestFocus();
        }
    }

    void result(WorkspaceCommand.Reminder reminder, boolean success) {
        if (!success) {
            if (reminder.eventId().equals(current)) {
                failure.setText("未能保存，提醒仍待处理。请重试。");
                show();
            }
            return;
        }
        pending.remove(reminder.eventId());
        handled.put(reminder.eventId(), reminder.snoozeUntil().orElse(Instant.MAX));
        if (handled.size() > 1024) {
            handled.remove(handled.keySet().iterator().next());
        }
        sync();
        show();
    }

    void close() {
        if (popup != null) {
            popup.close();
        }
        pending.clear();
        handled.clear();
    }
}
