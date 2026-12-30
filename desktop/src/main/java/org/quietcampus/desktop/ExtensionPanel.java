package org.quietcampus.desktop;

import javafx.beans.property.BooleanProperty;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import org.quietcampus.core.ActionJournal.Status;

import java.nio.file.Path;
import java.time.Clock;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.quietcampus.desktop.Controls.*;
import static org.quietcampus.desktop.WorkspaceExtensions.*;

/** 只在启用示例的工作区出现。此处不读文件，不直接加载类，也不接触真实平台。 */
final class ExtensionPanel extends VBox {
    private final WorkspaceExtensions api;
    private final Function<Window, Path> chooser;
    private final WorkspaceServices.Runner runner;
    private final Clock clock;
    private final BiConsumer<String, Boolean> feedback;
    private final VBox body = new VBox(10);
    private final Map<String, UUID> sent = new HashMap<>();
    private Snapshot snapshot;
    private boolean opened;
    private boolean synced;
    private long page;

    ExtensionPanel(WorkspaceExtensions api, Function<Window, Path> chooser, WorkspaceServices.Runner runner,
                   BooleanProperty busy, Clock clock, BiConsumer<String, Boolean> feedback) {
        super(10);
        this.api = api;
        this.chooser = chooser;
        this.runner = runner;
        this.clock = clock;
        this.feedback = feedback;
        setId("extensions");
        getStyleClass().add("source-card");
        getChildren().addAll(paragraph("离线体验    ·    可信示例扩展", "section-title"),
                paragraph("加载将运行任意本机代码，仅选择已审阅的可信示例。", "warning-text"), body);
        body.disableProperty().bind(busy);
        display();
        sceneProperty().addListener((o, before, after) -> {
            if (after == null) {
                page++;
                display();
            }
        });
    }

    static Path chooseJar(Window owner) {
        var dialog = new FileChooser();
        dialog.setTitle("选择已审阅的可信示例");
        dialog.getExtensionFilters().add(new FileChooser.ExtensionFilter("示例 JAR", "*.jar", "*.JAR"));
        var selected = dialog.showOpenDialog(owner);
        return selected == null ? null : selected.toPath();
    }

    private Button action(String title, Runnable work) {
        var control = button(title, title, "theme");
        control.setOnAction(event -> {
            if (control.getScene() != null && !body.isDisabled()) {
                work.run();
            }
        });
        return control;
    }

    private void display() {
        if (!opened) {
            body.getChildren().setAll(paragraph("仅检查你选择的一个 JAR。核对文件和摘要后才能加载。每次启动需重新授权。", "muted"),
                    action("选择示例 JAR", this::choose));
            return;
        }
        var controls = new FlowPane(8, 6, action("读取扩展状态", () -> refresh(api::snapshot, "已读取扩展状态")));
        body.getChildren().setAll(controls);
        if (snapshot == null) {
            body.getChildren().add(paragraph("无法确认是否已加载。请读取状态或重启离线体验。", "warning-text"));
            return;
        }
        if (snapshot.providers().stream().anyMatch(Provider::input)) {
            controls.getChildren().add(action("同步示例", () -> refresh(api::sync, "示例同步完成", true)));
            if (!synced) {
                body.getChildren().add(paragraph("请先同步示例，核对输入记录后再准备模拟归档。", "muted"));
            }
        }
        if (snapshot.providers().isEmpty()) {
            body.getChildren().add(paragraph("当前没有可用的示例能力。", "muted"));
        }
        for (var provider : snapshot.providers()) {
            var row = new VBox(6, paragraph(provider.id() + "    ·    " + capability(provider), "section-title"));
            if (provider.input()) {
                row.getChildren().add(paragraph("已同步 " + provider.items() + " 条示例记录", "body"));
            }
            if (provider.output()) {
                output(row, provider);
            }
            body.getChildren().add(row);
        }
    }

    private static String capability(Provider provider) {
        return provider.input() ? provider.output() ? "输入与输出" : "仅输入" : "仅输出";
    }

    private void choose() {
        Path jar;
        try {
            jar = chooser.apply(getScene().getWindow());
        } catch (RuntimeException failure) {
            feedback.accept("无法选择示例文件。", true);
            return;
        }
        if (jar == null) {
            return;
        }
        if (!jar.isAbsolute() || jar.getFileName() == null
                || !jar.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
            feedback.accept("请选择单个 JAR 文件。", true);
            return;
        }
        long request = page;
        runner.query(() -> api.inspect(jar), review -> {
            if (request != page || review == null || !jar.getFileName().toString().equals(review.fileName())) {
                feedback.accept("未完成文件核对，请重新选择。", true);
                return;
            }
            feedback.accept("文件已检查，尚未加载。", false);
            body.getChildren().setAll(paragraph(review.fileName() + "    ·    " + review.bytes() + " 字节", "body"),
                    paragraph("SHA-256", "section-title"), paragraph(review.sha256(), "body"),
                    paragraph("请与可信发布者提供的完整摘要逐字核对。摘要相同不能保证代码安全。", "muted"));
            confirm("我已审阅代码并核对摘要，信任这个示例", "确认加载示例", () -> {
                opened = true;
                refresh(() -> api.openConfirmed(review), "示例已加载");
            });
        });
    }

    private void confirm(String description, String caption, Runnable run) {
        var consent = new CheckBox(description);
        consent.setWrapText(true);
        consent.setId("extension-consent");
        var submit = action(caption, () -> {
            if (consent.isSelected()) {
                consent.setSelected(false);
                run.run();
            }
        });
        submit.disableProperty().bind(consent.selectedProperty().not());
        body.getChildren().addAll(consent, new FlowPane(8, 6, submit, action("放弃并返回", this::display)));
        consent.requestFocus();
    }

    private void output(VBox row, Provider provider) {
        String id = provider.id();
        var prior = sent.get(id);
        var status = provider.status().orElse(null);
        boolean mismatched = prior != null && provider.operationId().filter(prior::equals).isEmpty();
        if (mismatched || status == Status.PENDING || status == Status.UNKNOWN
                || status == null && provider.operationId().isPresent()) {
            row.getChildren().addAll(paragraph("结果未确认，仅可只读核验，不会自动重发。", "warning-text"),
                    action("只读核验", () -> refresh(() -> api.reconcile(id), "已读取核验结果")));
        } else if (status == Status.CONFIRMED || status == Status.REJECTED) {
            row.getChildren().add(paragraph(status == Status.CONFIRMED ? "已确认模拟归档" : "模拟归档已被拒绝", "body"));
        } else if (synced) {
            if (status == Status.NOT_SENT) {
                row.getChildren().add(paragraph("已确认未发送，需重新授权。", "muted"));
            }
            var prepare = action("准备模拟归档", () -> prepare(id));
            prepare.setAccessibleText("为 " + id + " 准备模拟归档");
            row.getChildren().add(prepare);
        }
    }

    private void prepare(String id) {
        long request = page;
        runner.query(() -> api.prepare(id), plan -> {
            if (request != page || plan == null || !plan.pluginId().equals(id) || !"offline.archive".equals(plan.action())
                    || plan.operationId().equals(sent.get(id)) || !clock.instant().isBefore(plan.expiresAt())) {
                feedback.accept("未能取得有效的模拟归档方案，未执行。", true);
                return;
            }
            feedback.accept("请核对本次模拟归档，尚未执行。", false);
            body.getChildren().setAll(paragraph("模拟归档    ·    " + id, "section-title"),
                    paragraph("动作    " + plan.action(), "body"), paragraph("目标    " + plan.target(), "body"),
                    paragraph("操作号    " + plan.operationId(), "muted"),
                    paragraph("授权截止    " + plan.expiresAt().atZone(clock.getZone()).toOffsetDateTime(), "muted"));
            confirm("仅授权这一次模拟归档", "确认模拟归档", () -> {
                if (!clock.instant().isBefore(plan.expiresAt())) {
                    display();
                    feedback.accept("本次授权已过期，请重新准备。", true);
                    return;
                }
                sent.put(id, plan.operationId());
                refresh(() -> api.executeConfirmed(plan), "已读取执行结果");
            });
        });
    }

    private void refresh(Supplier<CompletionStage<Snapshot>> work, String success) {
        refresh(work, success, false);
    }

    private void refresh(Supplier<CompletionStage<Snapshot>> work, String success, boolean sync) {
        body.getChildren().setAll(paragraph("请稍候，正在读取示例状态…", "muted"));
        runner.query(work, value -> {
            if (value != null) {
                snapshot = value;
                synced |= sync;
                for (var provider : value.providers()) {
                    provider.operationId().ifPresent(operation -> sent.putIfAbsent(provider.id(), operation));
                }
            }
            display();
            feedback.accept(value == null ? "未能确认示例状态。请只读核验，操作不会自动重发。" : success, value == null);
        });
    }
}
