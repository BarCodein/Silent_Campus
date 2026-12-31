package org.quietcampus.desktop;

import javafx.beans.property.BooleanProperty;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static org.quietcampus.desktop.Controls.*;
import static org.quietcampus.desktop.WorkspaceCommand.Kind.*;

final class WorkspaceTools {
    private final ScrollPane settings = scroll("规则与提醒");
    private final BorderPane preferences = new BorderPane(settings);
    private final ScrollPane focus = scroll("专注与今日应用统计");
    private final CheckBox enabled = new CheckBox("接收紧急提醒");
    private final CheckBox hide = new CheckBox("隐藏提醒标题");
    private final CheckBox tray = new CheckBox("关闭主窗口后留在托盘");
    private final CheckBox urgentPrivate = new CheckBox("私聊");
    private final CheckBox urgentMention = new CheckBox("提及我");
    private final CheckBox urgentImportant = new CheckBox("重要联系人");
    private final CheckBox collect = new CheckBox("专注期间统计前台应用使用时间");
    private final Label consent = paragraph("", "muted");
    private final TextField snooze = new TextField();
    private final TextArea keywords = new TextArea();
    private final TextArea muted = new TextArea();
    private final Label problem = paragraph("", "warning-text");
    private final Label comparison = paragraph("", "body");
    private long draftRevision;
    private final Label countdown = label("", "timer");
    private final Label total = paragraph("", "body");
    private final VBox applications = new VBox(10);
    private final FlowPane start = new FlowPane(8, 8);
    private final Button stop;
    private final Consumer<WorkspaceCommand> submit;
    private WorkspaceSettings latest;
    private WorkspaceSettings base;
    private FocusStats stats;
    private boolean dirty;
    private final PracticeDelegationPanel delegation;

    WorkspaceTools(Set<WorkspaceCommand.Kind> available, Consumer<WorkspaceCommand> submit, BooleanProperty busy,
                   Runnable showSettings, WorkspaceServices services, Clock clock, BiConsumer<String, Boolean> feedback) {
        this.submit = submit;
        var form = new VBox(15);
        form.getStyleClass().add("sources");
        snooze.setId("snooze");
        snooze.setAccessibleText("稍后提醒的分钟数");
        snooze.setMaxWidth(140);
        keywords.setAccessibleText("紧急关键词，每行一条");
        keywords.setId("urgent-keywords");
        keywords.setPromptText("每行一个关键词");
        keywords.setPrefRowCount(4);
        keywords.setWrapText(true);
        muted.setAccessibleText("静默关键词，每行一条");
        muted.setId("muted-keywords");
        muted.setPromptText("每行一个关键词");
        muted.setPrefRowCount(3);
        muted.setWrapText(true);
        collect.setId("collect-usage");
        collect.setWrapText(true);
        for (var check : new CheckBox[] {enabled, hide, tray, urgentPrivate, urgentMention, urgentImportant, collect}) {
            check.selectedProperty().addListener((o, old, value) -> edited());
        }
        keywords.textProperty().addListener((o, old, value) -> edited());
        muted.textProperty().addListener((o, old, value) -> edited());
        snooze.textProperty().addListener((o, old, value) -> edited());
        var privacy = new VBox(8, collect, paragraph("默认关闭。勾选并保存后，仅在专注期间每秒读取一次前台应用的文件名，"
                + "用于本地时长统计。不读取窗口标题、路径、命令行或键盘内容。取消勾选并保存可停止统计。", "muted"));
        privacy.getStyleClass().add("action");
        var editor = new VBox(12, privacy, enabled, hide, paragraph("稍后提醒（1 至 1440 分钟）", "muted"), snooze,
                tray, paragraph("无可用托盘时，关闭将直接退出。顶部“退出”始终结束应用。", "muted"),
                paragraph("优先提醒", "section-title"),
                new FlowPane(10, 8, urgentPrivate, urgentMention, urgentImportant),
                paragraph("只使用已核实的分类。关闭某项后，临期任务等其他规则仍可能触发提醒。", "muted"),
                paragraph("紧急关键词", "section-title"),
                paragraph("每行一条，保存后由本地规则处理。清空可移除自定义关键词。", "muted"), keywords,
                paragraph("静默关键词", "section-title"),
                paragraph("降低普通消息的打扰。直接提及、重要联系人和行动要求等仍由本地规则判断。", "muted"), muted);
        if (services.chats().isPresent()) {
            urgentPrivate.setDisable(true);
            urgentMention.setDisable(true);
            urgentImportant.setDisable(true);
            editor.getChildren().add(7, paragraph("钉钉优先使用会话规则。开启通知后，私聊和白名单群即时提醒。请在“来源”中管理群名单。下方关键词不改变钉钉的投递方式。", "accent-text"));
        }
        delegation = services.delegation().map(api ->
                new PracticeDelegationPanel(api, services.runner(), busy, clock, feedback)).orElse(null);
        if (delegation != null) form.getChildren().add(delegation);
        if (services.backup() != null) {
            form.getChildren().add(new WorkspaceBackup(services.backup(), services.backupChooser(), busy, feedback));
        }
        services.extensions().ifPresent(api -> form.getChildren().add(
                new ExtensionPanel(api, services.jarChooser(), services.runner(), busy, clock, feedback)));
        form.getChildren().addAll(paragraph("规则与提醒", "title"), editor);
        if (available.contains(SETTINGS)) {
            var save = button("保存设置", "保存规则与提醒设置", "change-status", this::save);
            var cancel = button("放弃修改", "重新读取最新设置", "text-button", this::load);
            save.disableProperty().bind(busy);
            cancel.disableProperty().bind(busy);
            problem.managedProperty().bind(problem.textProperty().isNotEmpty());
            problem.visibleProperty().bind(problem.managedProperty());
            var buttons = new FlowPane(8, 6, save, cancel);
            if (services.preview() != null) {
                var preview = button("预览规则效果", "比较当前规则与草稿的消息分级", "text-button",
                        () -> preview(services));
                preview.disableProperty().bind(busy);
                buttons.getChildren().add(preview);
            }
            comparison.setId("rule-comparison");
            comparison.managedProperty().bind(comparison.textProperty().isNotEmpty());
            comparison.visibleProperty().bind(comparison.managedProperty());
            var actions = new VBox(6, problem, comparison, buttons);
            actions.getStyleClass().add("footer");
            preferences.setBottom(actions);
        } else {
            editor.setDisable(true);
            form.getChildren().add(paragraph("当前设置只读。", "muted"));
        }
        settings.setContent(form);
        var content = new VBox(16, paragraph("专注", "title"), total, countdown);
        content.getStyleClass().add("sources");
        countdown.setId("countdown");
        stop = button("结束专注", "提前结束本次专注", "change-status",
                () -> submit.accept(new WorkspaceCommand.Focus(0)));
        if (available.contains(FOCUS)) {
            for (int minutes : new int[] {15, 25, 45, 60}) {
                var begin = button(minutes + " 分钟", "开始 " + minutes + " 分钟专注", "theme",
                        () -> submit.accept(new WorkspaceCommand.Focus(minutes)));
                begin.disableProperty().bind(busy);
                start.getChildren().add(begin);
            }
            stop.disableProperty().bind(busy);
            stop.managedProperty().bind(stop.visibleProperty());
            start.managedProperty().bind(start.visibleProperty());
            content.getChildren().addAll(start, stop);
        } else {
            content.getChildren().add(paragraph("当前只显示专注记录。", "muted"));
        }
        var permission = new VBox(6, consent);
        permission.getStyleClass().add("action");
        if (available.contains(SETTINGS)) {
            permission.getChildren().add(button("管理统计权限", "打开设置查看统计范围和授权", "text-button", () -> {
                showSettings.run();
                settings.setVvalue(0);
                collect.requestFocus();
            }));
        }
        content.getChildren().addAll(permission, paragraph("今日应用时长", "section-title"),
                paragraph("按今日已记录时长排序，条形长度相对于用时最长的应用。无法读取的时段不计入。", "muted"),
                applications);
        focus.setContent(content);
    }

    ScrollPane focus() { return focus; }
    BorderPane settings() {
        if (delegation != null) delegation.tick();
        return preferences;
    }

    void update(WorkspaceSnapshot data, ZonedDateTime now) {
        boolean changed = !data.settings().equals(latest);
        latest = data.settings();
        if (changed) clearPreview();
        if (!dirty && changed) {
            load();
        } else if (!latest.equals(base)) {
            problem.setText("本地设置已变化。已保留草稿，请放弃修改并核对最新设置。");
        }
        if (changed || !data.focus().equals(stats)) {
            stats = data.focus();
            total.setText("今日累计专注    " + length(stats.today()));
            applications.getChildren().clear();
            var durations = stats.applications();
            if (durations.isEmpty()) {
                applications.getChildren().add(paragraph("尚无应用时长记录。统计不可用或未开启时，仍可正常专注。", "muted"));
            }
            var max = durations.values().stream().max(Duration::compareTo).orElse(Duration.ZERO);
            durations.entrySet().stream().sorted(Map.Entry.<String, Duration>comparingByValue().reversed()
                    .thenComparing(Map.Entry.comparingByKey())).forEach(entry -> {
                var bar = new ProgressBar((double) entry.getValue().getSeconds() / Math.max(1, max.getSeconds()));
                bar.setMaxWidth(Double.MAX_VALUE);
                bar.setAccessibleText(entry.getKey() + "，" + length(entry.getValue()));
                applications.getChildren().addAll(paragraph(entry.getKey() + "    " + length(entry.getValue()), "body"), bar);
            });
        }
        tick(now);
    }

    private static String length(Duration duration) {
        return (duration.toHours() > 0 ? duration.toHours() + " 小时 " : "")
                + duration.toMinutesPart() + " 分钟 " + duration.toSecondsPart() + " 秒";
    }

    static String remaining(Optional<Instant> end, Instant now) {
        if (end.isEmpty()) {
            return "准备开始";
        }
        var duration = Duration.between(now, end.orElseThrow());
        if (duration.isNegative() || duration.isZero()) {
            return "本轮已结束";
        }
        long seconds = duration.toSeconds() + (duration.getNano() == 0 ? 0 : 1);
        return "%02d:%02d".formatted(seconds / 60, seconds % 60);
    }

    void tick(ZonedDateTime now) {
        if (delegation != null) delegation.tick();
        if (stats == null) {
            return;
        }
        countdown.setText(remaining(stats.until(), now.toInstant()));
        boolean active = stats.until().filter(end -> end.isAfter(now.toInstant())).isPresent();
        consent.setText(!latest.collectUsage() ? "应用统计已关闭。开启前请先查看采集范围。"
                : active ? "已允许在专注期间统计前台应用时长。无法读取时自动跳过。"
                : "已允许应用统计。当前未在专注，不采样。");
        start.setVisible(!active);
        stop.setVisible(active);
    }

    void focusSettings() {
        settings.requestFocus();
    }

    private void load() {
        clearPreview();
        enabled.setSelected(latest.remindersEnabled());
        hide.setSelected(latest.hideTitles());
        tray.setSelected(latest.closeToTray());
        urgentPrivate.setSelected(latest.urgentPrivate());
        urgentMention.setSelected(latest.urgentMention());
        urgentImportant.setSelected(latest.urgentImportant());
        collect.setSelected(latest.collectUsage());
        keywords.setText(String.join("\n", latest.urgentKeywords()));
        muted.setText(String.join("\n", latest.mutedKeywords()));
        snooze.setText(Integer.toString(latest.snoozeMinutes()));
        problem.setText("");
        base = latest;
        dirty = false;
    }

    private WorkspaceSettings draft() {
        return new WorkspaceSettings(enabled.isSelected(), hide.isSelected(), tray.isSelected(),
                Integer.parseInt(snooze.getText().strip()), keywords.getText().lines().toList(),
                muted.getText().lines().toList(), urgentPrivate.isSelected(), urgentMention.isSelected(),
                urgentImportant.isSelected(), collect.isSelected());
    }

    private void edited() {
        dirty = true;
        clearPreview();
    }

    private void clearPreview() {
        draftRevision++;
        comparison.setText("");
    }

    private void preview(WorkspaceServices services) {
        var value = validatedDraft();
        if (value == null) return;
        clearPreview();
        long expected = draftRevision;
        services.runner().query(() -> services.preview().apply(value), result -> {
            if (expected != draftRevision || !latest.equals(base)) return;
            if (result == null) {
                problem.setText("无法预览，请稍后重试。草稿已保留。");
            } else if (result.messages() == 0) {
                comparison.setText("暂时没有可供比较的本地消息。");
            } else {
                comparison.setText("预览时共 " + result.messages() + " 条本地消息，"
                        + result.changed() + " 条分级变化。仅比较规则，不发送提醒。\n"
                        + "紧急 " + result.urgentBefore() + " → " + result.urgentAfter()
                        + "    简报 " + result.briefingBefore() + " → " + result.briefingAfter()
                        + "    静默 " + result.silentBefore() + " → " + result.silentAfter());
            }
        });
    }

    private void save() {
        var value = validatedDraft();
        if (value != null) submit.accept(new WorkspaceCommand.Settings(value));
    }

    private WorkspaceSettings validatedDraft() {
        if (!base.equals(latest)) {
            problem.setText("本地设置已变化，请先放弃修改并核对。");
            return null;
        }
        try {
            var settings = draft();
            if (invalidKeywords(settings.urgentKeywords()) || invalidKeywords(settings.mutedKeywords())) {
                problem.setText("每类最多保存 200 条关键词，每条最多 128 个字符。");
                return null;
            }
            problem.setText("");
            return settings;
        } catch (IllegalArgumentException invalid) {
            problem.setText("请输入 1 至 1440 之间的整数分钟数。");
            snooze.requestFocus();
            return null;
        }
    }

    private static boolean invalidKeywords(java.util.List<String> words) {
        return words.size() > 200 || words.stream().anyMatch(word -> word.length() > 128);
    }

    void saved(WorkspaceSettings value) {
        if (!latest.equals(value)) {
            problem.setText("当前设置与保存内容不同，请核对最新设置。");
            return;
        }
        base = latest;
        problem.setText("");
        try {
            if (draft().equals(value)) {
                load();
            }
        } catch (IllegalArgumentException editing) {
            // 保存过程中又开始输入，保留尚未完成的草稿。
        }
    }
}
