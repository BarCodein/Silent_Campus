package org.quietcampus.desktop;

import javafx.beans.property.BooleanProperty;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import org.quietcampus.desktop.WorkspaceHost.Delegation;
import org.quietcampus.desktop.WorkspaceHost.Delegation.Mode;
import org.quietcampus.desktop.WorkspaceHost.Delegation.Summary;

import java.time.Clock;
import java.util.function.BiConsumer;

import static org.quietcampus.desktop.Controls.*;

/** Only the offline workspace exposes this card. No platform or model credentials are needed. */
final class PracticeDelegationPanel extends VBox {
    private final Delegation api;
    private final WorkspaceServices.Runner runner;
    private final Clock clock;
    private final BiConsumer<String, Boolean> feedback;
    private final VBox rows = new VBox(10);
    private final FlowPane actions = new FlowPane(8, 6);
    private Summary latest;

    PracticeDelegationPanel(Delegation api, WorkspaceServices.Runner runner, BooleanProperty busy,
                            Clock clock, BiConsumer<String, Boolean> feedback) {
        super(10);
        this.api = api;
        this.runner = runner;
        this.clock = clock;
        this.feedback = feedback;
        setId("practice-delegation");
        getStyleClass().add("source-card");
        disableProperty().bind(busy);
        var load = button("查看自动处理名单", "查看或刷新离线样例的自动处理名单", "theme",
                () -> runner.query(api::inspect, result -> show(result, false)));
        load.setId("practice-allow-list");
        actions.getChildren().add(load);
        getChildren().addAll(paragraph("自动处理 · 离线演示", "section-title"),
                paragraph("仅使用虚构任务和模拟答案。加入后 1 小时内有效，可在演示前撤销。"
                        + "名单外的任务只提醒本人处理。不会联网或消耗模型额度。", "muted"), rows, actions);
    }

    void tick() {
        if (latest != null && latest.entries().stream().anyMatch(row ->
                row.mode() == Mode.ALLOWED && !row.until().orElseThrow().isAfter(clock.instant()))) {
            latest = null;
            rows.getChildren().setAll(paragraph("授权已到期，请刷新名单。", "muted"));
            actions.getChildren().removeIf(node -> "practice-run".equals(node.getId()));
        }
    }

    private void show(Summary result, boolean ran) {
        if (result == null) {
            feedback.accept("无法核对离线结果，请刷新名单。", true);
            latest = null;
            rows.getChildren().clear();
            actions.getChildren().removeIf(node -> "practice-run".equals(node.getId()));
            return;
        }
        latest = result;
        rows.getChildren().clear();
        for (var entry : result.entries()) {
            var row = new FlowPane(12, 6);
            var state = switch (entry.mode()) {
                case MANUAL -> entry.configurable() ? "本人处理" : "仅提醒本人";
                case ALLOWED -> "自动处理至 " + TimeLabels.full(entry.until().orElseThrow(), clock.getZone());
                case EXPIRED -> "授权已到期 · 本人处理";
                case COMPLETED -> "模拟完成 · 已核验";
                case CHECK -> "请核对结果 · 不会重发";
            };
            String title = entry.item().key().localId().equals("manual")
                    ? entry.item().title() + "（同名对照）" : entry.item().title();
            row.getChildren().addAll(paragraph(title, "body"), paragraph(state, "muted"));
            if (entry.configurable()) {
                boolean allow = entry.mode() != Mode.ALLOWED;
                String caption = allow ? "加入名单" : "撤销授权";
                var edit = button(caption, entry.item().title() + " · " + caption, "theme",
                        () -> runner.query(() -> api.change(entry, allow), updated -> show(updated, false)));
                edit.setId("practice-toggle-" + entry.item().key().localId());
                row.getChildren().add(edit);
            }
            rows.getChildren().add(row);
        }
        if (ran) {
            long manual = result.entries().stream().filter(row ->
                    row.mode() == Mode.MANUAL || row.mode() == Mode.EXPIRED).count();
            String note = "本次新增完成 " + result.newReports() + " 项 · 需本人处理 " + manual + " 项";
            var receipt = paragraph(note, "accent-text");
            receipt.setId("practice-report");
            rows.getChildren().add(receipt);
        }
        if (actions.getChildren().size() == 1) {
            var run = button("运行一次演示", "按当前名单处理离线样例并核对模拟回执", "change-status",
                    () -> runner.query(api::simulate, updated -> show(updated, true)));
            run.setId("practice-run");
            actions.getChildren().add(run);
        }
        tick();
    }
}
