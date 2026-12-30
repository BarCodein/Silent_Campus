package org.quietcampus.storage;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.TaskStore;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.RecoveryProcess.Boundary;
import org.quietcampus.storage.RecoveryProcess.Work;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.storage.RecoveryProcess.*;
import static org.quietcampus.storage.TaskFixture.*;

/** 显式运行的跨 JVM 故障检查。类名不匹配 Surefire 默认测试模式。 */
class ProcessRecoveryChecks {
    @TempDir Path dir;

    private final UUID run = UUID.randomUUID();

    private Path workDir() {
        return dir.resolve("recovery-" + run);
    }

    private Path seed() throws Exception {
        var file = Files.createDirectory(workDir()).resolve(FILE);
        addItem(file, FIRST, 1);
        addItem(file, SECOND, 1);
        var store = new SqliteTaskRepository(file);
        store.save(ORIGINAL, 0);
        store.save(task(2, null, Task.Status.OPEN), 0);
        return file;
    }

    @ParameterizedTest
    @EnumSource(Boundary.class)
    void inboxCheckpointAndRowsRecoverTogether(Boundary boundary) throws Exception {
        var file = seed();
        var before = new SqliteInboxStore(file);
        var oldRows = before.items(FIRST.source());
        var oldState = before.state(FIRST.source());
        var unrelated = before.items(SECOND.source());
        crash(Work.INBOX, boundary);

        var recovered = new SqliteInboxStore(file);
        boolean committed = boundary == Boundary.AFTER_COMMIT;
        assertEquals(committed ? CHECKPOINT : oldState, recovered.state(FIRST.source()));
        assertEquals(committed ? PAGE : oldRows, recovered.items(FIRST.source()));
        assertEquals(unrelated, recovered.items(SECOND.source()));
        assertEquals(new TaskStore.Snapshot(ORIGINAL, 1),
                new SqliteTaskRepository(file).find(ORIGINAL.id()).orElseThrow());
        assertHealthy(file);

        if (committed) {
            // 确认丢失时不能用旧代次重复提交。重读后重新投递原页只推进新一代。
            assertThrows(ConcurrentModificationException.class,
                    () -> recovered.commit(FIRST.source(), CHECKPOINT, PAGE));
            assertEquals(CHECKPOINT, recovered.state(FIRST.source()));
        } else {
            recovered.commit(FIRST.source(), CHECKPOINT, PAGE);
        }
        var replay = new SourceState(3, CHECKPOINT.cursor(), CHECKPOINT.status(), CHECKPOINT.lastSuccess());
        recovered.commit(FIRST.source(), replay, PAGE);
        var reopened = new SqliteInboxStore(file);
        assertEquals(replay, reopened.state(FIRST.source()));
        assertEquals(PAGE, reopened.items(FIRST.source()));
        assertHealthy(file);
    }

    @ParameterizedTest
    @EnumSource(Boundary.class)
    void taskEvidenceAndPageTokenRecoverTogether(Boundary boundary) throws Exception {
        var file = seed();
        var before = new SqliteTaskRepository(file);
        var query = TaskStore.Query.all();
        var oldCursor = before.page(query, Optional.empty(), 1).next();
        assertTrue(oldCursor.isPresent());
        var inbox = new SqliteInboxStore(file);
        var state = inbox.state(FIRST.source());
        var rows = inbox.items(FIRST.source());
        crash(Work.TASK, boundary);

        var recovered = new SqliteTaskRepository(file);
        var expected = new TaskStore.Snapshot(EDITED, 2);
        if (boundary == Boundary.AFTER_COMMIT) {
            assertEquals(expected, recovered.find(ORIGINAL.id()).orElseThrow());
            assertThrows(ConcurrentModificationException.class, () -> recovered.page(query, oldCursor, 1));
        } else {
            assertEquals(new TaskStore.Snapshot(ORIGINAL, 1), recovered.find(ORIGINAL.id()).orElseThrow());
            assertEquals(1, recovered.page(query, oldCursor, 1).entries().size());
        }
        assertEquals(state, inbox.state(FIRST.source()));
        assertEquals(rows, inbox.items(FIRST.source()));
        assertHealthy(file);

        // 两个窗口都按发起时的版本重试。成功后再次投递不能改版或重建目录标记。
        assertEquals(expected, recovered.save(EDITED, 1));
        var cursor = recovered.page(query, Optional.empty(), 1).next();
        assertTrue(cursor.isPresent());
        var reopened = new SqliteTaskRepository(file);
        assertEquals(expected, reopened.save(EDITED, 1));
        assertEquals(expected, reopened.find(ORIGINAL.id()).orElseThrow());
        assertEquals(List.of(new TaskStore.Snapshot(task(2, null, Task.Status.OPEN), 1)),
                reopened.page(query, cursor, 1).entries());
        assertHealthy(file);
    }

    private void crash(Work work, Boundary boundary) throws Exception {
        var directory = workDir();
        var database = directory.resolve(FILE);
        var copy = Files.copy(database, directory.resolve("before.bin"));
        var classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        var java = Path.of(System.getProperty("java.home"), "bin", "java");
        var child = new ProcessBuilder(java.toString(), "--enable-native-access=ALL-UNNAMED", "-cp", classpath,
                RecoveryProcess.class.getName(), run.toString(), work.name(), boundary.name())
                .directory(directory.toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start();
        try {
            assertTrue(child.waitFor(20, TimeUnit.SECONDS), "Recovery worker timed out");
            assertEquals(boundary.exitCode, child.exitValue(), "Worker missed requested boundary");
        } finally {
            if (child.isAlive()) {
                child.destroyForcibly();
                assertTrue(child.waitFor(5, TimeUnit.SECONDS), "Recovery worker did not exit");
            }
        }
        assertEquals(work + " " + boundary, Files.readString(directory.resolve(MARKER)));
        if (boundary == Boundary.BEFORE_COMMIT) {
            assertTrue(Files.size(directory.resolve(FILE + "-journal")) > 0, "Expected rollback journal");
            assertNotEquals(-1L, Files.mismatch(copy, database), "Expected dirty pages on disk");
        }
    }

    private static void assertHealthy(Path file) throws SQLException {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file.toUri().toASCIIString());
             var sql = connection.createStatement()) {
            try (var rows = sql.executeQuery("PRAGMA integrity_check")) {
                assertTrue(rows.next());
                assertEquals("ok", rows.getString(1));
                assertFalse(rows.next());
            }
            try (var rows = sql.executeQuery("PRAGMA foreign_key_check")) {
                assertFalse(rows.next());
            }
        }
    }
}
