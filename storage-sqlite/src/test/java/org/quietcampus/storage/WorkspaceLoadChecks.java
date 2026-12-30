package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.storage.TaskFixture.TIME;

/** 仅显式运行。相同起点、相同消息，比较逐条提交与一次按页提交。 */
class WorkspaceLoadChecks {
    private static final SourceKey SOURCE = new SourceKey("demo", "local", "room");
    private static final int INITIAL = 10000;
    private static final int TAIL = 32;
    private static final String BODY = "x".repeat(192);
    @TempDir Path dir;

    private static RawItem item(int index) {
        return new RawItem(new ItemKey(SOURCE, Integer.toString(index)), 0, RawItem.Kind.MESSAGE,
                "合成记录", BODY, TIME.plusNanos(index), Optional.empty(), RawItem.Progress.UNKNOWN);
    }

    private static SourceState state(int generation) {
        return new SourceState(generation, Optional.of("page-" + generation), SourceState.Status.CURRENT,
                Optional.of(TIME.plusSeconds(generation)));
    }

    private static long millis(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    @Test
    void excessivePageRollsBackWithoutLosingTheLastReadableSnapshot() throws Exception {
        var file = dir.resolve("growth.qc");
        var key = PrivateMetadataTest.key();
        String body = "f".repeat(1024 * 1024);
        var oversized = IntStream.range(1, 130).mapToObj(i ->
                new RawItem(new ItemKey(SOURCE, Integer.toString(i)), 0, RawItem.Kind.MESSAGE, "合成增长",
                        body, TIME, Optional.empty(), RawItem.Progress.UNKNOWN)).toList();
        try (var db = new PrivateWorkspace(file, key)) {
            db.inbox().commit(SOURCE, state(1), List.of(item(0)));
            byte[] previous = Files.readAllBytes(file);
            assertThrows(PrivateWorkspace.CapacityExceededException.class, () -> db.inbox().commit(SOURCE, state(2), oversized));
            assertArrayEquals(previous, Files.readAllBytes(file));
            assertEquals(state(1), db.inbox().state(SOURCE));
            assertEquals(List.of(item(0)), db.inbox().items(SOURCE));
            db.inbox().commit(SOURCE, state(2), List.of(item(1)));
        }
        try (var db = new PrivateWorkspace(file, key)) {
            assertEquals(state(2), db.inbox().state(SOURCE));
            assertEquals(List.of(item(0), item(1)), db.inbox().items(SOURCE));
        }
    }

    @Test
    void bulkLoadCompareAndReopen() throws Exception {
        var key = PrivateMetadataTest.key();
        var one = dir.resolve("single.qc");
        var bulk = dir.resolve("bulk.qc");
        var grouped = dir.resolve("grouped.qc");
        var initial = IntStream.range(0, INITIAL).mapToObj(WorkspaceLoadChecks::item).toList();
        var tail = IntStream.range(INITIAL, INITIAL + TAIL).mapToObj(WorkspaceLoadChecks::item).toList();
        long load;
        try (var workspace = new PrivateWorkspace(one, key)) {
            var start = System.nanoTime();
            workspace.inbox().commit(SOURCE, state(1), initial);
            load = millis(start);
            workspace.exportBackup(bulk);
            workspace.exportBackup(grouped);
        }

        long individual;
        long page;
        long bytes = 0;
        try (var workspace = new PrivateWorkspace(one, key)) {
            var start = System.nanoTime();
            for (int i = 0; i < TAIL; i++) {
                workspace.inbox().commit(SOURCE, state(i + 2), List.of(tail.get(i)));
                bytes += Files.size(one);
            }
            individual = millis(start);
        }
        try (var workspace = new PrivateWorkspace(bulk, key)) {
            var start = System.nanoTime();
            workspace.inbox().commit(SOURCE, state(2), tail);
            page = millis(start);
        }
        var pages = IntStream.range(0, TAIL).mapToObj(i ->
                new PrivateWorkspace.InboxPage(SOURCE, state(i + 2), List.of(tail.get(i)))).toList();
        try (var workspace = new PrivateWorkspace(grouped, key)) {
            var start = System.nanoTime();
            workspace.commitPages(pages);
            System.out.printf("WORKSPACE_GROUP pages=%d groupedMs=%d groupedBytes=%d%n",
                    TAIL, millis(start), Files.size(grouped));
        }
        var query = new SqliteHistory.Query(Set.of(SOURCE), Optional.empty(), Optional.empty(), "");
        var expected = new ArrayList<>(initial);
        expected.addAll(tail);
        expected.sort(java.util.Comparator.comparing(row -> row.key().localId()));
        for (var path : List.of(bulk, one, grouped)) {
            var start = System.nanoTime();
            try (var workspace = new PrivateWorkspace(path, key)) {
                long reopen = millis(start);
                assertEquals(state(path.equals(bulk) ? 2 : TAIL + 1), workspace.inbox().state(SOURCE));
                assertEquals(expected, workspace.inbox().items(SOURCE));
                start = System.nanoTime();
                var first = workspace.history().page(query, Optional.empty(), 100);
                var next = workspace.history().page(query, first.next(), 100);
                long history = millis(start);
                assertEquals(tail.getLast(), first.entries().getFirst());
                assertEquals(item(INITIAL + TAIL - 101), next.entries().getFirst());
                System.out.printf("WORKSPACE_READ reopenMs=%d twoPagesMs=%d%n", reopen, history);
            }
        }
        assertTrue(bytes > Files.size(bulk) * 25);
        System.out.printf("WORKSPACE_LOAD rows=%d loadMs=%d tail=%d singlesMs=%d singleBytes=%d batchMs=%d batchBytes=%d%n",
                INITIAL, load, TAIL, individual, bytes, page, Files.size(bulk));
    }
}
