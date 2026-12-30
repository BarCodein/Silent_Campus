package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.InboxStore;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import javax.crypto.KeyGenerator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.storage.TaskFixture.*;

class SqliteHistoryTest {
    @TempDir Path dir;
    private static final SourceKey OTHER = new SourceKey("demo", "b", "another");
    private static final Set<SourceKey> SOURCES = Set.of(FIRST.source(), SECOND.source());
    private static final SqliteHistory.Query ALL = new SqliteHistory.Query(SOURCES,
            Optional.empty(), Optional.empty(), "");
    private static final Instant START = TIME.plusNanos(1);

    private Path file() {
        return dir.resolve("历史 #1.db");
    }

    private RawItem item(ItemKey key, Instant observed) {
        return new RawItem(key, 1, RawItem.Kind.MESSAGE, "合成 Title", "正文%_?", observed, Optional.of(TIME),
                RawItem.Progress.UNKNOWN);
    }

    private void seed(InboxStore store) {
        var state = new SourceState(1, Optional.empty(), SourceState.Status.CURRENT, Optional.of(TIME));
        store.commit(FIRST.source(), state, List.of(item(FIRST, START),
                item(new ItemKey(FIRST.source(), "x"), START.plusNanos(1))));
        store.commit(SECOND.source(), state, List.of(item(SECOND, START)));
        store.commit(OTHER, state, List.of(item(new ItemKey(OTHER, "x"), START.plusSeconds(1))));
    }

    @Test
    void multiSourceStableOrderUsesNanosecondsThenFullIdentityAndLiteralSearch() {
        seed(new SqliteInboxStore(file()));
        var history = new SqliteHistory(file());
        var first = history.page(ALL, Optional.empty(), 1);
        assertEquals(START.plusNanos(1), first.entries().getFirst().observedAt());
        assertEquals(Map.of(FIRST.source(), 1L, SECOND.source(), 1L), first.generations());
        var second = new SqliteHistory(file()).page(ALL, first.next(), 2);
        assertEquals(List.of(item(FIRST, START), item(SECOND, START)), second.entries());
        assertTrue(second.next().isEmpty());
        for (String term : List.of("%_?", "TITLE", "正文")) {
            var query = new SqliteHistory.Query(SOURCES, Optional.of(START), Optional.of(START.plusNanos(1)), term);
            assertEquals(second.entries(), history.page(query, Optional.empty(), 10).entries());
            assertFalse(query.toString().contains(term));
            assertThrows(IllegalArgumentException.class, () -> history.page(query, first.next(), 1));
        }
        var noMatch = new SqliteHistory.Query(SOURCES, Optional.empty(), Optional.empty(), "' OR 1=1 --");
        assertTrue(history.page(noMatch, Optional.empty(), 10).entries().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> history.generations(Set.of()));
    }

    @Test
    void affectedSourcesInvalidateCursorEvenForLateArrivals() throws Exception {
        var inbox = new SqliteInboxStore(file());
        seed(inbox);
        var history = new SqliteHistory(file());
        var first = history.page(ALL, Optional.empty(), 1);
        var copy = Files.copy(file(), dir.resolve("copy.db"));
        assertThrows(ConcurrentModificationException.class,
                () -> new SqliteHistory(copy).page(ALL, first.next(), 1));
        var next = new SourceState(2, Optional.empty(), SourceState.Status.CURRENT, Optional.of(START));
        inbox.commit(OTHER, next, List.of());
        assertEquals(2, history.page(ALL, first.next(), 3).entries().size());
        inbox.commit(FIRST.source(), next, List.of(item(new ItemKey(FIRST.source(), "late"), Instant.EPOCH)));
        assertThrows(ConcurrentModificationException.class, () -> history.page(ALL, first.next(), 1));
        assertEquals(2L, history.generations(SOURCES).get(FIRST.source()));
        assertEquals(Instant.EPOCH, history.page(ALL, Optional.empty(), 10).entries().getLast().observedAt());
    }

    @Test
    void neverCreatesOrMigratesAndUsesCompositeIndexForBothSteps() throws Exception {
        var history = new SqliteHistory(file());
        assertThrows(IllegalStateException.class, () -> history.page(ALL, Optional.empty(), 10));
        assertFalse(Files.exists(file()));
        seed(new SqliteInboxStore(file()));
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file()); var sql = db.createStatement()) {
            sql.execute("DROP TABLE task_catalog");
            for (var statement : List.of(SqliteHistory.CANDIDATES, SqliteHistory.LOOKUP)) {
                try (var query = db.prepareStatement("EXPLAIN QUERY PLAN " + statement)) {
                    SqliteInboxStore.bindSource(query, FIRST.source());
                    if (statement.equals(SqliteHistory.LOOKUP)) {
                        query.setString(4, FIRST.localId());
                    }
                    try (var row = query.executeQuery()) {
                        assertTrue(row.next());
                        var plan = row.getString("detail");
                        assertTrue(plan.contains("SEARCH items USING INDEX"), plan);
                    }
                }
            }
        }
        var original = Files.readAllBytes(file());
        assertEquals(3, history.page(ALL, Optional.empty(), 10).entries().size());
        assertArrayEquals(original, Files.readAllBytes(file()));
    }

    @Test
    void privateHistoryUsesInMemoryConnectionAndClosesWithWorkspace() throws Exception {
        var keys = KeyGenerator.getInstance("AES");
        keys.init(256);
        var key = keys.generateKey();
        SqliteHistory history;
        try (var workspace = new PrivateWorkspace(file(), key)) {
            seed(workspace.inbox());
            history = workspace.history();
            assertEquals(3, history.page(ALL, Optional.empty(), 10).entries().size());
        }
        assertThrows(IllegalStateException.class, () -> history.generations(SOURCES));
        try (var workspace = new PrivateWorkspace(file(), key)) {
            assertEquals(3, workspace.history().page(ALL, Optional.empty(), 10).entries().size());
        }
    }
}
