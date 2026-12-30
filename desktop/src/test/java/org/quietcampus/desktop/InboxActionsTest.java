package org.quietcampus.desktop;

import org.junit.jupiter.api.Test;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.desktop.InboxActions.Filter.*;

class InboxActionsTest {
    private static RawItem item(String account, long revision) {
        var key = new ItemKey(new SourceKey("local", account, "sample"), "same");
        return new RawItem(key, revision, RawItem.Kind.MESSAGE, "合成标题", "合成内容",
                Instant.EPOCH, Optional.empty(), RawItem.Progress.UNKNOWN);
    }

    private static WorkspaceSnapshot snapshot(List<RawItem> items, Map<ItemKey, InboxMark> marks) {
        return new WorkspaceSnapshot(8, items, List.of(), Map.of(), WorkspaceSettings.defaults(),
                FocusStats.empty(), Map.of(), Map.of(), Map.of(), marks);
    }

    @Test
    void defaultConstructorsDoNotExposeWritingOrMutableMarks() {
        var old = new WorkspaceSnapshot(1, List.of(), List.of(), Map.of(), WorkspaceSettings.defaults(),
                FocusStats.empty(), Map.of(), Map.of(), Map.of());
        assertTrue(old.inbox().isEmpty());
        var host = new WorkspaceHost() {};
        assertFalse(host.supportsFollowUp());
        assertFalse(host.supportsFollowUpEditing());
        assertFalse(host.supportsInboxActions());
        var raw = item("a", 1);
        var mark = new InboxMark(true, false, Optional.of(UUID.randomUUID()));
        var marks = new HashMap<>(Map.of(raw.key(), mark));
        var immutable = snapshot(List.of(raw), marks);
        marks.clear();
        assertEquals(mark, immutable.inbox().get(raw.key()));
        assertThrows(UnsupportedOperationException.class, () -> immutable.inbox().clear());
        assertEquals("InboxMark[redacted]", mark.toString());
    }

    @Test
    void archiveAndReadAreOrthogonal() {
        for (boolean read : new boolean[] {false, true}) {
            for (boolean archived : new boolean[] {false, true}) {
                var mark = new InboxMark(read, archived);
                assertEquals(!archived, ACTIVE.matches(mark));
                assertEquals(!archived && !read, UNREAD.matches(mark));
                assertEquals(!archived && read, READ.matches(mark));
                assertEquals(archived, ARCHIVED.matches(mark));
                assertTrue(ALL.matches(mark));
            }
        }
    }

    @Test
    void markReceiptRequiresCorrectScopeRevisionAndNewerVersion() {
        var a = item("a", 1);
        var b = item("b", 1);
        var first = new InboxMark(false, false, Optional.empty(), 3);
        var updated = new InboxMark(true, false, Optional.empty(), 4);
        var change = new InboxActions.Change(a, first, true, false);
        assertTrue(change.accepted(snapshot(List.of(a, b), Map.of(a.key(), updated))));
        assertFalse(change.accepted(snapshot(List.of(a, b), Map.of(b.key(), updated))));
        assertFalse(change.accepted(snapshot(List.of(a), Map.of(a.key(),
                new InboxMark(true, false, Optional.empty(), 3)))));
        assertFalse(change.accepted(snapshot(List.of(item("a", 2), a), Map.of(a.key(), updated))));
        assertFalse(change.accepted(snapshot(List.of(), Map.of(a.key(), updated))));
        assertFalse(new InboxActions.Change(a, new InboxMark(true, false), false, false)
                .accepted(snapshot(List.of(a), Map.of())));
    }

    @Test
    void explicitFollowUpWinsAndLinkedEvidenceIsScoped() {
        var a = item("a", 1);
        var b = item("b", 1);
        var id = UUID.randomUUID();
        var task = new Task(id, "合成任务", Optional.empty(), Task.Status.OPEN, Task.Urgency.BRIEFING,
                Task.Handler.HUMAN, List.of(a.key()));
        var before = new WorkspaceSnapshot(1, List.of(a, b), List.of(task), Map.of());
        assertEquals(Optional.of(id), InboxActions.followUp(before, a.key()));
        assertTrue(InboxActions.followUp(before, b.key()).isEmpty());
        assertFalse(InboxActions.editable(before, task));
        var saved = UUID.randomUUID();
        var after = new WorkspaceSnapshot(2, List.of(a, b), List.of(task), Map.of(), WorkspaceSettings.defaults(),
                FocusStats.empty(), Map.of(), Map.of(), Map.of(), Map.of(a.key(), new InboxMark(true, false, Optional.of(saved))));
        assertEquals(Optional.of(saved), InboxActions.followUp(after, a.key()));
        assertFalse(InboxActions.editable(after, task));
        var editable = snapshot(List.of(a, b), Map.of(a.key(), new InboxMark(true, false, Optional.of(id))));
        assertTrue(InboxActions.editable(editable, task));
    }
}
