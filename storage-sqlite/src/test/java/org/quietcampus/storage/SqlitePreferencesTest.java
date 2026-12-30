package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SqlitePreferencesTest {
    @TempDir Path dir;

    private SqlitePreferences open() {
        return new SqlitePreferences(dir.resolve("local-state.db"));
    }

    @Test
    void preferencesBindingsAndDemoFilesRemainIsolated() {
        var store = open();
        var initial = store.replace("ui", 0, Map.of("mode", "dark", "hide", "yes"));
        assertEquals(1, initial.version());
        var next = open().update("ui", 1, Map.of("mode", "亮色'"), Set.of("hide"));
        assertEquals(Map.of("mode", "亮色'"), next.values());
        assertThrows(UnsupportedOperationException.class, () -> next.values().clear());
        assertFalse(next.toString().contains("亮色"));
        assertEquals(next, store.replace("ui", 2, next.values()));
        var key = new SourceKey("demo", "accountA", "scopeA");
        store.bind("source.one", 0, Optional.of(key));
        assertEquals(Optional.of(key), SqlitePreferences.binding(open().read("source.one")));
        assertEquals(2, store.bind("source.one", 1, Optional.empty()).version());
        assertThrows(ConcurrentModificationException.class, () -> store.bind("source.one", 0, Optional.of(key)));
        assertEquals(next, open().read("ui"));
        assertEquals(0, new SqlitePreferences(dir.resolve("demo.db")).read("ui").version());
    }

    @Test
    void rejectsInvalidFieldsAndNeverAdoptsMainDatabase() {
        var store = open();
        for (var key : List.of("private_key", "authToken", "password", "cookie", "姓名", "x".repeat(65))) {
            assertThrows(IllegalArgumentException.class, () -> store.replace("ui", 0, Map.of(key, "x")));
        }
        for (var value : List.of("x\n", "样".repeat(342), "Bearer sample", "password=example")) {
            assertThrows(IllegalArgumentException.class, () -> store.replace("ui", 0, Map.of("a", value)));
        }
        assertEquals(0, store.read("ui").version());
        var file = dir.resolve("inbox.db");
        new SqliteInboxStore(file);
        assertThrows(IllegalStateException.class, () -> new SqlitePreferences(file));
        assertThrows(IllegalStateException.class, () -> new SqliteInboxStore(dir.resolve("local-state.db")));
    }

    @Test
    void failureDuringReplacementRestoresVersionAndAllFields() throws Exception {
        var store = open();
        var original = store.replace("ui", 0, Map.of("mode", "dark"));
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("local-state.db"));
             var sql = db.createStatement()) {
            sql.execute("CREATE TRIGGER fail BEFORE INSERT ON preferences BEGIN SELECT RAISE(ABORT,'test'); END");
            assertThrows(IllegalStateException.class, () -> store.replace("ui", 1, Map.of("mode", "light")));
        }
        assertEquals(original, open().read("ui"));
    }

    @Test
    void competingWritersCannotLoseAnEdit() throws Exception {
        var store = open();
        var results = StorageConcurrencyTest.race(() -> write(store, "a"), () -> write(open(), "b"));
        assertNotEquals(results.getFirst(), results.getLast());
        assertEquals(1, store.read("ui").version());
    }

    private boolean write(SqlitePreferences store, String mode) {
        try {
            store.replace("ui", 0, Map.of("mode", mode));
            return true;
        } catch (ConcurrentModificationException conflict) {
            return false;
        }
    }
}
