package org.quietcampus.storage;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;
import java.util.regex.Pattern;

/** 单独的应用状态文件，仅存本地非秘密数据。每个工作环境使用独立文件。 */
final class LocalStateDatabase {
    private static final int APPLICATION = 0x51434C53;
    private static final Pattern ALIAS = Pattern.compile("[A-Za-z][A-Za-z0-9_.-]{0,63}");
    private static final Pattern SECRET = Pattern.compile(
            "password|passwd|secret|token|cookie|credential|authorization|apikey|privatekey|bearer|sessionid");
    private final String url;

    LocalStateDatabase(Path file, String... schema) {
        url = "jdbc:sqlite:" + file.toAbsolutePath().normalize().toUri().toASCIIString();
        SqliteDatabase.transaction(url, "BEGIN IMMEDIATE", connection -> {
            try (var sql = connection.createStatement()) {
                if (!isKnown(connection)) {
                    try (var rows = sql.executeQuery("SELECT 1 FROM sqlite_schema LIMIT 1")) {
                        if (rows.next()) {
                            throw new IllegalStateException("Not a local state database");
                        }
                    }
                    sql.execute("PRAGMA application_id=" + APPLICATION);
                    sql.execute("PRAGMA user_version=1");
                }
                for (var ddl : schema) {
                    sql.execute(ddl);
                }
            }
            return null;
        });
    }

    private static boolean isKnown(Connection connection) throws SQLException {
        try (var sql = connection.createStatement();
             var row = sql.executeQuery("SELECT application_id, user_version FROM pragma_application_id, pragma_user_version")) {
            row.next();
            int id = row.getInt(1);
            int version = row.getInt(2);
            if (id == APPLICATION && version == 1) {
                return true;
            }
            if (id == 0 && version == 0) {
                return false;
            }
            throw new IllegalStateException("Unsupported local state database");
        }
    }

    <T> T read(SqliteDatabase.Operation<T> operation) {
        return run("BEGIN", operation);
    }

    <T> T write(SqliteDatabase.Operation<T> operation) {
        return run("BEGIN IMMEDIATE", operation);
    }

    private <T> T run(String begin, SqliteDatabase.Operation<T> operation) {
        return SqliteDatabase.transaction(url, begin, connection -> {
            if (!isKnown(connection)) {
                throw new IllegalStateException("Local state database changed");
            }
            return operation.run(connection);
        });
    }

    static String alias(String value) {
        if (!ALIAS.matcher(value).matches() || SECRET.matcher(value.toLowerCase(Locale.ROOT)
                .replace(".", "").replace("_", "").replace("-", "")).find()) {
            throw new IllegalArgumentException("Expected a non-secret local alias");
        }
        return value;
    }
}
