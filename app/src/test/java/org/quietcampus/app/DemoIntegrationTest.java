package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncService;
import org.quietcampus.storage.SqliteInboxStore;

import java.nio.file.Path;
import java.time.Clock;

import static org.junit.jupiter.api.Assertions.*;

class DemoIntegrationTest {
    @Test
    void resumesOnNextPageAndReplaysWithoutDuplicates(@TempDir Path directory) throws InterruptedException {
        var file = directory.resolve("inbox.db");
        var first = new SqliteInboxStore(file);
        var service = new SyncService(PluginCatalog.discover(), first, Clock.systemUTC(), CampusPlugin.Origin.DEMO);
        assertEquals(SourceState.Status.MORE, service.pullOnce(Main.DEMO).status());
        assertEquals(2, first.items(Main.DEMO).size());

        var reopened = new SqliteInboxStore(file);
        var resumed = Main.syncDemo(reopened);
        assertEquals(SourceState.Status.CURRENT, resumed.status());
        assertEquals(2, resumed.generation());
        assertEquals(3, reopened.items(Main.DEMO).size());
        assertTrue(resumed.cursor().isEmpty());

        assertEquals(4, Main.syncDemo(reopened).generation());
        assertEquals(3, reopened.items(Main.DEMO).size());
    }
}
