package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.domain.Task;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TaskStoreTest {
    private final Task task = new Task(new UUID(0, 1), "合成任务", Optional.empty(), Task.Status.OPEN,
            Task.Urgency.UNASSESSED, Task.Handler.HUMAN, List.of());

    @Test
    void snapshotIsOnlyForAlreadyPersistedTasks() {
        assertThrows(NullPointerException.class, () -> new TaskStore.Snapshot(null, 1));
        assertThrows(IllegalArgumentException.class, () -> new TaskStore.Snapshot(task, -1));
        assertThrows(IllegalArgumentException.class, () -> new TaskStore.Snapshot(task, 0));
        assertEquals(1, new TaskStore.Snapshot(task, 1).version());
        assertEquals(task, new TaskStore.Snapshot(task, Long.MAX_VALUE).task());
    }

    @Test
    void optionalBoundsKeepNanosecondPrecisionAndRejectEmptyIntervals() {
        var lower = Optional.of(Instant.EPOCH.minusNanos(1));
        var upper = Optional.of(Instant.EPOCH);
        var status = Optional.of(Task.Status.NEEDS_CONFIRMATION);
        assertEquals(new TaskStore.Query(Optional.empty(), Optional.empty(), Optional.empty()), TaskStore.Query.all());
        assertEquals(status, new TaskStore.Query(status, Optional.empty(), Optional.empty()).status());
        assertEquals(lower, new TaskStore.Query(status, lower, Optional.empty()).fromInclusive());
        assertEquals(upper, new TaskStore.Query(status, Optional.empty(), upper).untilExclusive());
        assertEquals(lower, new TaskStore.Query(status, lower, upper).fromInclusive());
        assertThrows(IllegalArgumentException.class, () -> new TaskStore.Query(status, lower, lower));
        assertThrows(IllegalArgumentException.class, () -> new TaskStore.Query(status, upper, lower));
        assertThrows(NullPointerException.class, () -> new TaskStore.Query(null, lower, upper));
        assertThrows(NullPointerException.class, () -> new TaskStore.Query(status, null, upper));
        assertThrows(NullPointerException.class, () -> new TaskStore.Query(status, lower, null));
    }

    @Test
    void pageOwnsImmutableEntriesAndDoesNotExposeCursorContentsInDiagnostics() {
        record Token(String value) implements TaskStore.Cursor {}
        var token = new Token("opaque-marker");
        var entry = new TaskStore.Snapshot(task, 2);
        var input = new ArrayList<>(List.of(entry));
        var page = new TaskStore.Page(input, Optional.of(token));
        input.clear();
        assertEquals(List.of(entry), page.entries());
        assertSame(token, page.next().orElseThrow());
        assertThrows(UnsupportedOperationException.class, () -> page.entries().clear());
        assertFalse(page.toString().contains(token.value()));
        assertFalse(page.toString().contains(task.title()));
        assertTrue(new TaskStore.Page(List.of(), Optional.empty()).next().isEmpty());
        assertThrows(NullPointerException.class, () -> new TaskStore.Page(List.of(entry), null));
    }
}
