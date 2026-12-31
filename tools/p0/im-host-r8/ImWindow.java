package org.quietcampus.app;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.quietcampus.desktop.WorkspaceWindow;
import org.quietcampus.domain.ItemKey;

import java.nio.file.Path;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.quietcampus.app.ImEvent.*;
import static org.quietcampus.app.ImGateTest.item;

/** 只在本次 JavaFX 进程里查找自己创建的提醒，不读取桌面或使用真实操作系统通知。 */
public final class ImWindow {
    private final Clock clock = Clock.systemUTC();
    private final ImPreview host;
    private final WorkspaceWindow.Handle window;
    private ItemKey last;

    private ImWindow(Channel channel) {
        host = new ImPreview(Path.of(System.getProperty("java.io.tmpdir")), clock, channel);
        window = WorkspaceWindow.open(host.snapshot(), clock, host);
    }
    private final PersonalReminders.Sink sink = new PersonalReminders.Sink() {
        @Override public void task(String id, UUID task) { throw new AssertionError("Unexpected task"); }
        @Override public void message(String id, ItemKey key) {
            delivered++;
            last = key;
            window.notifyUrgent(id, key);
        }
    };
    private int delivered;

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException();
        var channel = switch (args[0]) {
            case "start", "reopen", "UIA" -> Channel.UIA;
            case "TOAST" -> Channel.TOAST;
            default -> throw new IllegalArgumentException();
        };
        var check = new ImWindow(channel);
        try {
            check.window.markOffline();
            check.window.ready().toCompletableFuture().get(20, TimeUnit.SECONDS);
            if (args[0].equals(channel.name())) check.replay(channel);
            else check.run(args[0].equals("reopen"));
        } finally {
            check.window.close();
            check.window.closed().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
        System.out.printf("IM_WINDOW_OK phase=%s delivered=%d acknowledged=%d realAccess=NOT_TESTED%n",
                args[0], check.delivered, check.host.receipts());
    }

    private void replay(Channel channel) throws Exception {
        var rows = ImEvent.batch(Path.of("target-round8/D/events.jsonl"));
        for (var input : rows) {
            if (input.channel() != channel) continue;
            int before = delivered;
            var outcome = host.receive(input);
            publish();
            if (outcome != ImGate.Result.ALERT) {
                if (delivered != before) throw new AssertionError("Suppressed signal reached UI");
                continue;
            }
            if (delivered != before + 1 || !ImPreview.key(input).equals(last)) {
                throw new AssertionError("Missing or misdirected alert");
            }
            until("private alert", () -> inspect(true));
            until("receipt", () -> host.receipts() == before + 1 && popup() == null);
        }
        if (delivered == 0) throw new AssertionError("No alert exercised");
    }

    private void run(boolean reopen) throws Exception {
        until("offline workspace", () -> Window.getWindows().stream().anyMatch(w -> w instanceof Stage s
                && s.getTitle().equals("QuietCampus · 离线体验")));
        for (App app : App.values()) {
            host.receive(item(app, 1, 1, Event.BASELINE, ""));
            host.receive(item(app, 1, 1, Event.UPDATE, "e9"));
            host.receive(item(app, 1, 2, Event.ARRIVE, "e9"));
            publish();
            int before = delivered;
            host.receive(item(app, 1, 3, Event.ARRIVE, "e1"));
            host.receive(item(app, 1, 4, Event.UPDATE, "e1"));
            host.receive(item(app, 1, 3, Event.ARRIVE, "e1"));
            publish();
            if (reopen) {
                if (delivered != before) throw new AssertionError("Acknowledged replay");
                host.receive(item(app, 2, 1, Event.BASELINE, ""));
                host.receive(item(app, 2, 1, Event.UPDATE, "e1"));
                host.receive(item(app, 2, 2, Event.ARRIVE, "e2"));
                publish();
            }
            if (delivered != before + 1) throw new AssertionError("Expected one dispatch");
            until("private alert", () -> inspect(true));
            until("acknowledgement", () -> host.receipts() == before + 1 && popup() == null);
        }
        if (delivered != 2 || host.receipts() != 2) throw new AssertionError("Unexpected delivery count");
        if (!reopen) {
            host.receive(item(App.QQ, 1, 5, Event.GAP, ""));
            host.receive(item(App.QQ, 1, 6, Event.ARRIVE, "e7"));
            publish();
            until("sources tab", () -> {
                for (var node : workspace().getScene().getRoot().lookupAll(".button")) {
                    if (node instanceof Button button && button.getText().equals("来源") && !button.isDisabled()) {
                        button.fire();
                        return true;
                    }
                }
                return false;
            });
            until("visible coverage gap", () -> popup() == null && warningVisible());
            host.receive(item(App.QQ, 1, 7, Event.BASELINE, ""));
            publish();
            until("baseline restored", () -> popup() == null && !warningVisible());
            if (delivered != 2) throw new AssertionError("Blind period incorrectly replayed");
        }
        if (reopen) {
            host.receive(item(App.WEIXIN, 2, 3, Event.ARRIVE, "e3"));
            publish();
            until("alert before revocation", () -> inspect(false));
            host.receive(item(App.WEIXIN, 2, 4, Event.REVOKE, ""));
            publish();
            until("revocation hides window", () -> popup() == null);
            host.receive(item(App.WEIXIN, 2, 5, Event.ARRIVE, "e4"));
            publish();
            if (delivered != 3 || host.receipts() != 2) throw new AssertionError("Late arrival");
        }
    }

    private static Stage workspace() {
        return Window.getWindows().stream().filter(w -> w instanceof Stage s
                && "QuietCampus · 离线体验".equals(s.getTitle())).map(Stage.class::cast).findFirst().orElseThrow();
    }

    private static boolean warningVisible() {
        return workspace().getScene().getRoot().lookupAll(".warning-text").stream()
                .anyMatch(node -> node instanceof Labeled label && label.isVisible()
                        && label.getText().contains("同步失败"));
    }

    private void publish() {
        window.publish(host.snapshot());
        host.deliver(sink);
    }

    private static Stage popup() {
        return Window.getWindows().stream().filter(Window::isShowing)
                .filter(w -> w instanceof Stage s && s.getTitle().equals("QuietCampus · 紧急提醒"))
                .map(Stage.class::cast).findFirst().orElse(null);
    }

    private static boolean inspect(boolean click) {
        Stage stage = popup();
        if (stage == null) return false;
        var root = stage.getScene().getRoot();
        boolean headline = false;
        for (var node : root.lookupAll(".label")) {
            if (!(node instanceof Labeled label)) continue;
            var text = label.getText();
            if (text == null) continue;
            if (text.contains("离线测试") || text.contains("synthetic.") || text.contains("approved")) {
                throw new AssertionError("Unexpected detail in reminder");
            }
            if (text.equals("有紧急消息待查看")) headline = true;
        }
        if (!headline) return false;
        if (!click) return true;
        for (var node : root.lookupAll(".button")) {
            if (node instanceof Button button && button.getText().equals("确认已读") && !button.isDisabled()) {
                button.fire();
                return true;
            }
        }
        return false;
    }

    private static void until(String label, BooleanSupplier test) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        do {
            var check = new FutureTask<>(test::getAsBoolean);
            Platform.runLater(check);
            if (check.get(3, TimeUnit.SECONDS)) return;
            Thread.sleep(30);
        } while (System.nanoTime() < end);
        throw new AssertionError("Timeout: " + label);
    }
}
