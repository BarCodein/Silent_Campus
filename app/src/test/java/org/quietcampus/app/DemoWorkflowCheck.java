package org.quietcampus.app;

import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Window;
import org.quietcampus.core.TaskStore;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.SqliteInboxStore;
import org.quietcampus.storage.SqliteTaskRepository;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Called by task-smoke in two separate JVMs. Never operate on the user's demo workspace. */
public final class DemoWorkflowCheck {
    private static final String TITLE = "提交实验报告";
    private static final Path FILE = Path.of(".local/demo/inbox.db");

    private DemoWorkflowCheck() {}

    public static void main(String[] args) throws Exception {
        if (!Path.of("").toAbsolutePath().normalize().endsWith(Path.of("app/target-task-smoke/work"))
                || args.length != 1 || !("complete".equals(args[0]) || "reopen".equals(args[0]))) {
            throw new IllegalArgumentException("Use tools/dev.ps1 task-smoke");
        }
        boolean complete = "complete".equals(args[0]);
        Main.main(new String[]{"--demo"});
        try {
            var before = new SqliteInboxStore(FILE).items(Main.DEMO);
            var status = complete ? Task.Status.OPEN : Task.Status.COMPLETED;
            var target = complete ? Task.Status.COMPLETED : Task.Status.OPEN;
            var initial = report();
            require(initial.status() == status && before.size() == 3, "startup state");
            var window = fx(() -> Window.getWindows().getFirst());
            var root = fx(() -> window.getScene().getRoot());
            fx(() -> {
                button(root, "收件箱").fire();
                button(root, "本地任务").fire();
                var search = (TextField) root.lookup(".text-field");
                search.setText(TITLE);
                var list = (ListView<?>) root.lookup(".list-view");
                require(list.getItems().size() == 1, "expected one matching task");
                list.getSelectionModel().selectFirst();
                list.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                        false, false, false, false));
                root.applyCss();
                root.layout();
                var action = button(root, complete ? "标记完成" : "重新打开");
                require(!action.isDisabled(), "button disabled");
                action.fire();
                require(action.isDisabled(), "repeat click not blocked");
                return null;
            });
            String receipt = complete ? "本地已完成" : "已在本地重新打开";
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
            while (!fx(() -> root.lookupAll(".label").stream().filter(Label.class::isInstance)
                    .map(Label.class::cast).anyMatch(label -> label.isVisible() && label.getText() != null
                            && label.getText().startsWith(receipt) && label.getText().contains(TITLE)))) {
                require(System.nanoTime() < deadline, "missing task-specific confirmation");
                Thread.sleep(40);
            }
            var after = report();
            require(after.status() == target && initial.id().equals(after.id())
                    && initial.evidence().equals(after.evidence()) && initial.dueAt().equals(after.dueAt()),
                    "stored task mismatch");
            if (!complete) refreshIndependentEdit(root, after);
            var items = new SqliteInboxStore(FILE).items(Main.DEMO);
            require(before.equals(items) && items.stream().noneMatch(item -> item.progress() == RawItem.Progress.DONE),
                    "source record changed");
            System.out.println("TASK_WINDOW_OK action=" + args[0] + " sourceItems=" + items.size());
        } finally {
            Platform.exit();
        }
    }

    private static void refreshIndependentEdit(Parent root, Task task) throws Exception {
        var store = new SqliteTaskRepository(FILE);
        var source = new SqliteInboxStore(FILE);
        var checkpoint = source.state(Main.DEMO);
        var changed = new Task(task.id(), TITLE + " · 编辑后的标题", task.dueAt(), task.status(),
                task.urgency(), task.handler(), task.evidence());
        long version = store.find(task.id()).orElseThrow().version();
        store.save(changed, version);
        fx(() -> {
            var refresh = button(root, "刷新本地任务");
            require(!refresh.isDisabled(), "unexpected pending activity");
            refresh.fire();
            return null;
        });
        waitForTitle(root, changed.title());
        store.save(task, version + 1);
        fx(() -> {
            root.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F5,
                    false, false, false, false));
            return null;
        });
        waitForTitle(root, TITLE);
        require(checkpoint.equals(source.state(Main.DEMO)), "local reload changed source progress");
        require(task.equals(report()), "original task not restored");
        System.out.println("TASK_RELOAD_OK button=true keyboard=true preservedSearch=true");
    }

    private static void waitForTitle(Parent root, String expected) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!fx(() -> {
            var search = (TextField) root.lookup(".text-field");
            var list = (ListView<?>) root.lookup(".list-view");
            var detail = (Label) root.lookup("#detail-title");
            return TITLE.equals(search.getText()) && list.getItems().size() == 1
                    && list.getSelectionModel().getSelectedIndex() == 0
                    && detail != null && expected.equals(detail.getText());
        })) {
            require(System.nanoTime() < deadline, "local refresh did not preserve filtered selection and title");
            Thread.sleep(40);
        }
    }

    private static Task report() {
        var tasks = new SqliteTaskRepository(FILE)
                .page(TaskStore.Query.all(), Optional.empty(), 10);
        require(tasks.entries().size() == 2, "wrong task count");
        return tasks.entries().stream().map(entry -> entry.task())
                .filter(task -> TITLE.equals(task.title())).findFirst().orElseThrow();
    }

    private static Button button(Parent root, String label) {
        return root.lookupAll(".button").stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(button -> button.isVisible() && button.getText() != null
                        && button.getText().startsWith(label)).findFirst()
                .orElseThrow(() -> new AssertionError("missing control: " + label));
    }

    private static void require(boolean ok, String stage) {
        if (!ok) throw new AssertionError(stage);
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var future = new FutureTask<>(action);
        Platform.runLater(future);
        return future.get(8, TimeUnit.SECONDS);
    }
}
