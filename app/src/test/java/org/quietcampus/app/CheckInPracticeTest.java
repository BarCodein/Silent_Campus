package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.ActionJournal;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.dingtalk.GroupCheckIn.*;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.spec.SecretKeySpec;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.app.CheckInPractice.Scenario.*;

class CheckInPracticeTest {
    @Test void smokeUsesOnlyTheIsolatedSyntheticRoute() throws Exception {
        Main.main(new String[]{"--checkin-smoke"});
    }

    @Test void rejectedIsFinalEvenWhenAnotherSummaryArrives() throws Exception {
        assertEquals(new CheckInPractice.Result(1, ActionJournal.Status.REJECTED, true),
                CheckInPractice.exercise(DECLINED));
    }

    @Test void lostResponseAllowsAReadOnlyReconciliationAfterReopen() throws Exception {
        assertEquals(new CheckInPractice.Result(1, ActionJournal.Status.CONFIRMED, true),
                CheckInPractice.exercise(LOST_RESPONSE));
    }

    @Test void noReceiptDoesNotInferSuccessOrReleaseTheWindow() throws Exception {
        assertEquals(new CheckInPractice.Result(1, ActionJournal.Status.UNKNOWN, true),
                CheckInPractice.exercise(NO_RECEIPT));
    }

    @Test void restartImmediatelyAfterReservationCannotSpendTheSameWindowTwice(@TempDir Path dir) {
        var key = new SecretKeySpec(new byte[32], "AES");
        var dbFile = dir.resolve("test.qc");
        var now = Instant.parse("2026-01-01T08:00:00Z");
        var source = new SourceKey("dingtalk", "alias", "class");
        var owner = new DwsBinding("org", "user", DwsBinding.Kind.GROUP, "group", "group");
        var permit = new Permit(UUID.randomUUID(), source, owner, now.minusSeconds(30), now.plusSeconds(30));
        var card = new ItemKey(source, "a|b:c");
        var activity = new Activity(owner, card, 1, UUID.randomUUID(), now.minusSeconds(2), now.plusSeconds(5));
        var attempt = new Attempt(permit.id(), UUID.randomUUID(), activity, now);
        try (var db = new PrivateWorkspace(dbFile, key)) {
            assertTrue(new CheckInLedger(db, permit).reserve(attempt));
        }
        try (var db = PrivateWorkspace.openExisting(dbFile, key)) {
            var store = new CheckInLedger(db, permit);
            assertEquals(attempt, store.previous().orElseThrow());
            assertFalse(store.reserve(attempt));
            var fresh = new Permit(UUID.randomUUID(), source, owner, permit.from(), permit.until());
            var changed = new CheckInLedger(db, fresh);
            assertThrows(IllegalStateException.class, changed::previous);
            assertFalse(changed.reserve(new Attempt(fresh.id(), UUID.randomUUID(), activity, now)));
        }
    }
}
