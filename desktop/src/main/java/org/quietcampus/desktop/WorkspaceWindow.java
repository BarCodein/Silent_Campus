package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** 正式工作区。启动 JavaFX 或复用已运行的工具包，无需由调用方切换线程。 */
public final class WorkspaceWindow {
    private WorkspaceWindow() {}

    public static Handle open(WorkspaceSnapshot initial, Clock clock, WorkspaceHost host) {
        return open(initial, clock, host, new WorkspaceTray.SystemIcon());
    }

    static Handle open(WorkspaceSnapshot initial, Clock clock, WorkspaceHost host, WorkspaceTray tray) {
        return open(initial, clock, host, tray, WorkspaceBackup::chooseFile);
    }

    static Handle open(WorkspaceSnapshot initial, Clock clock, WorkspaceHost host, WorkspaceTray tray,
                       Function<Window, Path> chooser) {
        return open(initial, clock, host, tray, chooser, ExtensionPanel::chooseJar);
    }

    static Handle open(WorkspaceSnapshot initial, Clock clock, WorkspaceHost host, WorkspaceTray tray,
                       Function<Window, Path> chooser, Function<Window, Path> jarChooser) {
        return open(initial, clock, host, tray, chooser, jarChooser, StudyWindow::chooseFolder);
    }

    static Handle open(WorkspaceSnapshot initial, Clock clock, WorkspaceHost host, WorkspaceTray tray,
                       Function<Window, Path> chooser, Function<Window, Path> jarChooser,
                       Function<Window, Path> studyFolder) {
        var handle = new Handle(Objects.requireNonNull(host));
        Objects.requireNonNull(initial);
        Objects.requireNonNull(clock);
        handle.worker.execute(() -> {
            try {
                var capabilities = Set.copyOf(host.capabilities());
                boolean manual = host.supportsManualTasks();
                var services = new WorkspaceServices(host.supportsWorkspaceHealth() ? handle.backup() : null, chooser,
                        host.extensions(), jarChooser, host.supportsRulePreview() ? host::previewRules : null,
                        handle::query, host.study(), studyFolder, host.courses(), host.chats(), host.delegation());
                var inbox = new InboxActions.Access(host.supportsInboxActions(), host.supportsFollowUp(),
                        host.supportsFollowUpEditing());
                var agenda = prepare(initial);
                startFx(() -> handle.start(initial, agenda, clock, capabilities, manual, inbox, tray, services));
                // 发布与提醒在同一队列按调用顺序交给 JavaFX，包括 open 返回后立即收到的消息。
                handle.ready.join();
            } catch (RuntimeException | LinkageError failure) {
                if (!handle.ready.isDone()) {
                    handle.failedStart();
                }
            }
        });
        return handle;
    }

    private static Agenda prepare(WorkspaceSnapshot data) {
        return new Agenda(data);
    }

    static synchronized void startFx(Runnable action) {
        try {
            Platform.runLater(action);
        } catch (IllegalStateException notStarted) {
            Platform.startup(action);
        }
    }

    public static final class Handle implements AutoCloseable {
        private final WorkspaceHost host;
        private final ExecutorService worker = Executors.newSingleThreadExecutor(
                Thread.ofPlatform().name("workspace-host").factory());
        private final CompletableFuture<Void> ready = new CompletableFuture<>();
        private final CompletableFuture<Void> closed = new CompletableFuture<>();
        private final AtomicBoolean ending = new AtomicBoolean();
        private WorkspaceView view;
        private UrgentNotices notices;
        private Stage window;
        private WorkspaceTray tray;
        private boolean requestedTray;
        private boolean installed;
        private boolean hiddenInTray;
        private long trayGeneration;
        private boolean busy;
        private volatile boolean offline;
        private long revision;

        private Handle(WorkspaceHost host) {
            this.host = host;
        }

        public CompletionStage<Void> ready() { return ready.minimalCompletionStage(); }
        public CompletionStage<Void> closed() { return closed.minimalCompletionStage(); }

        /** 独立离线入口可在 open 返回后立即标注合成工作区。该标识不会切换数据或授予权限。 */
        public void exerciseResult(WorkspaceCourses.Exercise status) {
            onFx(() -> {
                if (!ending.get()) view.exerciseResult(status);
            });
        }

        public void markOffline() {
            offline = true;
            if (Platform.isFxApplicationThread() && ready.isDone() && !ending.get()) {
                displayOffline();
            } else {
                onFx(this::displayOffline);
            }
        }

        private void displayOffline() {
            window.setTitle("QuietCampus · 离线体验");
            view.markOffline();
        }

        private void start(WorkspaceSnapshot data, Agenda agenda, Clock clock, Set<WorkspaceCommand.Kind> capabilities,
                           boolean manual, InboxActions.Access inbox, WorkspaceTray tray, WorkspaceServices services) {
            try {
                this.tray = tray;
                window = new Stage();
                view = new WorkspaceView(clock, capabilities, this::submit, this::pause, this::close, manual, inbox,
                        (operation, receipt) -> run(() -> operation.apply(host), receipt), services);
                notices = new UrgentNotices(clock, capabilities.contains(WorkspaceCommand.Kind.REMINDER),
                        this::submit, task -> {
                            restore();
                            view.showTask(task);
                        }, key -> {
                            restore();
                            view.showRecord(key);
                        }, view::noticeCount, view::mark);
                view.onNotices(notices::show);
                window.setTitle("QuietCampus");
                window.setScene(view.scene());
                window.setMinWidth(390);
                window.setMinHeight(470);
                window.iconifiedProperty().addListener((property, old, minimized) -> {
                    if (minimized && installed) onFx(() -> {
                        if (window.isIconified() && installed) hideInTray();
                    });
                });
                window.setOnCloseRequest(event -> {
                    event.consume();
                    if (installed) hideInTray();
                    else dispose();
                });
                window.setOnHidden(event -> {
                    if (!hiddenInTray) {
                        dispose();
                    }
                });
                apply(data, agenda);
                if (offline) {
                    displayOffline();
                }
                window.show();
                ready.complete(null);
            } catch (RuntimeException | LinkageError failure) {
                failedStart();
            }
        }

        private void failedStart() {
            ready.completeExceptionally(new IllegalStateException("Workspace startup failed"));
            dispose();
        }

        private void apply(WorkspaceSnapshot data, Agenda agenda) {
            revision = data.revision();
            view.render(data, agenda);
            notices.update(data);
            boolean enabled = data.settings().closeToTray();
            if (enabled == requestedTray) {
                return;
            }
            requestedTray = enabled;
            long generation = ++trayGeneration;
            installed = false;
            if (!enabled) {
                if (hiddenInTray) {
                    show();
                }
                tray.remove();
                view.trayStatus("关闭窗口将退出");
                return;
            }
            view.trayStatus("正在连接托盘，当前关闭将退出");
            try {
                tray.install(this::restore, this::close).whenComplete((ok, error) -> onFx(() -> {
                    if (generation == trayGeneration) {
                        installed = error == null && Boolean.TRUE.equals(ok);
                        view.trayStatus(installed ? "最小化或关闭后留在托盘，右键可退出" : "托盘不可用，关闭窗口将退出");
                    }
                }));
            } catch (RuntimeException | LinkageError | java.awt.AWTError unavailable) {
                view.trayStatus("托盘不可用，关闭窗口将退出");
            }
        }

        private void onFx(Runnable action) {
            ready.thenRun(() -> {
                if (!ending.get()) {
                    Platform.runLater(() -> {
                        if (!ending.get()) {
                            action.run();
                        }
                    });
                }
            });
        }

        private void background(Runnable action) {
            if (!ending.get()) {
                try {
                    worker.execute(action);
                } catch (RejectedExecutionException shutdown) {
                    if (!ending.get()) {
                        throw shutdown;
                    }
                }
            }
        }

        /** 旧版本和相同版本均忽略。与命令回执共用同一版本序列。 */
        public void publish(WorkspaceSnapshot next) {
            Objects.requireNonNull(next);
            background(() -> {
                var agenda = prepare(next);
                onFx(() -> {
                    if (next.revision() > revision) {
                        apply(next, agenda);
                    }
                });
            });
        }

        /** 先发布对应任务，再用稳定事件标识投递。 */
        public void notifyUrgent(String eventId, UUID taskId) {
            notifyTarget(eventId, new UrgentNotices.LocalTask(Objects.requireNonNull(taskId)));
        }

        /** 非任务消息需有可信 URGENT 标记，点击只打开当前工作区的本地原文。 */
        public void notifyUrgent(String eventId, ItemKey item) {
            notifyTarget(eventId, new UrgentNotices.Message(Objects.requireNonNull(item)));
        }

        private void notifyTarget(String eventId, UrgentNotices.Target target) {
            if (eventId.isBlank()) {
                throw new IllegalArgumentException("Missing event id");
            }
            background(() -> onFx(() -> notices.offer(eventId, target)));
        }

        private void pause(SourceKey source, boolean paused) {
            run(() -> host.setPaused(source, paused), ok -> view.pauseResult(source, paused, ok));
        }

        private void submit(WorkspaceCommand command) {
            run(() -> host.execute(command), success -> {
                view.result(command, success);
                if (command instanceof WorkspaceCommand.Reminder reminder) {
                    notices.result(reminder, success);
                }
            });
        }

        private boolean begin() {
            if (busy || ending.get()) {
                return false;
            }
            busy = true;
            view.busy(true);
            notices.busy(true);
            return true;
        }

        private WorkspaceBackup.Operations backup() {
            return new WorkspaceBackup.Operations() {
                public void inspect(Consumer<WorkspaceHealth> result) {
                    query(host::workspaceHealth, result);
                }

                public void export(Path destination, Consumer<Boolean> result) {
                    query(() -> host.exportBackup(destination).thenApply(done -> true),
                            value -> result.accept(Boolean.TRUE.equals(value)));
                }
            };
        }

        private <T> void query(Supplier<CompletionStage<T>> operation, Consumer<T> receipt) {
            if (!begin()) {
                return;
            }
            background(() -> {
                try {
                    operation.get().whenComplete((value, error) ->
                            onFx(() -> finish(ok -> receipt.accept(ok ? value : null), error == null)));
                } catch (RuntimeException | LinkageError failure) {
                    onFx(() -> finish(ok -> receipt.accept(null), false));
                }
            });
        }

        private void run(Supplier<CompletionStage<WorkspaceSnapshot>> operation, Consumer<Boolean> receipt) {
            if (!begin()) {
                return;
            }
            long base = revision;
            background(() -> {
                try {
                    operation.get().whenComplete((result, failure) -> background(() -> {
                        if (failure != null || result == null || result.revision() <= base) {
                            onFx(() -> finish(receipt, false));
                            return;
                        }
                        var agenda = prepare(result);
                        onFx(() -> {
                            if (result.revision() > revision) {
                                apply(result, agenda);
                            }
                            finish(receipt, true);
                        });
                    }));
                } catch (RuntimeException failure) {
                    onFx(() -> finish(receipt, false));
                }
            });
        }

        private void finish(Consumer<Boolean> receipt, boolean success) {
            busy = false;
            view.busy(false);
            notices.busy(false);
            receipt.accept(success);
            notices.reconcile();
        }

        private void hideInTray() {
            if (hiddenInTray || ending.get()) return;
            hiddenInTray = true;
            keepAlive();
            window.hide();
        }

        public void restore() { onFx(this::show); }

        private void show() {
            window.show();
            window.setIconified(false);
            window.toFront();
            window.requestFocus();
            if (hiddenInTray) {
                hiddenInTray = false;
                release();
            }
        }

        /** 明确退出，忽略最小化到托盘选项。 */
        @Override
        public void close() { onFx(this::dispose); }

        private void dispose() {
            if (!ending.compareAndSet(false, true)) {
                return;
            }
            try {
                if (view != null) {
                    view.stop();
                }
                if (notices != null) {
                    notices.close();
                }
                if (requestedTray) {
                    try {
                        tray.remove();
                    } catch (RuntimeException | LinkageError | java.awt.AWTError unavailable) {
                        // 即使桌面会话已结束也必须释放窗口和宿主。
                    }
                }
                if (window != null) {
                    window.hide();
                }
                if (hiddenInTray) {
                    release();
                }
            } finally {
                worker.execute(() -> {
                    try {
                        host.close();
                        closed.complete(null);
                    } catch (RuntimeException failure) {
                        closed.completeExceptionally(new IllegalStateException("Workspace cleanup failed"));
                    }
                });
                worker.shutdown();
            }
        }
    }

    // 打开工作区或隐藏到托盘时接管 implicitExit，最后一个持有者释放时还原调用方配置。
    private static int backgroundWindows;
    private static boolean implicitExit;

    static void keepAlive() {
        if (backgroundWindows++ == 0) {
            implicitExit = Platform.isImplicitExit();
            Platform.setImplicitExit(false);
        }
    }

    static void release() {
        if (--backgroundWindows == 0) {
            Platform.setImplicitExit(implicitExit);
        }
    }
}
