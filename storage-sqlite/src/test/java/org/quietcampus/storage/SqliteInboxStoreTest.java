package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class SqliteInboxStoreTest {
    private static final SourceKey SOURCE = new SourceKey("test", "a", "inbox");
    private static final Instant TIME = Instant.parse("2026-10-11T01:02:03.123456Z");

    @TempDir Path dir;

    private SqliteInboxStore open() {
        return new SqliteInboxStore(dir.resolve("演示.db"));
    }

    private RawItem item(SourceKey key, long revision) {
        return new RawItem(new ItemKey(key, "id"), revision, RawItem.Kind.MESSAGE, "通知",
                "含有 ' 引号和换行\n", TIME, Optional.of(TIME.plusSeconds(9)), RawItem.Progress.UNKNOWN);
    }

    private SourceState state(long generation) {
        return new SourceState(generation, Optional.of("page" + generation),
                SourceState.Status.MORE, Optional.of(TIME));
    }

    @Test
    void preservesNewRevisionAcrossReplayAndReopen() {
        var store = open();
        var old = item(SOURCE, 0);
        var edited = item(SOURCE, 1);
        store.commit(SOURCE, state(1), List.of(old, edited, old));
        open().commit(SOURCE, state(2), List.of(old, edited));
        assertEquals(List.of(edited), open().items(SOURCE));
        assertEquals(state(2), open().state(SOURCE));
    }

    @Test
    void rollbackCoversAlreadyWrittenRowsAndCursor() {
        var store = open();
        var foreign = new SourceKey("test", "b", "inbox");
        assertThrows(IllegalArgumentException.class, () -> store.commit(SOURCE, state(1),
                List.of(item(SOURCE, 1), item(foreign, 1))));
        assertEquals(SourceState.initial(), open().state(SOURCE));
        assertTrue(open().items(SOURCE).isEmpty());
    }

    @Test
    void separatesPluginsAccountsAndScopes() {
        var store = open();
        var keys = List.of(SOURCE, new SourceKey("test", "b", "inbox"),
                new SourceKey("test", "a", "group"), new SourceKey("other", "a", "inbox"));
        for (SourceKey source : keys) {
            store.commit(source, state(1), List.of(item(source, keys.indexOf(source))));
        }
        for (SourceKey source : keys) {
            assertEquals(List.of(item(source, keys.indexOf(source))), store.items(source));
        }
    }

    @Test
    void staleWritesCannotWinEvenWithHigherItemRevision() {
        var store = open();
        store.commit(SOURCE, state(1), List.of(item(SOURCE, 1)));
        assertThrows(ConcurrentModificationException.class,
                () -> open().commit(SOURCE, state(1), List.of(item(SOURCE, 2))));
        assertThrows(ConcurrentModificationException.class, () -> store.commit(SOURCE, state(3), List.of()));
        assertEquals(state(1), open().state(SOURCE));
        assertEquals(List.of(item(SOURCE, 1)), open().items(SOURCE));
    }
}
