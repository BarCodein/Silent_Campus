package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.ActionJournal.Entry;
import org.quietcampus.core.ActionJournal.Status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ConcurrentModificationException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.core.ActionJournal.Status.*;
import static org.quietcampus.storage.StorageConcurrencyTest.race;

class PrivateActionJournalTest {
    @TempDir Path dir;

    private static Entry pending(UUID effect) {
        return new Entry(UUID.randomUUID(), effect, UUID.randomUUID(), PENDING);
    }

    @Test
    void pendingUnknownAndFinalBlockAfterRestartWithoutPlaintext() throws Exception {
        var file = dir.resolve("journal.qc");
        var key = PrivateMetadataTest.key();
        var entry = pending(UUID.randomUUID());
        for (var status : new Status[]{PENDING, UNKNOWN, CONFIRMED}) {
            try (var db = new PrivateWorkspace(file, key)) {
                var journal = new PrivateActionJournal(db);
                if (status == PENDING) assertTrue(journal.reserve(entry));
                else entry = journal.transition(entry, status);
            }
            try (var db = new PrivateWorkspace(file, key)) {
                var journal = new PrivateActionJournal(db);
                assertEquals(entry, journal.find(entry.operationId()).orElseThrow());
                assertFalse(journal.reserve(pending(entry.effectKey())));
                assertFalse(journal.reserve(new Entry(entry.operationId(), UUID.randomUUID(), UUID.randomUUID(), PENDING)));
                var disk = Files.readString(file, StandardCharsets.ISO_8859_1);
                assertFalse(disk.contains(entry.binding().toString()) || disk.contains(entry.operationId().toString())
                        || disk.contains(entry.effectKey().toString()) || disk.contains("private_actions"));
            }
        }
    }

    @Test
    void compareEverythingAndOnlyNotSentReleasesEffect() throws Exception {
        try (var db = new PrivateWorkspace(dir.resolve("actions"), PrivateMetadataTest.key())) {
            var journal = new PrivateActionJournal(db);
            var entry = pending(UUID.randomUUID());
            assertThrows(ConcurrentModificationException.class, () -> journal.transition(entry, UNKNOWN));
            assertThrows(ConcurrentModificationException.class,
                    () -> journal.transition(entry.transition(REJECTED), CONFIRMED));
            assertThrows(IllegalArgumentException.class, () -> journal.reserve(entry.transition(UNKNOWN)));
            assertTrue(journal.reserve(entry));
            assertFalse(journal.reserve(entry));
            var wrong = new Entry(entry.operationId(), entry.effectKey(), UUID.randomUUID(), PENDING);
            assertThrows(ConcurrentModificationException.class, () -> journal.transition(wrong, CONFIRMED));
            var released = journal.transition(entry, NOT_SENT);
            assertThrows(IllegalArgumentException.class, () -> journal.transition(released, CONFIRMED));
            assertThrows(ConcurrentModificationException.class, () -> journal.transition(entry, REJECTED));
            assertFalse(journal.reserve(entry));
            var retry = pending(entry.effectKey());
            assertTrue(journal.reserve(retry));
            journal.transition(retry, REJECTED);
            assertFalse(journal.reserve(pending(entry.effectKey())));
        }
    }

    @Test
    void twoAdaptersCannotBothReserveOrConfirm() throws Exception {
        try (var db = new PrivateWorkspace(dir.resolve("race"), PrivateMetadataTest.key())) {
            var one = new PrivateActionJournal(db);
            var two = new PrivateActionJournal(db);
            var first = pending(UUID.randomUUID());
            var second = pending(first.effectKey());
            var won = race(() -> one.reserve(first), () -> two.reserve(second));
            assertNotEquals(won.getFirst(), won.getLast());
            var owner = won.getFirst() ? first : second;
            var outcomes = race(() -> finish(one, owner, REJECTED), () -> finish(two, owner, CONFIRMED));
            assertNotEquals(outcomes.getFirst(), outcomes.getLast());
            assertEquals(outcomes.getFirst() ? REJECTED : CONFIRMED, one.find(owner.operationId()).orElseThrow().status());
        }
    }

    private boolean finish(PrivateActionJournal journal, Entry entry, Status next) {
        try {
            journal.transition(entry, next);
            return true;
        } catch (ConcurrentModificationException conflict) {
            return false;
        }
    }

    @Test
    void diskFailureNeverAcknowledgesAndClosedJournalNeverSaysAbsent() throws Exception {
        var key = PrivateMetadataTest.key();
        var file = dir.resolve("disk");
        var entry = pending(UUID.randomUUID());
        byte[] previous;
        try (var db = new PrivateWorkspace(file, key)) {
            var journal = new PrivateActionJournal(db);
            previous = Files.readAllBytes(file);
            Files.write(file, new byte[]{0});
            assertThrows(IllegalStateException.class, () -> journal.reserve(entry));
            assertThrows(IllegalStateException.class, () -> journal.find(entry.operationId()));
        }
        Files.write(file, previous);
        PrivateActionJournal adapter;
        try (var db = new PrivateWorkspace(file, key)) {
            adapter = new PrivateActionJournal(db);
            assertTrue(adapter.find(entry.operationId()).isEmpty());
        }
        assertThrows(IllegalStateException.class, () -> adapter.find(entry.operationId()));
    }

    @Test
    void capacityFailureRetainsExistingReservationsAndAllowsCompletion() throws Exception {
        try (var db = new PrivateWorkspace(dir.resolve("limit"), PrivateMetadataTest.key())) {
            db.database().write(connection -> {
                try (var seed = connection.prepareStatement("""
                        WITH RECURSIVE ids(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM ids WHERE n<?)
                        INSERT INTO private_actions SELECT id,id,id,'NOT_SENT' FROM
                            (SELECT printf('00000000-0000-0000-0000-%012d',n) AS id FROM ids)""")) {
                    seed.setInt(1, PrivateActionJournal.MAX_ENTRIES - 1);
                    seed.executeUpdate();
                }
                return null;
            });
            var journal = new PrivateActionJournal(db);
            var last = pending(UUID.randomUUID());
            var excess = pending(UUID.randomUUID());
            assertTrue(journal.reserve(last));
            assertFalse(journal.reserve(last));
            assertThrows(IllegalStateException.class, () -> journal.reserve(excess));
            assertTrue(journal.find(excess.operationId()).isEmpty());
            assertEquals(last.transition(CONFIRMED), journal.transition(last, CONFIRMED));
        }
    }
}
