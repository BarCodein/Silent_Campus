package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.core.InboxMarks.Action.*;

class InboxMarksTest extends RuleFixture {
    static final class Metadata {
        final Map<String, String> rows = new HashMap<>();
        long version;
        int writes;
        int reads;
        Runnable beforeWrite = () -> {};

        InboxMarks open() {
            return new InboxMarks(this::read, this::save);
        }

        private synchronized InboxMarks.Batch read(Set<String> names) {
            assertTrue(names.size() <= 64);
            reads++;
            var values = new HashMap<String, String>();
            for (String name : names) if (rows.containsKey(name)) values.put(name, rows.get(name));
            return new InboxMarks.Batch(version, values);
        }

        private synchronized long save(long expected, Map<String, String> changes) {
            beforeWrite.run();
            if (expected != version) throw new ConcurrentModificationException();
            assertTrue(changes.size() <= 64);
            rows.putAll(changes);
            writes++;
            return ++version;
        }
    }

    private final Metadata db = new Metadata();
    private final InboxMarks marks = db.open();

    @Test
    void archiveAndRestorePreserveReadFlagAndAnEditMakesTheMessageUnreadAgain() {
        var item = message("合成消息");
        var initial = marks.observe(List.of(item)).get(A);
        assertFalse(initial.read());
        var read = marks.change(initial, READ);
        assertEquals(read, marks.change(initial, READ));
        var archived = marks.change(read, ARCHIVE);
        assertTrue(archived.archived());
        var afterRestart = db.open();
        assertEquals(archived, afterRestart.observe(List.of(item)).get(A));
        var restored = afterRestart.change(archived, RESTORE);
        assertTrue(restored.read());
        assertFalse(restored.archived());
        var unread = afterRestart.change(restored, UNREAD);
        afterRestart.change(unread, ARCHIVE);
        var next = work(A, 2, "已修改", null);
        var fresh = afterRestart.observe(List.of(next, item)).get(A);
        assertFalse(fresh.read());
        assertFalse(fresh.archived());
        assertEquals(2, fresh.revision());
        assertThrows(ConcurrentModificationException.class, () -> marks.change(initial, READ));
        assertThrows(ConcurrentModificationException.class, () -> marks.observe(List.of(item)));
        assertEquals(fresh, db.open().observe(List.of(next)).get(A));
    }

    @Test
    void scopePluginAndAccountAreIndependentEvenWhenLocalIdIsShared() {
        var foreign = new ItemKey(new SourceKey(FIRST.pluginId(), "other", FIRST.scope()), A.localId());
        var plugin = new ItemKey(new SourceKey("other", FIRST.account(), FIRST.scope()), A.localId());
        var items = List.of(A, B, foreign, plugin).stream().map(k -> work(k, 0, "同一标题", NOW)).toList();
        var before = marks.observe(items);
        marks.change(before.get(A), ARCHIVE);
        var results = db.open().observe(items);
        assertTrue(results.get(A).archived());
        for (var key : List.of(B, foreign, plugin)) assertEquals(before.get(key), results.get(key));
        assertThrows(UnsupportedOperationException.class, results::clear);
    }

    @Test
    void oneCompareAndSetForTwoThousandRecordsAndNoWritesOnReplay() {
        var items = IntStream.range(0, 2000).mapToObj(i ->
                work(new ItemKey(FIRST, "private-item-" + i), 3, "private-title", null)).toList();
        var before = marks.observe(items);
        var read = marks.change(before.values(), READ);
        assertEquals(2, db.writes);
        assertEquals(2000, read.size());
        assertEquals(read, db.open().observe(items));
        assertEquals(2, db.writes);
        assertEquals(3, db.reads);
        assertTrue(read.values().stream().allMatch(InboxMarks.Mark::read));
        assertFalse(db.rows.toString().contains("private-"));
        assertFalse(before.values().iterator().next().toString().contains("private-"));
    }

    @Test
    void batchConflictsAndWriterFailureNeverCommitPartialUpdates() {
        var items = List.of(work(A, 1, "甲", NOW), work(B, 1, "乙", NOW));
        var before = marks.observe(items);
        db.beforeWrite = () -> {
            db.beforeWrite = () -> {};
            db.open().change(before.get(B), READ);
        };
        assertThrows(ConcurrentModificationException.class, () -> marks.change(before.values(), ARCHIVE));
        assertThrows(ConcurrentModificationException.class, () -> marks.change(before.values(), ARCHIVE));
        var now = marks.observe(items);
        assertEquals(before.get(A), now.get(A));
        assertTrue(now.get(B).read());
        assertFalse(now.get(B).archived());
        db.beforeWrite = () -> { throw new IllegalStateException("full"); };
        assertThrows(IllegalStateException.class, () -> marks.change(now.values(), ARCHIVE));
        assertEquals(now, db.open().observe(items));
    }

    @Test
    void duplicateContentConflictAndCorruptionCannotResetReadState() {
        var item = work(A, 1, "甲", NOW);
        assertThrows(RevisionConflictException.class, () -> marks.observe(List.of(item, work(A, 1, "乙", NOW))));
        assertEquals(0, db.writes);
        marks.observe(List.of(item));
        db.rows.replaceAll((key, value) -> "!bad state");
        assertThrows(IllegalArgumentException.class, () -> marks.observe(List.of(item)));
        assertEquals(1, db.writes);
    }
}
