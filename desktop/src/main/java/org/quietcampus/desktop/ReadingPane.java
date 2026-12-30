package org.quietcampus.desktop;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.quietcampus.desktop.Controls.*;

final class ReadingPane {
    private Agenda agenda;
    private final TaskActions actions;
    private final Runnable saving;
    private Button statusButton;
    private final ScrollPane detail = scroll("事项详情");
    private final ScrollPane health = scroll("来源状态");

    ReadingPane(Agenda agenda, ZoneId zone, Consumer<SourceHealth> showRecords, TaskActions actions, Runnable saving) {
        this(agenda, zone, showRecords, actions, saving, null, null);
    }

    ReadingPane(Agenda agenda, ZoneId zone, Consumer<SourceHealth> showRecords, TaskActions actions, Runnable saving,
                Function<SourceHealth, Button> pause, Function<SourceHealth, Button> configure) {
        this(agenda, zone, showRecords, actions, saving, pause, configure, java.util.Set.of());
    }

    ReadingPane(Agenda agenda, ZoneId zone, Consumer<SourceHealth> showRecords, TaskActions actions, Runnable saving,
                Function<SourceHealth, Button> pause, Function<SourceHealth, Button> configure,
                java.util.Set<org.quietcampus.domain.SourceKey> recoveryGaps) {
        this.actions = actions;
        this.saving = saving;
        this.agenda = agenda;
        var content = new VBox(18);
        content.getStyleClass().add("sources");
        content.getChildren().add(paragraph("来源状态", "title"));
        content.getChildren().add(paragraph(agenda.sources().size() + " 个来源    ·    本地时区 " + zone, "muted"));
        if (agenda.sources().isEmpty()) {
            content.getChildren().addAll(paragraph("未配置数据源", "heading"),
                    paragraph("请先在本地完成来源配置与授权。此窗口不会自动添加来源。", "body"));
        }
        for (var source : agenda.sources()) {
            var status = paragraph(source.summary(), source.current() ? "accent-text" : "warning-text");
            if (actions == null) {
                status.setGraphic((source.current() ? WorkspaceIcon.CHECK : source.activity().paused()
                        ? WorkspaceIcon.PAUSE : source.activity().syncing()
                        ? WorkspaceIcon.REFRESH : WorkspaceIcon.NOTICE).graphic());
            }
            var last = source.lastSuccess().map(time -> TimeLabels.full(time, zone)).orElse("未提供时间");
            var card = new VBox(10, paragraph(source.name(), "section-title"), status,
                    paragraph("本地记录 " + source.count() + " 条    ·    上次成功  " + last, "muted"),
                    paragraph(source.guidance(), "body"));
            if (recoveryGaps.contains(source.key())) {
                card.getChildren().add(paragraph("同步曾中断超过 24 小时。只能补拉最近 24 小时内获授权的消息，请到钉钉核对更早记录。",
                        "warning-text"));
            }
            if (actions == null && source.state().filter(state -> state.status() == SourceState.Status.UNAVAILABLE)
                    .isPresent() && !source.activity().syncing() && !source.activity().paused()) {
                card.getChildren().add(paragraph("请确认来源客户端可连接，恢复后再刷新。", "muted"));
            }
            if (actions == null) {
                boolean login = source.activity().live() == SourceActivity.Live.LOGIN_REQUIRED;
                var connection = paragraph(source.connection(), login ? "warning-text" : "muted");
                connection.setGraphic(WorkspaceIcon.SOURCES.graphic());
                card.getChildren().add(2, connection);
                if (login && !source.activity().paused()) {
                    card.getChildren().add(paragraph("实时连接需要登录。请在来源客户端重新登录后核对同步进度。", "warning-text"));
                }
                var tags = source.activity().preferences();
                if (!source.conversation().isEmpty()) {
                    var duplicate = agenda.sources().stream().filter(other -> !other.key().equals(source.key()))
                            .anyMatch(other -> other.name().equals(source.name()));
                    String scope = source.key().scope();
                    String suffix = duplicate ? "    ·    " + scope.substring(Math.max(0, scope.length() - 6)) : "";
                    card.getChildren().add(1, paragraph(source.conversation() + suffix, "accent-text"));
                }
                if (source.activity().canLabelContact() && (tags.importantContact() || tags.teacher())) {
                    card.getChildren().add(paragraph((tags.importantContact() ? "重要联系人    " : "")
                            + (tags.teacher() ? "教师来源" : ""), "accent-text"));
                }
                var controls = new FlowPane(8, 6);
                if (source.activity().canPause()) {
                    controls.getChildren().add(pause.apply(source));
                }
                if (source.activity().canConfigure()) {
                    controls.getChildren().add(configure.apply(source));
                }
                if (!controls.getChildren().isEmpty()) {
                    card.getChildren().add(controls);
                }
            }
            if (source.count() > 0 && agenda.sources().size() > 1) {
                var open = button("查看此来源的记录", "仅显示此来源的记录", "text-button",
                        () -> showRecords.accept(source));
                open.setAccessibleText("查看" + source.name() + "的记录");
                card.getChildren().add(open);
            }
            card.getStyleClass().add("source-card");
            content.getChildren().add(card);
        }
        health.setContent(content);
    }

    void updateTasks(Agenda agenda) {
        this.agenda = agenda;
    }

    void setReloading(boolean reloading) {
        if (statusButton != null) {
            if (statusButton.isFocused()) {
                detail.requestFocus();
            }
            statusButton.setDisable(reloading);
        }
    }

    ScrollPane health() {
        return health;
    }

    ScrollPane detail() {
        return detail;
    }

    void empty(Agenda.Section section, boolean filtered) {
        statusButton = null;
        var content = new VBox(14);
        content.getStyleClass().add("reading");
        if (section == Agenda.Section.TASKS) {
            content.getChildren().add(paragraph(agenda.taskCount() == 0 ? "暂无本地任务" : "未找到匹配项", "heading"));
            if (filtered) {
                content.getChildren().add(paragraph("按 Esc 清空筛选。", "body"));
            }
            if (actions != null && actions.supportsReload()) {
                content.getChildren().add(paragraph("按 F5 重新读取本地任务。来源记录和平台进度保持不变。", "muted"));
            }
            detail.setContent(content);
            detail.setVvalue(0);
            return;
        }
        if (filtered && (agenda.recordCount() > 0 || agenda.taskCount() > 0)) {
            content.getChildren().addAll(paragraph("未找到匹配项", "heading"),
                    paragraph("按 Esc 清空搜索和截止筛选，或换一个关键词。", "body"));
        } else if (section == Agenda.Section.TODAY && (agenda.recordCount() > 0 || agenda.taskCount() > 0)) {
            content.getChildren().addAll(paragraph("今日暂无优先事项", "heading"),
                    paragraph("按 Ctrl + 2 查看其他日期的记录和已结束的任务。", "body"));
        }
        if (agenda.sources().size() == 1) {
            content.getChildren().add(paragraph(agenda.sources().getFirst().name(), "section-title"));
            content.getChildren().add(paragraph(agenda.sources().getFirst().guidance(), "body"));
        }
        content.getChildren().add(paragraph("按 Ctrl + 3 查看来源状态和上次同步时间。", "muted"));
        detail.setContent(content);
        detail.setVvalue(0);
    }

    void display(AgendaEntry entry, ZonedDateTime now) {
        statusButton = null;
        var content = new VBox(18);
        content.getStyleClass().add("reading");
        detail.setContent(content);
        detail.setVvalue(0);
        if (entry == null) {
            content.getChildren().add(paragraph("选择一条事项查看详情", "muted"));
            return;
        }
        var rank = entry.rank(now);
        var type = paragraph(entry.kind() + "    /    " + entry.source(), "muted");
        var breadcrumb = new HBox(12, badge(rank), type);
        breadcrumb.setAlignment(Pos.CENTER_LEFT);
        var title = paragraph(entry.title(), "title");
        title.setId("detail-title");
        var due = paragraph(entry.lessonLog() || entry.conversation()
                ? (entry.hasSentTime() ? "消息时间  " : "采集于  ") + TimeLabels.full(entry.observed().orElseThrow(), now.getZone())
                : TimeLabels.due(entry.due(), now),
                rank.style.equals("urgent") ? "urgent-text" : "accent-text");
        due.setGraphic(icon("M 8,1 A 7,7 0 1,0 8.01,1 Z M8,4 V8 L11,10", "line-icon"));
        var progress = paragraph((entry.localTask() ? "本地状态" : "来源进度") + "    " + entry.progress(), "muted");
        var meta = new VBox(9, due);
        if (!entry.lessonLog() && !entry.conversation()) meta.getChildren().add(progress);
        var caution = agenda.caution(entry);
        var action = new VBox(6, paragraph(entry.lessonLog() ? "课堂日志" : "下一步",
                caution.isPresent() ? "warning-text" : "accent-text"),
                paragraph(caution.orElse(entry.lessonLog() ? "仅供回顾。无法据此确认本人是否进入课堂或签到。"
                        : entry.nextStep()), "body"), paragraph(entry.reason(now), "muted"));
        action.getStyleClass().add("action");
        content.getChildren().addAll(breadcrumb, title, meta);
        if (!entry.conversation() || entry.flags().orElseThrow().card() != MessageFlags.CardHint.NONE) {
            content.getChildren().add(action);
        }
        entry.flags().ifPresent(flags -> {
            var labels = new java.util.ArrayList<String>();
            if (flags.privateChat()) {
                labels.add("私聊");
            }
            if (flags.mentioned()) {
                labels.add("提及我");
            }
            if (flags.importantContact()) {
                labels.add("重要联系人");
            }
            if (!labels.isEmpty()) {
                meta.getChildren().add(paragraph(String.join("   ·   ", labels), "accent-text"));
            }
        });
        if (!entry.lessonLog() && !entry.conversation() && actions == null && entry.evidence().stream()
                .anyMatch(key -> agenda.evidence(key).filter(item -> item.progress() == RawItem.Progress.UNKNOWN)
                        .isPresent())) {
            meta.getChildren().add(paragraph("进度未知表示来源未说明是否完成，请在原平台核实。", "warning-text"));
        }
        entry.task().filter(task -> actions != null && actions.editable(task)).ifPresent(task -> {
            var area = new FlowPane(12, 6);
            area.setAlignment(Pos.CENTER_LEFT);
            var error = actions.error(task).map(text -> paragraph(text, "warning-text"));
            error.ifPresent(content.getChildren()::add);
            var caption = task.status() == Task.Status.OPEN ? "标记完成" : "重新打开";
            var change = button(caption, caption + "，仅修改本地任务", "change-status");
            statusButton = change;
            change.setDisable(actions.reloading());
            change.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
                if (event.getClickCount() > 1) {
                    event.consume();
                }
            });
            change.setOnAction(event -> {
                if (change.getScene() != null && actions.submit(task)) {
                    error.ifPresent(content.getChildren()::remove);
                    if (change.isFocused()) {
                        detail.requestFocus();
                    }
                    change.setDisable(true);
                    change.setText("正在保存…");
                    saving.run();
                }
            });
            if (actions.pending(task)) {
                change.setDisable(true);
                change.setText("正在保存…");
            }
            area.getChildren().addAll(change, label("仅修改本地任务，不影响平台", "small"));
            content.getChildren().add(area);
        });
        if (entry.localTask()) {
            for (var key : entry.evidence()) {
                agenda.evidence(key).ifPresentOrElse(
                        item -> content.getChildren().add(record(item, entry, now)),
                        () -> content.getChildren().add(paragraph(agenda.sourceName(key.source())
                                + " 的原始记录不在当前快照中。", "warning-text")));
            }
        } else {
            var item = agenda.evidence(entry.evidence().getFirst()).orElseThrow();
            content.getChildren().add(record(item, entry, now));
            var linked = agenda.linkedTasks(item.key());
            if (!linked.isEmpty()) {
                content.getChildren().add(paragraph("关联任务", "section-title"));
                for (var task : linked) {
                    content.getChildren().add(paragraph(task.title() + "    ·    " + task.progress()
                            + "    ·    " + TimeLabels.due(task.due(), now), "muted"));
                }
            }
        }
    }

    private VBox record(RawItem item, AgendaEntry owner, ZonedDateTime now) {
        var section = new VBox(10);
        section.getStyleClass().add("record");
        if (owner.localTask()) {
            var entry = AgendaEntry.from(item);
            String title = owner.title().equals(item.title()) ? "来源依据" : item.title();
            section.getChildren().addAll(paragraph(title + "    ·    " + entry.kind(), "section-title"),
                    paragraph(agenda.sourceName(item.key().source()) + "    ·    来源进度  " + entry.progress(), "muted"));
            if (!owner.due().equals(entry.due())) {
                section.getChildren().add(paragraph("来源时间    " + TimeLabels.due(entry.due(), now), "warning-text"));
            }
        } else {
            section.getChildren().add(paragraph("来源原文", "section-title"));
        }
        String empty = owner.conversation() ? "此消息没有可显示的文字，请在钉钉中查看原件。" : "未提供正文";
        section.getChildren().add(paragraph(item.body().isBlank() ? empty : item.body(), "body"));
        if (!owner.lessonLog() && !owner.conversation()) {
            section.getChildren().add(paragraph("采集于  " + TimeLabels.full(item.observedAt(), now.getZone()), "muted"));
        }
        agenda.sources().stream().filter(source -> source.key().equals(item.key().source()) && !source.current())
                .findFirst().ifPresent(source -> section.getChildren().add(paragraph(source.summary(), "warning-text")));
        return section;
    }
}
