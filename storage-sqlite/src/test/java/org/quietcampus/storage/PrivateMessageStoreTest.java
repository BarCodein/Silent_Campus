package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.RevisionConflictException;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.PrivateMessageStore.Facts;
import org.quietcampus.storage.PrivateMessageStore.Message;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class PrivateMessageStoreTest {
    @TempDir Path root;
    private final SecretKeySpec key = new SecretKeySpec(new byte[32], "AES");
    private static final SourceKey A = new SourceKey("sample", "user", "a");
    private static final SourceKey B = new SourceKey("sample", "user", "b");
    private static final Instant SENT = Instant.parse("2026-10-05T15:57:00Z");
    private static final Instant NOW = SENT.plusSeconds(600);
    private static final Facts UNKNOWN = new Facts(SENT, Optional.empty(), Optional.empty(), Optional.empty());
    private static final Facts KNOWN = new Facts(SENT, Optional.of(false), Optional.of(true),
            Optional.of("sample-private-sender"));

    private static SourceState next(int n) {
        return new SourceState(n, Optional.of("page-" + n), SourceState.Status.CURRENT, Optional.of(NOW));
    }

    private static Message row(SourceKey source, String id, long revision, Facts facts) {
        return new Message(new RawItem(new ItemKey(source, id), revision, RawItem.Kind.MESSAGE,
                "通知", "模拟资料", NOW, Optional.empty(), RawItem.Progress.UNKNOWN), facts);
    }

    @Test void encryptedFactsAreBoundToTheWholeKeyAndSurviveReopenAndBackup() throws Exception {
        var path = root.resolve("inbox.qc");
        var backup = root.resolve("copy.qc");
        var first = row(A, "1", 1, KNOWN);
        var other = row(B, "1", 1, UNKNOWN);
        try (var db = new PrivateWorkspace(path, key)) {
            var store = new PrivateMessageStore(db);
            store.commit(A, next(1), List.of(first));
            store.commit(B, next(1), List.of(other));
            db.exportBackup(backup);
        }
        for (var file : List.of(path, backup)) {
            assertFalse(new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1)
                    .contains(KNOWN.senderAlias().orElseThrow()));
            try (var db = PrivateWorkspace.openExisting(file, key)) {
                var store = new PrivateMessageStore(db);
                assertEquals(KNOWN, store.history(A).facts().get(first.item().key()));
                assertEquals(UNKNOWN, store.history(B).facts().get(other.item().key()));
                assertEquals(List.of(first.item()), store.history(A).items());
                assertEquals(next(1), db.inbox().state(A));
            }
        }
    }

    @Test void coalescesPartialEvidenceAndRejectsContradictionsBeforeAdvancing() throws Exception {
        var path = root.resolve("messages.qc");
        var known = row(A, "one", 7, KNOWN);
        var unknown = row(A, "one", 7, UNKNOWN);
        try (var db = new PrivateWorkspace(path, key)) {
            var store = new PrivateMessageStore(db);
            store.commit(A, next(1), List.of(unknown));
            store.commit(A, next(2), List.of(known));
            store.commit(A, next(3), List.of(unknown));
            var conflict = new Facts(SENT, Optional.of(true), Optional.empty(), Optional.empty());
            assertThrows(RevisionConflictException.class, () -> store.commit(A, next(4), List.of(
                    row(A, "two", 2, KNOWN), row(A, "one", 9, UNKNOWN), row(A, "one", 7, conflict))));
            assertThrows(ConcurrentModificationException.class,
                    () -> store.commit(A, next(1), List.of(row(A, "foreign", 1, KNOWN))));
        }
        try (var db = PrivateWorkspace.openExisting(path, key)) {
            var history = new PrivateMessageStore(db).history(A);
            assertEquals(next(3), db.inbox().state(A));
            assertEquals(List.of(known.item()), history.items());
            assertEquals(KNOWN, history.facts().get(known.item().key()));
        }
    }

    @Test void staleReplayCannotRelabelAnEditedMessageAndLegacyUpdatesHideOldContext() {
        try (var db = new PrivateWorkspace(root.resolve("recent.qc"), key)) {
            var store = new PrivateMessageStore(db);
            var edit = row(A, "one", 8, UNKNOWN);
            var older = row(A, "one", 4, KNOWN);
            store.commit(A, next(1), List.of(edit, older));
            store.commit(A, next(2), List.of(older));
            assertEquals(UNKNOWN, store.history(A).facts().get(edit.item().key()));
            db.inbox().commit(A, next(3), List.of(row(A, "one", 9, UNKNOWN).item()));
            assertTrue(store.history(A).facts().isEmpty());
            assertThrows(IllegalArgumentException.class, () -> store.commit(B, next(1), List.of(edit)));
            assertEquals(SourceState.initial(), db.inbox().state(B));
        }
    }

    @Test void openingAnEarlierPrivateSnapshotPreservesRowsWithoutInventingMetadata() {
        var file = root.resolve("early.qc");
        var item = row(A, "one", 2, KNOWN);
        try (var db = new PrivateWorkspace(file, key)) {
            db.inbox().commit(A, next(1), List.of(item.item()));
            db.database().write(connection -> {
                try (var statement = connection.createStatement()) {
                    statement.execute("DROP TABLE private_message_facts");
                }
                return null;
            });
        }
        try (var db = PrivateWorkspace.openExisting(file, key)) {
            var store = new PrivateMessageStore(db);
            assertEquals(List.of(item.item()), store.history(A).items());
            assertTrue(store.history(A).facts().isEmpty());
            store.commit(A, next(2), List.of(item));
            assertEquals(KNOWN, store.history(A).facts().get(item.item().key()));
        }
    }
}
