package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.css.PseudoClass;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.quietcampus.desktop.Controls.*;

/** The outgoing Markdown and returned draft each require their own explicit confirmation. */
final class StudyModelDialog<T> {
    private static final long LIMIT = 10_000_000L;
    private final Stage window = new Stage();
    private final Label heading = paragraph("即将发送的 Markdown 全文", "section-title");
    private final Label cost = paragraph("", "accent-text");
    private final Label status = paragraph("", "muted");
    private final TextArea preview = textArea("preview", "即将发送给 DeepSeek 的 Markdown 全文");
    private final TextArea result = textArea("result", "模型生成的草稿，仅供核对");
    private final CheckBox consent = new CheckBox("我已核对全文，有权将这些内容发送给 DeepSeek 并同意本次计费");
    private final Button run = button("确认发送", "确认发送给 DeepSeek 一次", "change-status", this::send);
    private final Button adopt;
    private final Task<StudyAssistant.Result<T>> worker;
    private boolean ready;
    private T draft;

    static <T> void open(Window owner, String subject, StudyAssistant.Request<T> request,
                         Function<T, String> render, String acceptCaption, Consumer<T> accept) {
        if (!Platform.isFxApplicationThread()) throw new IllegalStateException("FX thread required");
        if (owner.isShowing()) {
            new StudyModelDialog<>(owner, subject, request, render, acceptCaption, accept).window.show();
        }
    }

    private StudyModelDialog(Window owner, String subject, StudyAssistant.Request<T> request,
                             Function<T, String> render, String acceptCaption, Consumer<T> accept) {
        window.initOwner(owner);
        window.initModality(Modality.WINDOW_MODAL);
        window.setTitle("QuietCampus · DeepSeek");
        worker = new Task<>() {
            @Override protected StudyAssistant.Result<T> call() throws Exception {
                return request.run();
            }
        };
        worker.setOnSucceeded(event -> {
            if (active()) showDraft(worker.getValue(), render);
        });
        worker.setOnFailed(event -> {
            if (active()) fail(worker.getException() instanceof StudyAssistant.Failure failure
                    ? failure.getMessage() : "未能确认结果，可能已计费。请核对用量，原草稿已保留。");
        });
        EventHandler<WindowEvent> close = event -> window.hide();
        owner.addEventHandler(WindowEvent.WINDOW_HIDING, close);
        window.setOnHiding(event -> {
            owner.removeEventHandler(WindowEvent.WINDOW_HIDING, close);
            ready = false;
            draft = null;
            worker.cancel(true);
        });

        cost.setId("study-model-cost");
        status.setId("study-model-status");
        consent.setId("study-model-consent");
        consent.setWrapText(true);
        consent.setMinWidth(0);
        consent.setMaxWidth(Double.MAX_VALUE);
        run.setId("study-model-run");
        run.disableProperty().bind(consent.selectedProperty().not().or(consent.disabledProperty()));
        adopt = button(acceptCaption, acceptCaption, "change-status", () -> adopt(accept));
        adopt.setId("study-model-accept");
        adopt.setDisable(true);
        var cancel = button("关闭", "关闭且不采用结果", "theme", window::hide);
        cancel.setId("study-model-cancel");
        cancel.setCancelButton(true);
        for (var node : List.of(consent, run, adopt, preview, result)) {
            node.managedProperty().bind(node.visibleProperty());
        }
        adopt.setVisible(false);
        result.setVisible(false);
        var actions = new FlowPane(8, 6, cancel, run, adopt);
        actions.setAlignment(Pos.CENTER_RIGHT);
        var body = new VBox(10, paragraph(subject, "heading"),
                paragraph("DeepSeek 官方服务 · deepseek-flash", "muted"), cost,
                heading, preview, result, status, consent, actions);
        body.setPadding(new Insets(18, 22, 18, 22));
        body.setMinWidth(0);
        var root = scroll("模型请求与草稿核对");
        root.setContent(body);
        root.setFitToHeight(true);
        root.setId("study-model-dialog");
        root.getStyleClass().add("study");
        var dark = PseudoClass.getPseudoClass("dark");
        root.pseudoClassStateChanged(dark, owner.getScene().getRoot().getPseudoClassStates().contains(dark));
        var bounds = Screen.getScreensForRectangle(owner.getX(), owner.getY(), owner.getWidth(), owner.getHeight())
                .stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        var scene = new Scene(root, Math.min(740, bounds.getWidth() * .92), Math.min(690, bounds.getHeight() * .86));
        scene.getStylesheets().addAll(owner.getScene().getStylesheets());
        window.setMinWidth(345);
        window.setMinHeight(360);
        window.setScene(scene);
        try {
            var info = request.preview();
            cost.setText("累计估算上限 " + yuan(info.usedMicroYuan()) + " / 10 元　　本次预留上限 "
                    + yuan(info.maximumMicroYuan()));
            if (!display(preview, info.markdown())) {
                fail("无法完整显示待发送内容，请返回检查文本。");
            } else if (info.maximumMicroYuan() > LIMIT - info.usedMicroYuan()) {
                fail("本次预留将超过 10 元累计预算，已停止请求。");
            } else {
                ready = true;
                status.setText("请先移除姓名、账号等个人信息及未获授权的资料。发送后关闭窗口无法撤回内容，仍可能计费。");
            }
        } catch (RuntimeException unavailable) {
            fail("无法读取本次预览，未发送内容。");
        }
    }

    private static TextArea textArea(String id, String name) {
        var area = new TextArea();
        area.setId("study-model-" + id);
        area.setAccessibleText(name);
        area.setEditable(false);
        area.setWrapText(true);
        area.setMinSize(0, 130);
        VBox.setVgrow(area, Priority.ALWAYS);
        return area;
    }

    private static String yuan(long microYuan) {
        return BigDecimal.valueOf(microYuan, 6).stripTrailingZeros().toPlainString() + " 元";
    }

    private static boolean display(TextArea area, String text) {
        // TextArea silently removes some control characters. Never approve an incomplete preview.
        if (text == null || text.isBlank()) return false;
        area.setText(text);
        return area.getText().equals(text.replace("\r\n", "\n"));
    }

    private boolean active() {
        return window.isShowing() && window.getOwner().isShowing();
    }

    private void send() {
        if (!active() || !ready || !consent.isSelected()) return;
        ready = false;
        consent.setDisable(true);
        status.setText("正在等待 DeepSeek 回复。关闭会中断等待，已发出的请求仍可能计费。");
        try {
            Thread.ofPlatform().daemon().name("study-model-request").start(worker);
        } catch (RuntimeException unavailable) {
            fail("无法启动本次请求，请关闭窗口并稍后再试。");
        }
    }

    private void showDraft(StudyAssistant.Result<T> response, Function<T, String> render) {
        try {
            cost.setText("本次估算上限 " + yuan(response.chargedMicroYuan()) + "　　累计估算上限 "
                    + yuan(response.usedMicroYuan()) + " / 10 元");
            if (!display(result, render.apply(response.draft()))) {
                fail("无法完整显示本次草稿，原草稿已保留。");
                return;
            }
        } catch (RuntimeException invalid) {
            fail("无法显示本次草稿，请核对用量。原草稿已保留。");
            return;
        }
        draft = response.draft();
        heading.setText("模型草稿 · 请核对");
        preview.setVisible(false);
        result.setVisible(true);
        consent.setVisible(false);
        run.setVisible(false);
        adopt.setVisible(true);
        adopt.setDisable(false);
        status.setText("模型可能出错，请逐项核实。采用后只更新本地草稿，不会提交到课程平台。");
        result.requestFocus();
    }

    private void adopt(Consumer<T> accept) {
        if (!active() || draft == null) return;
        var value = draft;
        draft = null;
        adopt.setDisable(true);
        try {
            accept.accept(value);
            window.hide();
        } catch (RuntimeException failure) {
            fail("未能确认草稿更新，请关闭窗口并核对本地内容。");
        }
    }

    private void fail(String message) {
        ready = false;
        consent.setDisable(true);
        status.getStyleClass().setAll("label", "warning-text");
        status.setText(message);
    }
}
