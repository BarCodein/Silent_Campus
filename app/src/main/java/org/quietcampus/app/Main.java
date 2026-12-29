package org.quietcampus.app;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncService;
import org.quietcampus.desktop.InboxWindow;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.SqliteInboxStore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;

public final class Main {
    static final SourceKey DEMO = new SourceKey("demo", "offline", "class");

    private Main() {}

    public static void main(String[] args) throws Exception {
        String mode = args.length == 0 ? "--demo" : args[0];
        if (args.length > 1 || !("--demo".equals(mode) || "--smoke".equals(mode) || "--ui-smoke".equals(mode))) {
            throw new IllegalArgumentException("Expected --demo, --smoke or --ui-smoke");
        }
        Path directory = Files.createDirectories(Path.of(".local", "demo"));
        var store = new SqliteInboxStore(directory.resolve("inbox.db"));
        var state = syncDemo(store);
        var items = store.items(DEMO);
        if ("--smoke".equals(mode)) {
            if (state.status() != SourceState.Status.CURRENT || items.size() != 3) {
                throw new IllegalStateException("Demo did not converge");
            }
            System.out.println("DEMO_OK items=" + items.size() + " generation=" + state.generation());
            return;
        }
        InboxWindow.showDemo(items, state, "--ui-smoke".equals(mode));
    }

    static SourceState syncDemo(SqliteInboxStore store) throws InterruptedException {
        var sync = new SyncService(PluginCatalog.discover(), store, Clock.systemUTC(), CampusPlugin.Origin.DEMO);
        var result = sync.pullOnce(DEMO);
        return result.status() == SourceState.Status.MORE ? sync.pullOnce(DEMO) : result;
    }
}
