package org.quietcampus.app;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.quietcampus.desktop.WorkspaceCommand;
import org.quietcampus.desktop.WorkspaceWindow;
import org.quietcampus.domain.ItemKey;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.quietcampus.app.ImEvent.*;

/** Offline only. Never consumes output from a real user's selection. */
public final class ScopeReplay implements PersonalReminders.Sink {
    private final List<ItemKey> alerts = new ArrayList<>();
    private String reminder;
    private WorkspaceWindow.Handle handle;

    @Override public void task(String id, UUID task) { throw new AssertionError("Unexpected task"); }
    @Override public void message(String id, ItemKey key) {
        alerts.add(key);
        reminder = id;
        if (handle != null) handle.notifyUrgent(id, key);
    }

    public static void main(String[] args) throws Exception {
        boolean restart = args[0].equals("restart");
        boolean lane = List.of(args).contains("lane-d");
        boolean window = List.of(args).contains("window");
        var plan = lane ? SignalPlan.load(Path.of("target-round9/D")) : SignalPlan.synthetic();
        if (lane && !restart) {
            System.out.println("SCOPE_NEGATIVES_OK count=" + SignalPlan.checkNegatives(Path.of("target-round9/D/negative")));
        }
        if (window && !lane) plan = probePlan(Path.of(args[args.length - 1]));
        if (!lane && !restart) ScopeTests.run();
        var count = 0;
        var channels = plan.stream().map(row -> row.event().channel()).distinct().toList();
        if (window) {
            Platform.startup(() -> {});
            Platform.setImplicitExit(false);
        }
        try {
            for (var channel : channels) {
                var subset = plan.stream().filter(row -> row.event().channel() == channel).toList();
                count += new ScopeReplay().verify(subset, channel, window, restart);
            }
        } finally {
            if (window) Platform.exit();
        }
        if (restart ? count != 0 : count == 0) throw new AssertionError("Unexpected total");
        System.out.printf("SCOPE_REPLAY_OK phase=%s rows=%d receipts=%d window=%s laneD=%s%n",
                args[0], plan.size(), count, window, lane);
    }

    // A closed synthetic source with a known test id. Only its observed transitions
    // can produce these rows. A user's counter has no identity and no such route.
    private static List<SignalPlan> probePlan(Path executable) throws Exception {
        var collected = new ArrayList<SignalPlan>();
        for (App app : App.values()) {
            var p = new ProcessBuilder(executable.toString(), "fixture")
                    .redirectError(ProcessBuilder.Redirect.INHERIT).start();
            try {
                if (!p.waitFor(15, TimeUnit.SECONDS) || p.exitValue() != 0)
                    throw new AssertionError("Synthetic probe failed");
                var trace = p.inputReader(StandardCharsets.US_ASCII).lines().toList();
                if (!trace.equals(List.of("BASELINE", "APPEND", "RELEASED")))
                    throw new AssertionError("Synthetic append not observed");
                Kind kind = app == App.QQ ? Kind.GROUP : Kind.DIRECT;
                for (String signal : trace) {
                    var event = switch (signal) {
                        case "BASELINE" -> new ImEvent(app, Channel.UIA, 1, 1, Event.BASELINE, "", Kind.UNKNOWN, 0);
                        case "APPEND" -> new ImEvent(app, Channel.UIA, 1, 2, Event.ARRIVE, "e1", kind, 0);
                        case "RELEASED" -> new ImEvent(app, Channel.UIA, 1, 3, Event.CLOSE, "", Kind.UNKNOWN, 0);
                        default -> throw new AssertionError("Unknown control transition");
                    };
                    collected.add(new SignalPlan(event, event.event() == Event.ARRIVE));
                    if (event.event() == Event.ARRIVE) collected.add(new SignalPlan(event, false));
                }
                collected.add(new SignalPlan(new ImEvent(app, Channel.UIA, 1, 4, Event.ARRIVE, "e2", kind, 0), false));
            } finally {
                if (p.isAlive()) p.destroyForcibly();
            }
        }
        return List.copyOf(collected);
    }

    private int verify(List<SignalPlan> plan, Channel channel, boolean ui, boolean restart) throws Exception {
        Clock clock = Clock.offset(Clock.systemUTC(), restart ? Duration.ofHours(1) : Duration.ZERO);
        var scratch = Files.createDirectories(Path.of(System.getProperty("java.io.tmpdir"), channel.name()));
        try (var host = new ImPreview(scratch, clock, channel)) {
            if (ui) {
                handle = WorkspaceWindow.open(host.snapshot(), clock, host);
                handle.markOffline();
                handle.ready().toCompletableFuture().get(20, TimeUnit.SECONDS);
            }
            try {
                int row = 0;
                for (var expected : plan) {
                    row++;
                    int before = alerts.size();
                    var input = expected.event();
                    var outcome = host.receive(input);
                    if (expected.alert() != (outcome == ImGate.Result.ALERT))
                        throw new AssertionError("Classification row " + row + " " + outcome);
                    var snapshot = host.snapshot();
                    if (ui) handle.publish(snapshot);
                    host.deliver(this);
                    boolean show = expected.alert() && !restart;
                    if (alerts.size() != before + (show ? 1 : 0)) throw new AssertionError("Delivery row " + row);
                    if (!show) continue;
                    if (!alerts.getLast().equals(ImPreview.key(input))) throw new AssertionError("Wrong destination");
                    if (ui) {
                        await(() -> confirm());
                        await(() -> host.receipts() == before + 1 && dialog() == null);
                    } else {
                        host.execute(new WorkspaceCommand.Reminder(reminder, Optional.empty()))
                                .toCompletableFuture().join();
                    }
                    host.deliver(this);
                    if (host.receipts() != before + 1 || alerts.size() != before + 1)
                        throw new AssertionError("Duplicate receipt");
                }
                return host.receipts();
            } finally {
                if (ui) {
                    handle.close();
                    handle.closed().toCompletableFuture().get(10, TimeUnit.SECONDS);
                }
            }
        }
    }

    private static Stage dialog() {
        return Window.getWindows().stream().filter(Window::isShowing)
                .filter(w -> w instanceof Stage stage && "QuietCampus · 紧急提醒".equals(stage.getTitle()))
                .map(Stage.class::cast).findFirst().orElse(null);
    }

    private static boolean confirm() {
        Stage dialog = dialog();
        if (dialog == null) return false;
        var root = dialog.getScene().getRoot();
        boolean generic = false;
        for (var node : root.lookupAll(".label")) {
            if (node instanceof Labeled label && label.getText() != null) {
                var text = label.getText();
                if (text.contains("离线测试") || text.contains("synthetic.") || text.contains("approved"))
                    throw new AssertionError("Leaked title or scope");
                generic |= text.equals("有紧急消息待查看");
            }
        }
        if (!generic) return false;
        for (var node : root.lookupAll(".button")) {
            if (node instanceof Button b && "确认已读".equals(b.getText()) && !b.isDisabled()) {
                b.fire();
                return true;
            }
        }
        return false;
    }

    private static void await(BooleanSupplier check) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        do {
            var task = new FutureTask<>(check::getAsBoolean);
            Platform.runLater(task);
            if (task.get(2, TimeUnit.SECONDS)) return;
            Thread.sleep(35);
        } while (System.nanoTime() < end);
        throw new AssertionError("Window timeout");
    }
}
