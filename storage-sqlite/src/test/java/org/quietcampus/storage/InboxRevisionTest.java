package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.quietcampus.core.RevisionConflictException;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.domain.RawItem.Kind.*;
import static org.quietcampus.domain.RawItem.Progress.*;
import static org.quietcampus.storage.TaskFixture.*;

class InboxRevisionTest {
    private static final SourceKey SOURCE = FIRST.source();
    private static final RawItem ORIGINAL = new RawItem(FIRST, 0, MESSAGE, "合成标题", "正文 ' ?\n",
            TIME, Optional.of(TIME), UNKNOWN);

    @TempDir Path dir;

    private Path file() {
        return dir.resolve("修订.db");
    }

    private SqliteInboxStore open() {
        return new SqliteInboxStore(file());
    }

    private static SourceState state(long generation) {
        return new SourceState(generation, Optional.of("page-" + generation), SourceState.Status.MORE,
                Optional.of(TIME.plusSeconds(generation)));
    }

    private static RawItem changed(ItemKey key, long revision) {
        return new RawItem(key, revision, MESSAGE, ORIGINAL.title(), "更改后的合成正文",
                TIME.plusSeconds(1), ORIGINAL.dueAt(), UNKNOWN);
    }

    static Stream<RawItem> conflicts() {
        return Stream.of(
                new RawItem(FIRST, 0, QUIZ, ORIGINAL.title(), ORIGINAL.body(), TIME, ORIGINAL.dueAt(), UNKNOWN),
                new RawItem(FIRST, 0, MESSAGE, "更改后的标题", ORIGINAL.body(), TIME, ORIGINAL.dueAt(), UNKNOWN),
                changed(FIRST, 0),
                new RawItem(FIRST, 0, MESSAGE, ORIGINAL.title(), ORIGINAL.body(), TIME, Optional.empty(), UNKNOWN),
                new RawItem(FIRST, 0, MESSAGE, ORIGINAL.title(), ORIGINAL.body(), TIME,
                        Optional.of(TIME.plusNanos(1)), UNKNOWN),
                new RawItem(FIRST, 0, MESSAGE, ORIGINAL.title(), ORIGINAL.body(), TIME, ORIGINAL.dueAt(), DONE));
    }

    @ParameterizedTest
    @MethodSource("conflicts")
    void anyChangedBusinessFieldAtSameRevisionRollsBackEarlierInsertOnReopen(RawItem conflict) {
        open().commit(SOURCE, state(1), List.of(ORIGINAL));
        var fresh = changed(new ItemKey(SOURCE, "new"), 1);
        var error = assertThrows(RevisionConflictException.class,
                () -> open().commit(SOURCE, state(2), List.of(fresh, conflict)));
        assertEquals(new RevisionConflictException().getMessage(), error.getMessage());
        assertNull(error.getCause());
        assertEquals(0, error.getSuppressed().length);
        assertEquals(state(1), open().state(SOURCE));
        assertEquals(List.of(ORIGINAL), open().items(SOURCE));
    }

    @Test
    void changedObservationTimeIsAReplayAndRetainsFirstObservation() {
        var replay = new RawItem(FIRST, 0, MESSAGE, ORIGINAL.title(), ORIGINAL.body(), TIME.plusSeconds(600),
                ORIGINAL.dueAt(), UNKNOWN);
        open().commit(SOURCE, state(1), List.of(ORIGINAL));
        open().commit(SOURCE, state(2), List.of(replay));
        assertEquals(state(2), open().state(SOURCE));
        assertEquals(List.of(ORIGINAL), open().items(SOURCE));
    }

    @Test
    void higherRevisionInSamePageCannotHideConflictWithPersistedRevision() {
        open().commit(SOURCE, state(1), List.of(ORIGINAL));
        var verified = changed(FIRST, 1);
        var conflict = changed(FIRST, 0);
        for (var page : List.of(List.of(verified, conflict), List.of(conflict, verified))) {
            assertThrows(RevisionConflictException.class, () -> open().commit(SOURCE, state(2), page));
            assertEquals(state(1), open().state(SOURCE));
            assertEquals(List.of(ORIGINAL), open().items(SOURCE));
        }
        open().commit(SOURCE, state(2), List.of(verified));
        open().commit(SOURCE, state(3), List.of(ORIGINAL));
        assertEquals(state(3), open().state(SOURCE));
        assertEquals(List.of(verified), open().items(SOURCE));
    }

    @Test
    void conflictWithinFirstPageRestoresInitialStateEvenWithInterveningNewerRecord() {
        var page = List.of(ORIGINAL, changed(FIRST, 1), changed(FIRST, 0));
        assertThrows(RevisionConflictException.class, () -> open().commit(SOURCE, state(1), page));
        assertEquals(SourceState.initial(), open().state(SOURCE));
        assertTrue(open().items(SOURCE).isEmpty());
    }

    @Test
    void identicalLocalIdsInOtherPluginsAccountsAndScopesRemainIndependent() {
        open().commit(SOURCE, state(1), List.of(ORIGINAL));
        for (var source : List.of(SECOND.source(), new SourceKey("other", SOURCE.account(), SOURCE.scope()),
                new SourceKey(SOURCE.pluginId(), SOURCE.account(), "other"))) {
            var distinct = changed(new ItemKey(source, FIRST.localId()), 0);
            open().commit(source, state(1), List.of(distinct));
            assertEquals(List.of(distinct), open().items(source));
        }
        assertEquals(List.of(ORIGINAL), open().items(SOURCE));
    }

    @Test
    void staleGenerationTakesPrecedenceOverConflictingContent() {
        open().commit(SOURCE, state(1), List.of(ORIGINAL));
        assertThrows(ConcurrentModificationException.class,
                () -> open().commit(SOURCE, state(1), List.of(changed(FIRST, 0))));
        assertEquals(state(1), open().state(SOURCE));
        assertEquals(List.of(ORIGINAL), open().items(SOURCE));
    }

    @Test
    void replayLookupSeeksOneItemByAllFourKeyColumns() throws SQLException {
        open().commit(SOURCE, state(1), List.of(ORIGINAL));
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file());
             var query = connection.prepareStatement("EXPLAIN QUERY PLAN " + SqliteInboxStore.REPLAY_LOOKUP)) {
            query.setString(1, SOURCE.pluginId());
            query.setString(2, SOURCE.account());
            query.setString(3, SOURCE.scope());
            query.setString(4, FIRST.localId());
            try (var row = query.executeQuery()) {
                assertTrue(row.next());
                var plan = row.getString("detail");
                assertTrue(plan.contains("SEARCH items USING INDEX"), plan);
                for (var column : List.of("plugin", "account", "scope", "local_id")) {
                    assertTrue(plan.contains(column + "=?"), plan);
                }
                assertFalse(row.next());
            }
        }
    }

    @Test
    void failedPageRestoresEarlierEditAndCorrectedReplayCanCommitAtSameGeneration() {
        var otherKey = new ItemKey(SOURCE, "another");
        var before = changed(otherKey, 1);
        var edited = changed(otherKey, 2);
        open().commit(SOURCE, state(1), List.of(before, ORIGINAL));
        assertThrows(RevisionConflictException.class, () -> open().commit(SOURCE, state(2),
                List.of(edited, changed(FIRST, 0))));
        assertEquals(List.of(before, ORIGINAL), open().items(SOURCE));
        assertEquals(state(1), open().state(SOURCE));
        open().commit(SOURCE, state(2), List.of(edited, ORIGINAL));
        assertEquals(List.of(edited, ORIGINAL), open().items(SOURCE));
        assertEquals(state(2), open().state(SOURCE));
    }

    @Test
    void failedRollbackMustNotSignalAConfirmedRevisionConflict() {
        var database = new SqliteDatabase(file());
        var failure = assertThrows(IllegalStateException.class, () -> database.write(connection -> {
            try (var statement = connection.createStatement()) {
                // 模拟事务被 SQLite 提前终止，外层 ROLLBACK 无法再确认结果。
                statement.execute("ROLLBACK");
            }
            throw new RevisionConflictException();
        }));
        assertInstanceOf(RevisionConflictException.class, failure.getCause());
        assertEquals(1, failure.getCause().getSuppressed().length);
    }
}
