package org.quietcampus.desktop;

import javafx.beans.property.BooleanProperty;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.nio.file.Path;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.quietcampus.desktop.Controls.*;

/** 仅在设置页由用户明确发起。路径只用于当次确认，最终排他创建由宿主负责。 */
final class WorkspaceBackup extends VBox {
    interface Operations {
        void inspect(Consumer<WorkspaceHealth> result);
        void export(Path destination, Consumer<Boolean> result);
    }

    private final Operations operations;
    private final Function<Window, Path> chooser;
    private final BiConsumer<String, Boolean> feedback;
    private final Label summary = paragraph("尚未检查。只显示上次成功检查的计数。", "muted");
    private final Label status = paragraph("", "body");
    private final Label destination = paragraph("", "body");
    private final VBox review = new VBox(8);
    private Path selected;
    private final Button cancel;

    WorkspaceBackup(Operations operations, Function<Window, Path> chooser, BooleanProperty busy,
                    BiConsumer<String, Boolean> feedback) {
        super(10);
        this.operations = operations;
        this.chooser = chooser;
        this.feedback = feedback;
        setId("workspace-backup");
        getStyleClass().add("source-card");
        var check = button("检查本地工作区", "检查本地工作区的密文大小和计数", "theme", this::inspect);
        var choose = button("导出密文备份", "选择新的本地文件，核对后导出密文备份", "theme", this::choose);
        var confirm = button("确认导出", "确认导出到所选新文件", "change-status", this::export);
        cancel = button("取消导出", "放弃所选位置", "text-button", () -> clear("已取消导出，未写入备份。"));
        var actions = new FlowPane(8, 6, check, choose);
        actions.disableProperty().bind(busy.or(review.visibleProperty()));
        review.setVisible(false);
        review.managedProperty().bind(review.visibleProperty());
        review.disableProperty().bind(busy);
        review.getChildren().addAll(paragraph("核对导出位置", "section-title"), destination,
                paragraph("只创建新文件。即使系统询问是否覆盖，也请改选未占用的文件名。", "muted"),
                new FlowPane(8, 6, confirm, cancel));
        status.managedProperty().bind(status.textProperty().isNotEmpty());
        status.visibleProperty().bind(status.managedProperty());
        getChildren().addAll(paragraph("本地工作区与备份", "section-title"), summary,
                paragraph("仅导出密文，不含密钥。丢失原绑定后无法解密。请保存在可信的本地位置。", "muted"),
                actions, review, status);
        sceneProperty().addListener((o, previous, next) -> {
            if (next == null && selected != null) {
                clear("");
            }
        });
    }

    static Path chooseFile(Window owner) {
        var dialog = new FileChooser();
        dialog.setTitle("导出密文备份 · 请选择新文件");
        dialog.setInitialFileName("QuietCampus.backup");
        var file = dialog.showSaveDialog(owner);
        return file == null ? null : file.toPath();
    }

    private void inspect() {
        status.setText("正在检查…");
        operations.inspect(value -> {
            if (value == null) {
                result("检查失败。请核对本地工作区后重试。", true);
                return;
            }
            summary.setText(String.format(Locale.ROOT, "上次检查    ·    密文 %,d 字节%n来源 %,d    ·    任务 %,d    ·    未决动作 %,d",
                    value.encryptedBytes(), value.sourceCount(), value.taskCount(), value.pendingActions()));
            result("本地工作区检查完成。", false);
        });
    }

    private void choose() {
        try {
            var chosen = chooser.apply(getScene().getWindow());
            if (chosen == null || getScene() == null) {
                clear("已取消导出，未写入备份。");
            } else if (!chosen.isAbsolute() || chosen.getFileName() == null) {
                clear("请选择本地新文件。");
            } else {
                selected = chosen;
                destination.setText(chosen.toString());
                status.setText("");
                review.setVisible(true);
                cancel.requestFocus();
            }
        } catch (RuntimeException unavailable) {
            clear("无法选择文件，请重试。");
        }
    }

    private void export() {
        if (selected == null) {
            return;
        }
        Path path = selected;
        clear("正在导出，请等待完成后再退出。");
        operations.export(path, ok -> result(ok ? "已导出密文备份，不含密钥。"
                : "未能确认导出。请检查写入权限并选择未占用的新文件。", !ok));
    }

    private void result(String message, boolean warning) {
        status.setText("");
        feedback.accept(message, warning);
    }

    private void clear(String message) {
        selected = null;
        destination.setText("");
        review.setVisible(false);
        status.setText(message);
    }
}
