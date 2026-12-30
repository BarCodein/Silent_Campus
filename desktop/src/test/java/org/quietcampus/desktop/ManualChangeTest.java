package org.quietcampus.desktop;

import org.junit.jupiter.api.Test;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ManualChangeTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Task FINISHED = new Task(new UUID(1, 1), "合成任务",
            Optional.of(Instant.parse("2026-12-30T10:00:37Z")), Task.Status.COMPLETED,
            Task.Urgency.BRIEFING, Task.Handler.HUMAN, List.of());

    @Test
    void exactOriginalSecondsSurviveAndBlankExplicitlyClearsDeadline() {
        var sameDate = ManualChange.showDate(FINISHED, ZONE);
        var edit = ManualChange.prepare(FINISHED, " 修改标题 ", sameDate, ZONE, false);
        assertEquals("修改标题", edit.title());
        assertEquals(FINISHED.dueAt(), edit.dueAt());
        assertEquals(FINISHED.id(), edit.id());
        assertTrue(ManualChange.prepare(FINISHED, "修改", " ", ZONE, false).dueAt().isEmpty());
        assertFalse(edit.toString().contains(edit.title()));
    }

    @Test
    void invalidCalendarAndOffsetAmbiguityAreRejected() {
        var ny = ZoneId.of("America/New_York");
        for (var invalid : List.of("2026-03-08 02:10", "2026-11-01 01:10", "2026-02-29 06:00", "2026-01-01 24:00")) {
            assertThrows(IllegalArgumentException.class, () -> ManualChange.prepare(null, "样本", invalid, ny, false));
        }
        var a = ManualChange.prepare(null, "任务", "2026-12-30 18:00", ZONE, false);
        var b = ManualChange.prepare(null, "任务", "2026-12-30 18:00", ZONE, false);
        assertNotEquals(a.id(), b.id());
        assertEquals(Instant.parse("2026-12-30T10:00:00Z"), a.dueAt().orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> ManualChange.prepare(null, "  ", "", ZONE, false));
    }

    @Test
    void cancellationPreservesOriginalFieldsAndCannotApplyToPlatformEvidence() {
        var change = ManualChange.prepare(FINISHED, "忽略", "", ZONE, true);
        var cancelled = new Task(FINISHED.id(), FINISHED.title(), FINISHED.dueAt(), Task.Status.CANCELLED,
                FINISHED.urgency(), FINISHED.handler(), List.of());
        assertTrue(change.confirmed(new WorkspaceSnapshot(2, List.of(), List.of(cancelled), Map.of())));
        assertFalse(change.confirmed(new WorkspaceSnapshot(2, List.of(), List.of(FINISHED), Map.of())));
        assertFalse(ManualChange.editable(cancelled));
        var sourced = new Task(FINISHED.id(), FINISHED.title(), FINISHED.dueAt(), FINISHED.status(),
                FINISHED.urgency(), FINISHED.handler(), List.of(new ItemKey(new SourceKey("local", "a", "b"), "key")));
        assertThrows(IllegalArgumentException.class, () -> ManualChange.prepare(sourced, "修改", "", ZONE, false));
    }
}
