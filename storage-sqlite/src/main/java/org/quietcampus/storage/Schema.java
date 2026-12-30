package org.quietcampus.storage;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** 全部版本步骤与 user_version 在同一写事务内提交。 */
final class Schema {
    static final int CURRENT = 2;

    private Schema() {}

    private static int version(Connection connection) throws SQLException {
        try (var sql = connection.createStatement();
             var row = sql.executeQuery("PRAGMA user_version")) {
            row.next();
            int version = row.getInt(1);
            if (version < 0 || version > CURRENT) {
                throw new IllegalStateException("Unsupported schema version");
            }
            return version;
        }
    }

    static void requireCurrent(Connection connection) throws SQLException {
        if (version(connection) != CURRENT) {
            throw new IllegalStateException("Database schema changed since opening");
        }
    }

    static boolean ready(Connection connection) throws SQLException {
        if (version(connection) != CURRENT) {
            return false;
        }
        verifyInbox(connection);
        verifyTaskData(connection);
        return catalogReady(connection);
    }

    static void migrate(Connection connection) throws SQLException {
        int version = version(connection);
        try (var sql = connection.createStatement()) {
            if (version == 0) {
                try (var row = sql.executeQuery("SELECT 1 FROM sqlite_schema WHERE name NOT GLOB 'sqlite_*' LIMIT 1")) {
                    if (row.next()) {
                        throw new IllegalStateException("Non-empty unversioned database");
                    }
                }
                for (String ddl : INBOX_DDL) {
                    sql.execute(ddl);
                }
                sql.execute("PRAGMA user_version = 1");
            }
            verifyInbox(connection);
            if (version < 2) {
                createCatalog(sql);
                for (String ddl : TASK_DDL) {
                    sql.execute(ddl);
                }
                sql.execute("PRAGMA user_version = 2");
            }
            verifyTaskData(connection);
            // BEGIN IMMEDIATE 后重新检查，其他打开者可能已经完成迁移。
            if (version == 2 && !catalogReady(connection)) {
                requireEarlyV2(connection);
                createCatalog(sql);
            }
        }
    }

    private static final List<String> INBOX_DDL = List.of(
            """
                CREATE TABLE sources (
                    plugin TEXT NOT NULL, account TEXT NOT NULL, scope TEXT NOT NULL,
                    generation INTEGER NOT NULL, cursor TEXT, status TEXT NOT NULL, last_success TEXT,
                    PRIMARY KEY(plugin, account, scope)
                )""",
            """
                CREATE TABLE items (
                    plugin TEXT NOT NULL, account TEXT NOT NULL, scope TEXT NOT NULL, local_id TEXT NOT NULL,
                    revision INTEGER NOT NULL, kind TEXT NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL,
                    observed_at TEXT NOT NULL, due_at TEXT, progress TEXT NOT NULL,
                    PRIMARY KEY(plugin, account, scope, local_id)
                )""");

    private static void verifyInbox(Connection connection) throws SQLException {
        requireTable(connection, "sources", List.of("plugin", "account", "scope"),
                "generation", "cursor", "status", "last_success");
        requireTable(connection, "items", List.of("plugin", "account", "scope", "local_id"),
                "revision", "kind", "title", "body", "observed_at", "due_at", "progress");
    }

    private static void verifyTaskData(Connection connection) throws SQLException {
        requireTable(connection, "tasks", List.of("id"),
                "version", "title", "status", "urgency", "handler", "due_second", "due_nano", "sort_second");
        requireTable(connection, "task_evidence", List.of("task_id", "position"),
                "plugin", "account", "scope", "local_id");
    }

    private static boolean catalogReady(Connection connection) throws SQLException {
        try (var sql = connection.createStatement();
             var objects = sql.executeQuery("SELECT type FROM sqlite_schema WHERE name='task_catalog' COLLATE NOCASE")) {
            if (!objects.next()) {
                return false;
            }
            if (!"table".equals(objects.getString(1)) || objects.next()) {
                throw new IllegalStateException("Incompatible SQLite object: task_catalog");
            }
        }
        requireTable(connection, "task_catalog", List.of("singleton"), "token");
        try (var sql = connection.createStatement();
             var rows = sql.executeQuery("SELECT singleton=1 AND typeof(token)='text' AND length(token)>0 FROM task_catalog")) {
            if (!rows.next() || !rows.getBoolean(1) || rows.next()) {
                throw new IllegalStateException("Invalid task catalog");
            }
        }
        return true;
    }

    // 早期 v2 与当前 v2 版本号相同。仅允许已知的四张表和三个索引，拒绝推测修复其他缺损。
    private static void requireEarlyV2(Connection connection) throws SQLException {
        var expected = new HashSet<String>();
        INBOX_DDL.forEach(ddl -> expected.add(normalizeDdl(ddl)));
        TASK_DDL.forEach(ddl -> expected.add(normalizeDdl(ddl)));
        try (var sql = connection.createStatement();
             var rows = sql.executeQuery("SELECT sql FROM sqlite_schema WHERE name NOT GLOB 'sqlite_*'")) {
            while (rows.next()) {
                String ddl = rows.getString(1);
                if (ddl == null || !expected.remove(normalizeDdl(ddl))) {
                    throw new IllegalStateException("Incompatible early SQLite v2 schema");
                }
            }
        }
        if (!expected.isEmpty()) {
            throw new IllegalStateException("Incomplete early SQLite v2 schema");
        }
    }

    private static String normalizeDdl(String ddl) {
        return ddl.strip().replaceAll("\\s+", " ").replaceAll(" *([(),]) *", "$1");
    }

    // 只检查元数据。缺少复合主键时，游标竞争检测和证据引用均不能安全工作。
    private static void requireTable(Connection connection, String table, List<String> key, String... fields)
            throws SQLException {
        var columns = new HashSet<String>();
        var primaryKey = new ArrayList<String>();
        try (var query = connection.prepareStatement("SELECT name, pk FROM pragma_table_xinfo(?) ORDER BY pk")) {
            query.setString(1, table);
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    String name = rows.getString(1);
                    columns.add(name);
                    if (rows.getInt(2) > 0) {
                        primaryKey.add(name);
                    }
                }
            }
        }
        if (!key.equals(primaryKey) || !columns.containsAll(List.of(fields))) {
            throw new IllegalStateException("Incompatible SQLite table: " + table);
        }
    }

    private static void createCatalog(Statement sql) throws SQLException {
        // 只在任务内容实际改变时替换标记。重启后仍能识别跨库和过期的翻页游标。
        sql.execute("""
                CREATE TABLE task_catalog (
                    singleton INTEGER PRIMARY KEY CHECK (singleton = 1),
                    token TEXT NOT NULL
                ) STRICT""");
        if (sql.executeUpdate("INSERT INTO task_catalog VALUES (1, hex(randomblob(16)))") != 1) {
            throw new IllegalStateException("Could not initialize task catalog");
        }
    }

    private static final List<String> TASK_DDL = List.of(
            """
                CREATE TABLE tasks (
                    id TEXT PRIMARY KEY NOT NULL,
                    version INTEGER NOT NULL CHECK (version > 0),
                    title TEXT NOT NULL, status TEXT NOT NULL, urgency TEXT NOT NULL, handler TEXT NOT NULL,
                    due_second INTEGER,
                    due_nano INTEGER NOT NULL CHECK (due_nano BETWEEN 0 AND 999999999),
                    sort_second INTEGER GENERATED ALWAYS AS (coalesce(due_second, 9223372036854775807)) VIRTUAL,
                    CHECK (due_second IS NOT NULL OR due_nano = 0)
                ) STRICT""",
            "CREATE INDEX tasks_by_due ON tasks(sort_second, due_nano, id)",
            "CREATE INDEX tasks_by_status_due ON tasks(status, sort_second, due_nano, id)",
            """
                CREATE TABLE task_evidence (
                    task_id TEXT NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
                    position INTEGER NOT NULL CHECK (position >= 0),
                    plugin TEXT NOT NULL, account TEXT NOT NULL, scope TEXT NOT NULL, local_id TEXT NOT NULL,
                    PRIMARY KEY(task_id, position),
                    FOREIGN KEY(plugin, account, scope, local_id) REFERENCES items(plugin, account, scope, local_id)
                ) STRICT, WITHOUT ROWID""",
            "CREATE INDEX evidence_by_item ON task_evidence(plugin, account, scope, local_id)");
}
