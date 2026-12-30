package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncService;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.storage.TaskFixture.*;

/** 用合成分页验证存储与现有单页同步入口的恢复约定，每次拉取均重新打开库。 */
class SyncRestartTest {
    @TempDir Path dir;

    @FunctionalInterface
    private interface Reader extends PullInput {
        default String id() { return FIRST.source().pluginId(); }
        default int apiMajor() { return API_MAJOR; }
        default Origin origin() { return Origin.DEMO; }
    }

    private Path file() {
        return dir.resolve("重开.db");
    }

    private SourceState pull(Instant now, Reader reader) throws InterruptedException {
        try (var plugins = new PluginCatalog(List.of(reader))) {
            var clock = Clock.fixed(now, ZoneOffset.UTC);
            var service = new SyncService(plugins, new SqliteInboxStore(file()), clock, CampusPlugin.Origin.DEMO);
            return service.pullOnce(FIRST.source());
        }
    }

    @Test
    void ambiguousRevisionReportsInvalidDataUntilVerifiedUpdateResumesFromOriginalCursor()
            throws InterruptedException {
        var original = new RawItem(FIRST, 0, RawItem.Kind.MESSAGE, "合成卡片", "状态甲",
                TIME, Optional.empty(), RawItem.Progress.UNKNOWN);
        var checkpoint = Optional.of("continue");
        var first = pull(TIME, (source, cursor) -> new PullInput.Page(List.of(original), checkpoint, true));
        var task = task(1, null, Task.Status.COMPLETED, FIRST);
        var saved = new SqliteTaskRepository(file()).save(task, 0);
        var extra = new RawItem(new ItemKey(FIRST.source(), "another"), 1, RawItem.Kind.MESSAGE, "同页样本",
                "", TIME, Optional.empty(), RawItem.Progress.UNKNOWN);
        var ambiguous = new RawItem(FIRST, 0, original.kind(), original.title(), "状态乙",
                TIME.plusSeconds(1), original.dueAt(), original.progress());
        for (int attempt = 1; attempt <= 2; attempt++) {
            var failed = pull(TIME.plusSeconds(attempt), (source, cursor) -> {
                assertEquals(checkpoint, cursor);
                return new PullInput.Page(List.of(extra, ambiguous), Optional.of("must-not-advance"), false);
            });
            assertEquals(new SourceState(first.generation() + attempt, checkpoint, SourceState.Status.INVALID_DATA,
                    first.lastSuccess()), failed);
            var inbox = new SqliteInboxStore(file());
            assertEquals(failed, inbox.state(FIRST.source()));
            assertEquals(List.of(original), inbox.items(FIRST.source()));
            assertEquals(saved, new SqliteTaskRepository(file()).find(task.id()).orElseThrow());
        }
        var verified = new RawItem(FIRST, 1, ambiguous.kind(), ambiguous.title(), ambiguous.body(),
                TIME.plusSeconds(3), ambiguous.dueAt(), ambiguous.progress());
        var result = pull(TIME.plusSeconds(3), (source, cursor) -> {
            assertEquals(checkpoint, cursor);
            return new PullInput.Page(List.of(extra, verified), Optional.empty(), false);
        });
        assertEquals(new SourceState(4, Optional.empty(), SourceState.Status.CURRENT,
                Optional.of(TIME.plusSeconds(3))), result);
        assertEquals(List.of(extra, verified), new SqliteInboxStore(file()).items(FIRST.source()));
        assertEquals(saved, new SqliteTaskRepository(file()).find(task.id()).orElseThrow());
    }

    @Test
    void failedOrInterruptedPullPreservesCheckpointAndLocalDecisionAcrossRestarts()
            throws InterruptedException {
        var original = new RawItem(FIRST, 1, RawItem.Kind.ASSIGNMENT, "合成事项", "",
                TIME, Optional.of(TIME.plusSeconds(30)), RawItem.Progress.UNKNOWN);
        var checkpoint = Optional.of("模拟 ' ?\n下一页");
        var first = pull(TIME, (source, cursor) -> {
            assertTrue(cursor.isEmpty());
            return new PullInput.Page(List.of(original), checkpoint, true);
        });
        assertEquals(new SourceState(1, checkpoint, SourceState.Status.MORE, Optional.of(TIME)), first);
        var local = task(1, original.dueAt().orElseThrow(), Task.Status.COMPLETED, FIRST);
        var saved = new SqliteTaskStore(file()).save(local, 0);

        var failed = pull(TIME.plusSeconds(1), (source, cursor) -> {
            assertEquals(checkpoint, cursor);
            throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        });
        assertEquals(new SourceState(2, checkpoint, SourceState.Status.LOGIN_REQUIRED, Optional.of(TIME)), failed);
        assertThrows(InterruptedException.class, () -> pull(TIME.plusSeconds(2), (source, cursor) -> {
            assertEquals(checkpoint, cursor);
            throw new InterruptedException();
        }));
        var interrupted = new SqliteInboxStore(file());
        assertEquals(failed, interrupted.state(FIRST.source()));
        assertEquals(List.of(original), interrupted.items(FIRST.source()));

        var now = TIME.plusSeconds(3);
        var revision = new RawItem(FIRST, 2, RawItem.Kind.ASSIGNMENT, "合成事项更新", "",
                now, Optional.empty(), RawItem.Progress.OPEN);
        var result = pull(now, (source, cursor) -> {
            assertEquals(checkpoint, cursor);
            return new PullInput.Page(List.of(original, revision, original), Optional.empty(), false);
        });
        assertEquals(new SourceState(3, Optional.empty(), SourceState.Status.CURRENT, Optional.of(now)), result);
        var inbox = new SqliteInboxStore(file());
        assertEquals(result, inbox.state(FIRST.source()));
        assertEquals(List.of(revision), inbox.items(FIRST.source()));
        assertEquals(saved, new SqliteTaskStore(file()).find(local.id()).orElseThrow());
    }
}
