package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class SchemaMigrationTest {
    @TempDir Path dir;

    private Path file() {
        return dir.resolve("升级样本.db");
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + file());
    }

    private void execute(String... commands) throws SQLException {
        try (var connection = connect(); var sql = connection.createStatement()) {
            for (String command : commands) {
                sql.execute(command);
            }
        }
    }

    private int scalar(String query) throws SQLException {
        try (var connection = connect(); var sql = connection.createStatement();
             var rows = sql.executeQuery(query)) {
            assertTrue(rows.next());
            return rows.getInt(1);
        }
    }

    // 独立固化旧版表结构，不调用被测迁移代码构造历史库。
    private void createLegacyDatabase() throws SQLException {
        execute("""
                CREATE TABLE sources (
                    plugin TEXT NOT NULL, account TEXT NOT NULL, scope TEXT NOT NULL,
                    generation INTEGER NOT NULL, cursor TEXT, status TEXT NOT NULL, last_success TEXT,
                    PRIMARY KEY(plugin, account, scope)
                )""", """
                CREATE TABLE items (
                    plugin TEXT NOT NULL, account TEXT NOT NULL, scope TEXT NOT NULL, local_id TEXT NOT NULL,
                    revision INTEGER NOT NULL, kind TEXT NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL,
                    observed_at TEXT NOT NULL, due_at TEXT, progress TEXT NOT NULL,
                    PRIMARY KEY(plugin, account, scope, local_id)
                )""", """
                INSERT INTO sources VALUES
                  ('demo','a','x',8,'p''9','LOGIN_REQUIRED','2026-12-29T15:59:59.123456789Z'),
                  ('demo','b','x',2,NULL,'UNAVAILABLE',NULL)""", """
                INSERT INTO items VALUES
                  ('demo','a','x','same',3,'ASSIGNMENT','练习','样本一','2026-12-29T15:59:59.123456789Z',
                   '2026-12-29T16:00:00Z','OPEN'),
                  ('demo','b','x','same',0,'MESSAGE','提示','','2026-12-29T16:00:00Z',NULL,'UNKNOWN')""",
                "PRAGMA user_version = 1");
    }

    @Test
    void fileUriPreservesUnicodeSpacesPercentAndFragmentCharacters() throws SQLException {
        var path = dir.resolve("临时 #1 %23 样本.db");
        var store = new SqliteTaskStore(path);
        var task = TaskFixture.task(1, null, Task.Status.OPEN);
        store.save(task, 0);
        assertTrue(Files.isRegularFile(path));
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + path);
             var sql = connection.createStatement();
             var rows = sql.executeQuery("SELECT count(*) FROM tasks")) {
            assertTrue(rows.next());
            assertEquals(1, rows.getInt(1));
        }
    }

    @Test
    void emptyDatabaseReopensWithLatestSchema() throws SQLException {
        new SqliteInboxStore(file());
        new SqliteInboxStore(file());
        assertEquals(2, scalar("PRAGMA user_version"));
        assertEquals(5, scalar("SELECT count(*) FROM sqlite_schema WHERE type='table'"));
        assertEquals(0, scalar("SELECT count(*) FROM pragma_foreign_key_check"));
    }

    @Test
    void upgradePreservesAllLegacyFieldsAndCanResume() throws SQLException {
        createLegacyDatabase();
        new SqliteInboxStore(file());
        var store = new SqliteInboxStore(file());
        var a = new SourceKey("demo", "a", "x");
        var b = new SourceKey("demo", "b", "x");
        var observed = Instant.parse("2026-12-29T15:59:59.123456789Z");
        var due = Instant.parse("2026-12-29T16:00:00Z");
        var first = new RawItem(new ItemKey(a, "same"), 3, RawItem.Kind.ASSIGNMENT,
                "练习", "样本一", observed, Optional.of(due), RawItem.Progress.OPEN);
        var second = new RawItem(new ItemKey(b, "same"), 0, RawItem.Kind.MESSAGE,
                "提示", "", due, Optional.empty(), RawItem.Progress.UNKNOWN);
        assertEquals(2, scalar("PRAGMA user_version"));
        assertEquals(new SourceState(8, Optional.of("p'9"), SourceState.Status.LOGIN_REQUIRED,
                Optional.of(observed)), store.state(a));
        assertEquals(new SourceState(2, Optional.empty(), SourceState.Status.UNAVAILABLE,
                Optional.empty()), store.state(b));
        assertEquals(List.of(first), store.items(a));
        assertEquals(List.of(second), store.items(b));

        var resumed = new SourceState(9, Optional.of("done"), SourceState.Status.CURRENT, Optional.of(due));
        store.commit(a, resumed, List.of(first));
        assertEquals(resumed, new SqliteInboxStore(file()).state(a));
        assertEquals(List.of(second), store.items(b));
    }

    @Test
    void simultaneousInboxAndTaskOpenersUpgradeOnlyOnce() throws Exception {
        createLegacyDatabase();
        var key = new ItemKey(new SourceKey("demo", "a", "x"), "same");
        var task = TaskFixture.task(1, TaskFixture.TIME, Task.Status.OPEN, key);
        var results = StorageConcurrencyTest.race(
                () -> new SqliteInboxStore(file()).items(key.source()).getFirst().key(),
                () -> new SqliteTaskStore(file()).save(task, 0).task().evidence().getFirst());
        assertEquals(List.of(key, key), results);
        assertEquals(2, scalar("PRAGMA user_version"));
        assertEquals(1, scalar("SELECT count(*) FROM task_catalog"));
        assertEquals(0, scalar("SELECT count(*) FROM pragma_foreign_key_check"));
        assertEquals(task, new SqliteTaskStore(file()).find(task.id()).orElseThrow().task());
    }

    @Test
    void lateDdlFailureRollsBackVersionTablesAndIndexesThenAllowsRetry() throws SQLException {
        createLegacyDatabase();
        execute("CREATE TABLE task_evidence (reserved INTEGER)");
        assertThrows(IllegalStateException.class, () -> new SqliteInboxStore(file()));
        assertEquals(1, scalar("PRAGMA user_version"));
        assertEquals(0, scalar("SELECT count(*) FROM sqlite_schema WHERE tbl_name='tasks'"));
        assertEquals(0, scalar("SELECT count(*) FROM sqlite_schema WHERE tbl_name='task_catalog'"));
        assertEquals(2, scalar("SELECT count(*) FROM items"));
        assertEquals(8, scalar("SELECT generation FROM sources WHERE account='a'"));
        execute("DROP TABLE task_evidence");
        new SqliteInboxStore(file());
        assertEquals(2, scalar("PRAGMA user_version"));
        assertEquals(2, scalar("SELECT count(*) FROM items"));
    }

    @Test
    void legacyColumnsWithoutTheCompositeIdentityMustNotBeUpgraded() throws SQLException {
        createLegacyDatabase();
        execute("ALTER TABLE items RENAME TO original_items",
                "CREATE TABLE items AS SELECT * FROM original_items");
        assertThrows(IllegalStateException.class, () -> new SqliteTaskStore(file()));
        assertEquals(1, scalar("PRAGMA user_version"));
        assertEquals(2, scalar("SELECT count(*) FROM items"));
        assertEquals(0, scalar("SELECT count(*) FROM sqlite_schema WHERE tbl_name='tasks'"));
    }

    @Test
    void currentVersionWithMissingEvidenceTableFailsOnOpen() throws SQLException {
        new SqliteInboxStore(file());
        execute("DROP TABLE task_evidence");
        assertThrows(IllegalStateException.class, () -> new SqliteInboxStore(file()));
        assertThrows(IllegalStateException.class, () -> new SqliteTaskStore(file()));
        assertEquals(2, scalar("PRAGMA user_version"));
        assertEquals(0, scalar("SELECT count(*) FROM sqlite_schema WHERE tbl_name='task_evidence'"));
    }

    @Test
    void earlyV2RebuildsOnlyTheCatalogAndPreservesDataAcrossRestarts() throws SQLException {
        TaskFixture.addItem(file(), TaskFixture.FIRST, 1);
        TaskFixture.addItem(file(), TaskFixture.SECOND, 1);
        var inbox = new SqliteInboxStore(file());
        var state = inbox.state(TaskFixture.FIRST.source());
        var items = inbox.items(TaskFixture.FIRST.source());
        var tasks = new SqliteTaskStore(file());
        tasks.save(TaskFixture.task(1, TaskFixture.TIME, Task.Status.OPEN), 0);
        var first = tasks.save(TaskFixture.task(1, TaskFixture.TIME, Task.Status.COMPLETED,
                TaskFixture.SECOND, TaskFixture.FIRST), 1);
        var second = tasks.save(TaskFixture.task(2, null, Task.Status.OPEN), 0);
        var oldCursor = tasks.page(TaskQuery.all(), Optional.empty(), 1).next().orElseThrow();
        execute("DROP TABLE task_catalog");

        var recovered = new SqliteInboxStore(file());
        assertEquals(state, recovered.state(TaskFixture.FIRST.source()));
        assertEquals(items, recovered.items(TaskFixture.FIRST.source()));
        var migrated = new SqliteTaskStore(file());
        var page = migrated.page(TaskQuery.all(), Optional.empty(), 1);
        assertEquals(List.of(first), page.entries());
        assertNotEquals(oldCursor, page.next().orElseThrow());
        assertThrows(java.util.ConcurrentModificationException.class,
                () -> migrated.page(TaskQuery.all(), Optional.of(oldCursor), 1));
        var reopened = new SqliteTaskStore(file());
        assertEquals(List.of(second), reopened.page(TaskQuery.all(), page.next(), 1).entries());
        assertEquals(1, scalar("SELECT count(*) FROM task_catalog WHERE singleton=1 AND length(token)=32"));
        assertEquals(2, scalar("PRAGMA user_version"));
        assertEquals(0, scalar("SELECT count(*) FROM pragma_foreign_key_check"));
    }

    @Test
    void simultaneousOpensOfEarlyV2ShareOneCatalog() throws Exception {
        new SqliteInboxStore(file());
        execute("DROP TABLE task_catalog");
        var results = StorageConcurrencyTest.race(() -> {
            new SqliteInboxStore(file());
            return catalogToken();
        }, () -> {
            new SqliteTaskStore(file());
            return catalogToken();
        });
        assertEquals(List.of(catalogToken(), catalogToken()), results);
        assertEquals(1, scalar("SELECT count(*) FROM task_catalog"));
    }

    private String catalogToken() throws SQLException {
        try (var connection = connect(); var sql = connection.createStatement();
             var row = sql.executeQuery("SELECT token FROM task_catalog WHERE singleton=1")) {
            assertTrue(row.next());
            return row.getString(1);
        }
    }

    @Test
    void catalogRecoveryRejectsIncompleteV2WithoutCreatingAnything() throws SQLException {
        new SqliteTaskStore(file());
        execute("DROP TABLE task_catalog", "DROP INDEX tasks_by_due");
        assertThrows(IllegalStateException.class, () -> new SqliteInboxStore(file()));
        assertEquals(0, scalar("SELECT count(*) FROM sqlite_schema WHERE name='task_catalog'"));
        execute("CREATE INDEX tasks_by_due ON tasks(sort_second, due_nano, id)", "DROP TABLE task_evidence");
        assertThrows(IllegalStateException.class, () -> new SqliteTaskStore(file()));
        assertEquals(0, scalar("SELECT count(*) FROM sqlite_schema WHERE name='task_catalog'"));
    }

    @Test
    void catalogRecoveryNeverReplacesOrReseedsAnExistingObject() throws SQLException {
        new SqliteTaskStore(file());
        execute("DELETE FROM task_catalog");
        assertThrows(IllegalStateException.class, () -> new SqliteTaskStore(file()));
        assertEquals(0, scalar("SELECT count(*) FROM task_catalog"));
        execute("DROP TABLE task_catalog", "CREATE VIEW Task_Catalog AS SELECT 1 AS singleton, 'x' AS token");
        assertThrows(IllegalStateException.class, () -> new SqliteInboxStore(file()));
        assertEquals(1, scalar("SELECT count(*) FROM sqlite_schema WHERE type='view' AND name='Task_Catalog'"));
        execute("DROP VIEW Task_Catalog", "CREATE TABLE task_catalog (singleton INTEGER PRIMARY KEY, wrong TEXT)");
        assertThrows(IllegalStateException.class, () -> new SqliteInboxStore(file()));
        assertEquals(0, scalar("SELECT count(*) FROM task_catalog"));
    }

    @Test
    void alreadyOpenStoresRejectLaterSchemaChangesBeforeReadingOrCommitting() throws SQLException {
        var inbox = new SqliteInboxStore(file());
        var tasks = new SqliteTaskStore(file());
        var source = new SourceKey("demo", "a", "x");
        var state = new SourceState(1, Optional.of("page"), SourceState.Status.MORE, Optional.of(TaskFixture.TIME));
        var task = TaskFixture.task(1, null, Task.Status.OPEN);
        execute("PRAGMA user_version=3");
        assertAll(
                () -> assertThrows(IllegalStateException.class, () -> inbox.commit(source, state, List.of())),
                () -> assertThrows(IllegalStateException.class, () -> tasks.save(task, 0)),
                () -> assertThrows(IllegalStateException.class, () -> inbox.state(source)),
                () -> assertThrows(IllegalStateException.class, () -> tasks.find(task.id())),
                () -> assertThrows(IllegalStateException.class,
                        () -> tasks.page(TaskQuery.all(), Optional.empty(), 1)));
        assertEquals(0, scalar("SELECT count(*) FROM sources"));
        assertEquals(0, scalar("SELECT count(*) FROM tasks"));
        assertEquals(3, scalar("PRAGMA user_version"));
    }

    @Test
    void futureVersionIsNeverDowngraded() throws SQLException {
        execute("CREATE TABLE future (id INTEGER)", "INSERT INTO future VALUES (47)", "PRAGMA user_version=99");
        assertThrows(IllegalStateException.class, () -> new SqliteInboxStore(file()));
        assertEquals(99, scalar("PRAGMA user_version"));
        assertEquals(47, scalar("SELECT id FROM future"));
        assertEquals(1, scalar("SELECT count(*) FROM sqlite_schema"));
    }

    @Test
    void unrelatedUnversionedOrIncompleteLegacyFileIsNotAdopted() throws SQLException {
        execute("CREATE TABLE other (id INTEGER)");
        assertThrows(IllegalStateException.class, () -> new SqliteInboxStore(file()));
        assertEquals(0, scalar("PRAGMA user_version"));
        execute("PRAGMA user_version=1");
        assertThrows(IllegalStateException.class, () -> new SqliteInboxStore(file()));
        assertEquals(1, scalar("PRAGMA user_version"));
        assertEquals(1, scalar("SELECT count(*) FROM sqlite_schema"));
    }
}
