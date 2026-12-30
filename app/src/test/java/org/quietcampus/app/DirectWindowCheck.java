package org.quietcampus.app;

import javafx.application.Platform;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncScheduler;
import org.quietcampus.desktop.FocusStats;
import org.quietcampus.desktop.WorkspaceHost;
import org.quietcampus.desktop.WorkspaceSettings;
import org.quietcampus.desktop.WorkspaceSnapshot;
import org.quietcampus.desktop.WorkspaceWindow;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.dingtalk.DwsEvents;
import org.quietcampus.dingtalk.DwsHistoryReader;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.PrivateMessageStore;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.KeyGenerator;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Manual one-off acceptance, never run by Maven. Requires separate, current permission to receive
 * a new private test message from the one enrolled direct chat. No prior history or permanent writes.
 */
public final class DirectWindowCheck {
    static final SourceKey SOURCE = new SourceKey("dingtalk", "school", "temporary-direct");

    private DirectWindowCheck() {}

    static final class Gate implements HistoryReader, AutoCloseable {
        private static final SyncScheduler.Limits ONE_PAGE = new SyncScheduler.Limits(
                1, Duration.ofSeconds(95), 1, Duration.ofSeconds(1), Duration.ofSeconds(4));
        private static final Duration WINDOW = Duration.ofSeconds(130);
        private final HistoryReader reader;
        private final Clock clock;
        private PersonalSync sync;
        private Instant expires;
        private long end;
        private volatile Instant from;
        private volatile boolean exhausted;
        private volatile boolean closed;
        private volatile int reads;

        Gate(HistoryReader reader, Clock clock) {
            this.reader = reader;
            this.clock = clock;
        }

        PersonalSync connect(PrivateWorkspace db, DwsEvents events) {
            if (closed || sync != null) throw new IllegalStateException("Check already used");
            var start = clock.instant();
            expires = start.plus(WINDOW);
            end = System.nanoTime() + WINDOW.toNanos();
            sync = PersonalSync.messages(this, Set.of(SOURCE), db, clock, CampusPlugin.Origin.LIVE,
                    start, events, ONE_PAGE, this::canStart);
            return sync;
        }

        Instant arm() {
            if (sync == null || closed || from != null || expired()) throw new IllegalStateException("Inactive check");
            from = clock.instant().truncatedTo(ChronoUnit.SECONDS).plusSeconds(1);
            return from;
        }

        private boolean expired() {
            return System.nanoTime() - end >= 0 || !clock.instant().isBefore(expires);
        }

        private boolean canStart(SourceKey source) {
            var start = from;
            return SOURCE.equals(source) && !closed && !exhausted && start != null && !expired()
                    && clock.instant().truncatedTo(ChronoUnit.SECONDS).isAfter(start);
        }

        @Override public void close() {
            closed = true;
            if (sync != null) sync.cancel(SOURCE);
        }

        private void checkActive() throws InterruptedException {
            if (closed || expired()) {
                close();
                throw new InterruptedException("Direct check ended");
            }
        }

        @Override public boolean requiresLiveAccount() { return true; }

        @Override public Optional<String> bindingTag(SourceKey source) throws InputFailure {
            return reader.bindingTag(source);
        }

        @Override public Batch read(Query requested) throws InputFailure, InterruptedException {
            Instant start = from;
            // Admission already covers ordinary stop and duplicate signals. Cancellation may
            // still race a scheduled retry or an in-flight read returning after the deadline.
            if (!canStart(requested.source()) || requested.pageToken().isPresent()
                    || !requested.untilExclusive().isAfter(start) || requested.untilExclusive().isAfter(expires)) {
                close();
                throw new InterruptedException("Direct check ended");
            }
            var floor = requested.fromInclusive().isAfter(start) ? requested.fromInclusive() : start;
            reads++;
            Batch result;
            try {
                result = reader.read(new Query(SOURCE, floor, requested.untilExclusive(), Optional.empty()));
            } catch (InputFailure failure) {
                checkActive();
                if (failure.reason() != InputFailure.Reason.UNAVAILABLE) exhausted = true;
                throw failure;
            }
            checkActive();
            // Never follow a continuation, even when this page happens to be empty.
            if (!result.messages().isEmpty() || result.coverage() != Coverage.COMPLETE) exhausted = true;
            if (result.messages().size() > 1 || result.messages().stream().anyMatch(item ->
                    item.createdAt().isBefore(floor) || !item.createdAt().isBefore(requested.untilExclusive()))) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            return result;
        }
    }

    private static final class Display implements PersonalHost.Screen {
        private final WorkspaceWindow.Handle ui;
        private final AtomicInteger notices = new AtomicInteger();
        private volatile WorkspaceSnapshot last;
        private volatile boolean settled;

        Display(WorkspaceWindow.Handle ui) { this.ui = ui; }

        @Override public void publish(WorkspaceSnapshot data) {
            var items = data.items().stream().map(i -> new RawItem(i.key(), i.revision(), i.kind(),
                    "测试消息", "内容已隐藏", i.observedAt(), Optional.empty(), i.progress())).toList();
            var tasks = data.tasks().stream().map(t -> new Task(t.id(), "测试任务", t.dueAt(), t.status(),
                    t.urgency(), t.handler(), t.evidence())).toList();
            last = new WorkspaceSnapshot(data.revision(), items, tasks, data.states(), WorkspaceSettings.defaults(),
                    FocusStats.empty(), Map.of(), data.flags());
            ui.publish(last);
            settled = !data.activity().get(SOURCE).syncing();
        }

        @Override public void task(String id, UUID task) {
            notices.incrementAndGet();
            ui.notifyUrgent(id, task);
        }

        @Override public void message(String id, ItemKey key) {
            notices.incrementAndGet();
            ui.notifyUrgent(id, key);
        }

        boolean popup() throws Exception {
            var check = new FutureTask<>(() -> Window.getWindows().stream().anyMatch(w ->
                    w instanceof Stage stage && stage.isShowing() && "QuietCampus · 紧急提醒".equals(stage.getTitle())));
            Platform.runLater(check);
            return check.get(3, TimeUnit.SECONDS);
        }
    }

    public static void main(String[] args) {
        try {
            if (List.of(args).equals(List.of("--confirmed-direct-poll"))) {
                var account = PersonalVault.currentUser().load().orElseThrow().bindings().values().iterator().next();
                var in = new java.io.BufferedReader(new java.io.InputStreamReader(System.in, java.nio.charset.StandardCharsets.UTF_8));
                if (!(account.organizationId() + ":" + account.userId()).equals(in.readLine())) throw new IllegalArgumentException();
                check(new DwsBinding(account.organizationId(), account.userId(), DwsBinding.Kind.DIRECT,
                        "poll-only", in.readLine()), true);
                return;
            }
            if (!List.of(args).equals(List.of("--one-enrolled-direct"))) throw new IllegalArgumentException();
            var direct = PersonalVault.currentUser().load().orElseThrow().bindings().values().stream()
                    .filter(binding -> binding.kind() == DwsBinding.Kind.DIRECT).toList();
            if (direct.size() != 1) throw new IllegalStateException("Ambiguous scope");
            check(direct.getFirst(), false);
        } catch (Exception failure) {
            System.err.println("DIRECT_CHECK_STOP " + failure.getClass().getSimpleName());
            System.exit(2);
        }
    }

    private static void check(DwsBinding binding, boolean poll) throws Exception {
        var clock = Clock.systemDefaultZone();
        var targets = Map.of(SOURCE, binding);
        var executable = DwsLocation.executable();
        var gate = new Gate(poll ? DwsHistoryReader.oneDirectByConversation(executable, SOURCE, binding)
                : new DwsHistoryReader(executable, targets, 1), clock);
        var generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        var key = generator.generateKey();
        var root = Files.createTempDirectory("quietcampus-check-");
        var file = root.resolve("test.qc");
        try {
            var window = WorkspaceWindow.open(new WorkspaceSnapshot(0, List.of(), List.of(), Map.of()), clock,
                    new WorkspaceHost() {});
            try {
                window.ready().toCompletableFuture().get(20, TimeUnit.SECONDS);
                var screen = new Display(window);
                try (var db = new PrivateWorkspace(file, key);
                     var sync = gate.connect(db, poll ? null : new DwsEvents(executable, targets));
                     var host = new PersonalHost(db, root.resolve("state.db"), targets, clock, sync,
                             receive -> { throw new IllegalStateException("Unexpected sampling"); });
                     gate) {
                    host.attach(screen).toCompletableFuture().get(8, TimeUnit.SECONDS);
                    var readyLimit = System.nanoTime() + TimeUnit.SECONDS.toNanos(36);
                    while ((!poll && sync.state(SOURCE) != DwsEvents.State.LISTENING) || !screen.settled) {
                        if (System.nanoTime() >= readyLimit || window.closed().toCompletableFuture().isDone()) {
                            System.out.println("DIRECT_NOT_READY state=" + sync.state(SOURCE));
                            throw new IllegalStateException();
                        }
                        Thread.sleep(150);
                    }
                    gate.arm();
                    Thread.sleep(1050);
                    System.out.println("DIRECT_READY remainingSeconds=" + TimeUnit.NANOSECONDS.toSeconds(gate.end - System.nanoTime()));
                    System.out.flush();
                    boolean visible = false;
                    long next = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
                    while (!gate.expired() && !window.closed().toCompletableFuture().isDone()) {
                        if (poll && !gate.exhausted && screen.settled && System.nanoTime() >= next) {
                            host.execute(new org.quietcampus.desktop.WorkspaceCommand.Refresh()).toCompletableFuture().get(5, TimeUnit.SECONDS);
                            next = System.nanoTime() + TimeUnit.SECONDS.toNanos(9);
                        }
                        if (screen.notices.get() > 0 && screen.popup()) {
                            visible = true;
                            Thread.sleep(2500);
                            break;
                        }
                        if (gate.exhausted && screen.settled && screen.last.items().isEmpty()) {
                            var status = screen.last.states().get(SOURCE).status();
                            if (status == SourceState.Status.MORE || status == SourceState.Status.INVALID_DATA
                                    || status == SourceState.Status.LOGIN_REQUIRED) break;
                        }
                        Thread.sleep(150);
                    }
                    var data = screen.last;
                    boolean due = data.tasks().stream().anyMatch(t -> t.dueAt().isPresent());
                    System.out.println("DIRECT_RESULT state=" + data.states().get(SOURCE).status()
                            + " signals=" + sync.signals() + " reads=" + gate.reads + " items=" + data.items().size()
                            + " tasks=" + data.tasks().size() + " due=" + due + " notices=" + screen.notices.get()
                            + " popup=" + visible);
                    var status = data.states().get(SOURCE).status();
                    if (!visible || screen.notices.get() != 1 || data.items().size() != 1
                            || status != SourceState.Status.CURRENT && status != SourceState.Status.MORE) {
                        throw new IllegalStateException();
                    }
                }
            } finally {
                window.close();
                window.closed().toCompletableFuture().get(10, TimeUnit.SECONDS);
                Platform.exit();
            }
            try (var reopened = PrivateWorkspace.openExisting(file, key)) {
                var history = new PrivateMessageStore(reopened).history(SOURCE);
                if (history.items().size() != 1 || history.facts().size() != 1
                        || history.facts().values().iterator().next().sentAt().isBefore(gate.from)) {
                    throw new IllegalStateException("Missing timestamp");
                }
                System.out.println("DIRECT_REOPEN_OK time=true");
            }
        } finally {
            for (var child : List.of("test.qc", "test.qc.lock", "state.db", "state.db-journal", "state.db-wal", "state.db-shm")) {
                Files.deleteIfExists(root.resolve(child));
            }
            Files.delete(root);
            System.out.println("DIRECT_TEMP_CLEAN=true");
        }
    }
}
