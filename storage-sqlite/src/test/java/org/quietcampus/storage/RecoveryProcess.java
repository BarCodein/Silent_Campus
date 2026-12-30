package org.quietcampus.storage;

import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.quietcampus.storage.TaskFixture.*;

/** 仅由 ProcessRecoveryChecks 在独立临时工作目录内启动。子进程不接收数据库路径。 */
final class RecoveryProcess {
    enum Work { INBOX, TASK }

    enum Boundary {
        BEFORE_COMMIT(81), AFTER_COMMIT(82);

        final int exitCode;

        Boundary(int exitCode) {
            this.exitCode = exitCode;
        }
    }

    static final String FILE = "synthetic.db";
    static final String MARKER = "boundary";
    static final SourceState CHECKPOINT = new SourceState(2, Optional.of("resume-2"),
            SourceState.Status.MORE, Optional.of(TIME.plusSeconds(1)));
    static final List<RawItem> PAGE = List.of(
            new RawItem(FIRST, 2, RawItem.Kind.MESSAGE, "修订", "合成记录", TIME.plusSeconds(1),
                    Optional.of(TIME.plusSeconds(60)), RawItem.Progress.OPEN),
            new RawItem(new ItemKey(FIRST.source(), "new"), 1, RawItem.Kind.ANNOUNCEMENT, "新增", "",
                    TIME.plusSeconds(1), Optional.empty(), RawItem.Progress.UNKNOWN));
    static final Task ORIGINAL = task(1, null, Task.Status.OPEN, FIRST);
    static final Task EDITED = task(1, TIME, Task.Status.COMPLETED, SECOND, FIRST);

    private final Work work;
    private final Boundary boundary;

    private RecoveryProcess(Work work, Boundary boundary) {
        this.work = work;
        this.boundary = boundary;
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3 || !Path.of("").toAbsolutePath().getFileName().toString()
                .equals("recovery-" + UUID.fromString(args[0])) || !Files.isRegularFile(Path.of(FILE))) {
            throw new IllegalArgumentException("Expected an isolated recovery fixture");
        }
        new RecoveryProcess(Work.valueOf(args[1]), Boundary.valueOf(args[2])).run();
    }

    private void run() throws SQLException {
        var file = Path.of(FILE).toAbsolutePath();
        var inbox = new SqliteInboxStore(file);
        var tasks = new SqliteTaskRepository(file);
        // 两个仓储都已初始化，仅在本次子 JVM 的实际业务提交上设置断点。
        interceptCommit("jdbc:sqlite:" + file.toUri().toASCIIString());
        switch (work) {
            case INBOX -> inbox.commit(FIRST.source(), CHECKPOINT, PAGE);
            case TASK -> tasks.save(EDITED, 1);
        }
        throw new AssertionError("Transaction returned without reaching crash boundary");
    }

    private void interceptCommit(String url) throws SQLException {
        Driver driver = DriverManager.getDriver(url);
        DriverManager.deregisterDriver(driver);
        DriverManager.registerDriver(proxy(Driver.class, (proxy, method, args) -> {
            if (method.getName().equals("connect")) {
                if (!url.equals(args[0])) {
                    throw new SQLException("Unexpected database");
                }
                Connection connection = (Connection) invoke(driver, method, args);
                try (var sql = connection.createStatement()) {
                    // 仅限本连接。让脏页有机会在提交前落盘，父进程会核对回滚日志和库文件变化。
                    sql.execute("PRAGMA cache_size=1");
                    sql.execute("PRAGMA cache_spill=ON");
                }
                return proxy(Connection.class, (owner, call, parameters) -> {
                    Object result = invoke(connection, call, parameters);
                    if (call.getName().equals("createStatement")) {
                        return interceptStatement(connection, (Statement) result);
                    }
                    return result;
                });
            }
            return invoke(driver, method, args);
        }));
    }

    private Statement interceptStatement(Connection connection, Statement statement) {
        return proxy(Statement.class, (proxy, method, args) -> {
            if (method.getName().equals("execute") && "COMMIT".equals(args[0])) {
                verifyPendingWrites(connection);
                if (boundary == Boundary.AFTER_COMMIT) {
                    // 等真正的 SQLite COMMIT 成功，再于 JDBC 返回仓储前退出。
                    invoke(statement, method, args);
                }
                Files.writeString(Path.of(MARKER), work + " " + boundary, StandardOpenOption.CREATE_NEW);
                Runtime.getRuntime().halt(boundary.exitCode);
                throw new AssertionError("Unexpected return from halt");
            }
            return invoke(statement, method, args);
        });
    }

    private void verifyPendingWrites(Connection connection) throws SQLException {
        String check = switch (work) {
            case INBOX -> """
                    SELECT (SELECT count(*) FROM sources WHERE generation=2 AND cursor='resume-2')=1
                       AND (SELECT count(*) FROM items WHERE revision=2)=1
                       AND (SELECT count(*) FROM items WHERE local_id='new')=1""";
            case TASK -> """
                    SELECT (SELECT count(*) FROM tasks WHERE version=2 AND status='COMPLETED')=1
                       AND (SELECT count(*) FROM task_evidence WHERE position=0 AND account='b')=1
                       AND (SELECT count(*) FROM task_evidence WHERE position=1)=1""";
        };
        try (var sql = connection.createStatement(); var row = sql.executeQuery(check)) {
            if (!row.next() || !row.getBoolean(1)) {
                throw new IllegalStateException("Expected all writes before COMMIT");
            }
        }
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }
}
