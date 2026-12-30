package org.quietcampus.storage;

import org.quietcampus.core.RevisionConflictException;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;
import java.util.concurrent.CancellationException;

/** 每次操作独占连接。跨实例的写入顺序由数据库锁保证。 */
final class SqliteDatabase {
    interface Backend {
        <T> T execute(String begin, Operation<T> operation);
    }

    private final Backend backend;

    SqliteDatabase(Backend backend) {
        this.backend = backend;
    }

    SqliteDatabase(Path path) {
        // file URI 由 SQLite 原子建库，避开驱动对普通路径先创建再删除探测文件的竞争。
        String url = "jdbc:sqlite:" + path.toAbsolutePath().normalize().toUri().toASCIIString();
        backend = new Backend() {
            @Override public <T> T execute(String begin, Operation<T> operation) {
                return transaction(url, begin, operation);
            }
        };
        if (!transaction("BEGIN", Schema::ready)) {
            transaction("BEGIN IMMEDIATE", connection -> {
                Schema.migrate(connection);
                return null;
            });
        }
    }

    @FunctionalInterface
    interface Operation<T> {
        T run(Connection connection) throws SQLException;
    }

    <T> T read(Operation<T> operation) {
        return transaction("BEGIN", connection -> {
            Schema.requireCurrent(connection);
            return operation.run(connection);
        });
    }

    <T> T write(Operation<T> operation) {
        // 在读版本号之前取得写锁，避免两个读事务同时尝试升级为写事务。
        return transaction("BEGIN IMMEDIATE", connection -> {
            Schema.requireCurrent(connection);
            return operation.run(connection);
        });
    }

    private <T> T transaction(String begin, Operation<T> operation) {
        return backend.execute(begin, operation);
    }

    static <T> T transaction(String url, String begin, Operation<T> operation) {
        checkInterrupted();
        var options = new Properties();
        options.setProperty("foreign_keys", "true");
        options.setProperty("busy_timeout", "5000");
        try (var connection = DriverManager.getConnection(url, options)) {
            return transaction(connection, begin, operation);
        } catch (SQLException e) {
            throw new IllegalStateException("SQLite connection failed", e);
        }
    }

    static <T> T transaction(Connection connection, String begin, Operation<T> operation) {
        checkInterrupted();
        try (var sql = connection.createStatement()) {
            sql.execute(begin);
            try {
                checkInterrupted();
                T result = operation.run(connection);
                checkInterrupted();
                sql.execute("COMMIT");
                return result;
            } catch (SQLException | RuntimeException | Error e) {
                try {
                    sql.execute("ROLLBACK");
                } catch (SQLException rollback) {
                    e.addSuppressed(rollback);
                }
                throw e;
            }
        } catch (RevisionConflictException conflict) {
            // 只有回滚和资源关闭均成功时，核心层才能再单独提交 INVALID_DATA。
            if (conflict.getSuppressed().length != 0) {
                throw new IllegalStateException("SQLite rollback or cleanup failed", conflict);
            }
            throw conflict;
        } catch (SQLException e) {
            throw new IllegalStateException("SQLite operation failed", e);
        }
    }

    private static void checkInterrupted() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException("SQLite transaction interrupted");
        }
    }
}
