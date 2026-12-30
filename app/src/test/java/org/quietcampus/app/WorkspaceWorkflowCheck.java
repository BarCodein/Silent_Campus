package org.quietcampus.app;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.TextArea;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.stage.Window;
import org.quietcampus.domain.Task;
import org.quietcampus.desktop.SampleSelection;
import org.quietcampus.core.ActionJournal;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.spec.SecretKeySpec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Drives the production JavaFX controllers against two synthetic sources and a temporary sealed DB. */
public final class WorkspaceWorkflowCheck {
    private WorkspaceWorkflowCheck() {}

    public static void main(String[] args) throws Exception {
        var directory = Files.createTempDirectory("qc-acceptance-");
        var data = directory.resolve("test.qc");
        var key = new SecretKeySpec(new byte[32], "AES");
        var clock = Clock.systemDefaultZone();
        var db = new PrivateWorkspace(data, key);
        var sync = WorkspaceApplication.practice(db, clock, clock.instant().minusSeconds(60));
        var host = new PersonalHost(db, directory.resolve("state.db"), WorkspaceApplication.samples(), clock, sync,
                onApp -> { throw new AssertionError("Unexpected app monitoring"); });
        var sample = args.length == 1 ? Path.of(args[0]).toAbsolutePath() : null;
        var handle = sample == null ? host.open() : host.connect(SampleSelection.open(host, clock, sample));
        handle.markOffline();
        try {
            handle.ready().toCompletableFuture().get(20, TimeUnit.SECONDS);
            click("确认已读");
            receipt("已确认提醒，任务状态保持不变");
            click("任务");
            until("expected two extracted tasks", () -> {
                for (var window : Window.getWindows()) {
                    var node = window.getScene().lookup("#entries");
                    if (node instanceof ListView<?> list && list.getItems().size() == 2) {
                        list.getSelectionModel().selectFirst();
                        return true;
                    }
                }
                return false;
            });
            click("标记完成");
            receipt("本地任务状态已保存");
            click("新建任务");
            type("#manual-title", "图书馆还书");
            click("保存任务");
            receipt("已新建本地任务");
            click("收件箱");
            type(".text-field", "答疑地点");
            until("one matching notice", () -> {
                for (var window : Window.getWindows()) {
                    if (window.getScene().lookup("#entries") instanceof ListView<?> list
                            && list.getItems().size() == 1) {
                        list.getSelectionModel().selectFirst();
                        return true;
                    }
                }
                return false;
            });
            click("标为已读");
            receipt("已标为已读");
            click("创建跟进任务");
            type("#manual-title", "准备问题");
            click("保存任务");
            receipt("已关联跟进任务");
            click("编辑跟进任务");
            type("#manual-title", "准备答疑问题");
            click("保存任务");
            receipt("跟进任务已更新");
            click("专注");
            click("25 分钟");
            receipt("已开始 25 分钟专注");
            click("结束专注");
            receipt("本轮专注已结束");
            click("来源");
            click("来源设置");
            type("#source-name", "演示课程");
            click("保存来源设置");
            receipt("来源设置已保存");
            click("暂停同步");
            receipt("此来源已暂停同步");
            click("恢复同步");
            receipt("此来源已恢复同步");
            click("简报");
            click("设置");
            until("load draft", () -> {
                for (var window : Window.getWindows()) {
                    if (window.getScene().lookup("#urgent-keywords") instanceof TextArea keywords) {
                        keywords.setText("答疑地点");
                        return true;
                    }
                }
                return false;
            });
            click("预览规则效果");
            until("preview only", () -> Window.getWindows().stream()
                    .map(w -> w.getScene().lookup("#rule-comparison"))
                    .anyMatch(n -> n instanceof Label label && label.getText().contains("1 条分级变化")));
            click("放弃修改");
            if (sample != null) {
                click("选择示例 JAR");
                receipt("文件已检查，尚未加载。");
                if (Files.exists(directory.resolve("extensions"))) throw new AssertionError("Loaded before consent");
                consent("确认加载示例");
                receipt("示例已加载");
                click("同步示例");
                receipt("示例同步完成");
                click("准备模拟归档");
                receipt("请核对本次模拟归档，尚未执行。");
                consent("确认模拟归档");
                receipt("已读取执行结果");
                until("confirmed by plugin", () -> Window.getWindows().stream()
                        .flatMap(w -> w.getScene().getRoot().lookupAll(".label").stream())
                        .anyMatch(n -> n instanceof Label label && label.getText().equals("已确认模拟归档")));
            }
            click("退出");
        } finally {
            handle.close();
            handle.closed().toCompletableFuture().get(20, TimeUnit.SECONDS);
            Platform.exit();
        }
        if (sample != null) {
            try (var extensions = new PracticeExtensions(directory.resolve("extensions"), new WindowsProtection(), clock)) {
                var reviewed = extensions.inspect(sample).toCompletableFuture().join();
                var restored = extensions.openConfirmed(reviewed).toCompletableFuture().join();
                var completed = restored.providers().stream().filter(p ->
                        p.status().orElse(null) == ActionJournal.Status.CONFIRMED).toList();
                if (completed.size() != 1 || restored.providers().size() != 3) throw new AssertionError("Lost receipt");
                if (!extensions.prepare(completed.getFirst().id()).toCompletableFuture().isCompletedExceptionally()) {
                    throw new AssertionError("Repeated operation");
                }
            }
            System.out.println("EXTENSION_WINDOW_OK providers=3 approvals=2 confirmed=1 restart=true duplicateBlocked=true");
        }
        try (var reopened = new PrivateWorkspace(data, key)) {
            if (!WorkspacePreferences.load(reopened).urgentKeywords().isEmpty()) throw new AssertionError("Draft saved");
            var tasks = new TaskUpdates(reopened.tasks()).snapshot();
            int items = WorkspaceApplication.samples().keySet().stream().mapToInt(s -> reopened.inbox().items(s).size()).sum();
            if (items != 5 || tasks.size() != 4 || tasks.stream().noneMatch(t -> t.title().equals("图书馆还书"))
                    || tasks.stream().noneMatch(t -> t.title().equals("准备答疑问题") && t.evidence().size() == 1)
                    || tasks.stream().filter(t -> t.status() == Task.Status.COMPLETED).count() != 1) {
                throw new AssertionError("Restart changed state");
            }
            System.out.println("WORKSPACE_OK sources=2 items=5 tasks=4 manual=1 followUp=1 completed=1 read=true receipt=true focus=true labels=true pause=true restart=true preview=true");
        }
    }

    private static void consent(String action) throws Exception {
        until("confirm enabled only by consent", () -> {
            for (var window : Window.getWindows()) {
                if (window.getScene().lookup("#extension-consent") instanceof CheckBox consent && !consent.isDisabled()) {
                    if (consent.isSelected()) throw new AssertionError("Consent was pre-selected");
                    consent.fire();
                    return true;
                }
            }
            return false;
        });
        click(action);
    }

    private static void type(String selector, String value) throws Exception {
        until("field " + selector, () -> {
            for (var window : Window.getWindows()) {
                if (window.getScene().lookup(selector) instanceof TextField field && !field.isDisabled()) {
                    field.setText(value);
                    return true;
                }
            }
            return false;
        });
    }

    private static void click(String caption) throws Exception {
        until("button " + caption, () -> {
            for (var window : Window.getWindows()) {
                for (var node : window.getScene().getRoot().lookupAll(".button")) {
                    if (node instanceof Button button && caption.equals(button.getText())
                            && button.isVisible() && !button.isDisabled()) {
                        button.fire();
                        return true;
                    }
                }
            }
            return false;
        });
    }

    private static void receipt(String expected) throws Exception {
        until("receipt " + expected, () -> Window.getWindows().stream()
                .map(window -> window.getScene().lookup("#feedback"))
                .anyMatch(node -> node instanceof Label label && expected.equals(label.getText())));
    }

    private static void until(String step, Callable<Boolean> action) throws Exception {
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        do {
            var run = new FutureTask<>(action);
            Platform.runLater(run);
            if (run.get(5, TimeUnit.SECONDS)) return;
            Thread.sleep(70);
        } while (System.nanoTime() < limit);
        throw new AssertionError("Missing " + step);
    }
}
