package org.quietcampus.mooc;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class MoocAttemptRecordsTest {
    @Test void equalCountsDoNotHideAChangedBaselineOrProveADispatch() throws Exception {
        var initial = new MoocExercise.Details(1, 2, false, false, false, false);
        var sent = Samples.CLOCK.instant();
        var due = sent.plusSeconds(3600);
        var prior = SpocReceipt.parse(List.of("1","2","40","50","1","2026/12/30 11:00","40"));
        var row = new AtomicReference<>(prior);
        var events = new ArrayList<String>();
        var records = new MoocAttemptRecords(row::get, Samples.CLOCK, (key, value) -> events.add(key + "=" + value));
        records.requireFresh(initial, true, due);
        row.set(SpocReceipt.parse(List.of("1","2","40","50","1","2026/12/30 11:01","40")));
        assertThrows(InputFailure.class, () -> records.requireFresh(initial, true, due));
        assertTrue(events.contains("SPOC_COUNTS_MATCH=0"));
        row.set(prior);
        records.requireFresh(initial, true, due);
        assertTrue(records.confirm(sent).isEmpty());
        assertTrue(events.contains("RECEIPT_RECHECK=2"));
    }
}
