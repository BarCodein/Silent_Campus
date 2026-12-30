package org.quietcampus.app;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncScheduler;
import org.quietcampus.core.SyncService;
import org.quietcampus.desktop.InboxWindow;
import org.quietcampus.desktop.WorkspaceLauncher;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.SqliteInboxStore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutionException;

public final class Main {
    static final SourceKey DEMO = new SourceKey("demo", "offline", "class");

    private Main() {}

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--checkin-smoke")) {
            CheckInPractice.run();
            return;
        }
        if (args.length >= 1 && args[0].equals("--automation-demo")) {
            AutomationPractice.run(java.util.Set.copyOf(java.util.Arrays.asList(args).subList(1, args.length)));
            return;
        }
        if (args.length == 1 && args[0].equals("--automation-smoke")) {
            AutomationPractice.run();
            return;
        }
        String mode = args.length == 0 ? "--start" : args[0];
        if (args.length <= 1 && "--start".equals(mode)) {
            WorkspaceLauncher.open(WorkspaceApplication::start).toCompletableFuture().get();
            return;
        }
        if (args.length == 1 && ("--personal".equals(mode) || "--practice".equals(mode))) {
            var kind = "--personal".equals(mode) ? WorkspaceLauncher.Mode.PERSONAL : WorkspaceLauncher.Mode.OFFLINE;
            WorkspaceLauncher.direct(kind, WorkspaceApplication::start).toCompletableFuture().get();
            return;
        }
        if (args.length > 1 || !("--demo".equals(mode) || "--smoke".equals(mode) || "--ui-smoke".equals(mode))) {
            throw new IllegalArgumentException("Unknown launch mode");
        }
        Path directory = Files.createDirectories(Path.of(".local", mode.substring(2)));
        var workspace = DemoWorkspace.load(directory.resolve("inbox.db"));
        var state = workspace.state();
        var items = workspace.items();
        if ("--smoke".equals(mode)) {
            if (state.status() != SourceState.Status.CURRENT || items.size() != 3 || workspace.tasks().size() != 2) {
                throw new IllegalStateException("Demo did not converge");
            }
            System.out.println("DEMO_OK items=" + items.size() + " tasks=" + workspace.tasks().size()
                    + " generation=" + state.generation());
            return;
        }
        InboxWindow.showDemo(items, workspace.tasks(), Map.of(DEMO, state),
                Clock.systemDefaultZone(), "--ui-smoke".equals(mode), workspace.changes());
    }

    static SourceState syncDemo(SqliteInboxStore store) throws InterruptedException {
        try (var catalog = PluginCatalog.discover()) {
            var sync = new SyncService(catalog, store, Clock.systemUTC(), CampusPlugin.Origin.DEMO);
            var limits = new SyncScheduler.Limits(4, Duration.ofSeconds(15), 1,
                    Duration.ofMillis(100), Duration.ofMillis(500));
            try (var scheduler = new SyncScheduler(sync)) {
                var result = scheduler.start(DEMO, limits).toCompletableFuture().get();
                if (result.stop() == SyncScheduler.Stop.TIME_LIMIT
                        || result.stop() == SyncScheduler.Stop.CANCELLED) {
                    throw new IllegalStateException("Demo sync did not finish");
                }
                return result.lastCommit().orElseThrow();
            } catch (ExecutionException failure) {
                if (failure.getCause() instanceof InterruptedException interrupted) throw interrupted;
                throw new IllegalStateException("Demo synchronization failed", failure.getCause());
            }
        }
    }
}
