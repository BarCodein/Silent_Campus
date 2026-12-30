package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.CampusRules;
import org.quietcampus.core.TaskProcessor;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ConcurrentModificationException;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.storage.TaskFixture.FIRST;
import static org.quietcampus.storage.TaskFixture.TIME;

class PrivateProcessorTest {
    @TempDir Path dir;
    private static final String LEGACY = "rules.state.v1";

    @Test
    void realProcessorOverOneMiBSurvivesRestartAndBackup() throws Exception {
        var key = PrivateMetadataTest.key();
        var file = dir.resolve("processor");
        var backup = dir.resolve("backup");
        var restore = dir.resolve("restore");
        var rules = new CampusRules(Clock.fixed(TIME, ZoneOffset.UTC));
        var rows = IntStream.range(0, 34000).mapToObj(i -> new RawItem(new ItemKey(FIRST.source(), "test-" + i),
                1, RawItem.Kind.MESSAGE, "合成样本", "", TIME, Optional.empty(), RawItem.Progress.UNKNOWN)).toList();
        String snapshot;
        try (var db = new PrivateWorkspace(file, key)) {
            var processor = new TaskProcessor(db.tasks(), rules);
            assertTrue(db.processorState().isEmpty());
            processor.suppressHistory(rows);
            snapshot = processor.exportState();
            assertTrue(snapshot.length() > 1048576);
            assertThrows(IllegalArgumentException.class, () -> db.putMetadata(LEGACY, snapshot));
            db.putProcessorState(snapshot);
            db.exportBackup(backup);
            assertFalse(Files.readString(file, StandardCharsets.ISO_8859_1).contains(snapshot.substring(0, 64)));
        }
        PrivateWorkspace.restoreBackup(backup, key, restore);
        for (var target : new Path[]{file, restore}) {
            try (var db = new PrivateWorkspace(target, key)) {
                var loaded = new TaskProcessor(db.tasks(), rules, db.processorState().orElseThrow());
                assertEquals(snapshot, loaded.exportState());
                assertFalse(loaded.allowsImmediate(rows.getFirst()));
                assertFalse(loaded.allowsImmediate(rows.getLast()));
            }
        }
    }

    @Test
    void oldSnapshotMigratesOnlyWithSuccessfulWrite() throws Exception {
        var key = PrivateMetadataTest.key();
        var file = dir.resolve("old");
        try (var db = new PrivateWorkspace(file, key)) {
            db.putMetadata(LEGACY, "old-value");
            db.database().write(connection -> {
                try (var sql = connection.createStatement()) {
                    sql.execute("DROP TABLE private_processor");
                    sql.execute("DROP TABLE private_actions");
                }
                return null;
            });
        }
        var original = Files.readAllBytes(file);
        PrivateWorkspace.verifyBackup(file, key);
        try (var db = new PrivateWorkspace(file, key)) {
            assertEquals(Optional.of("old-value"), db.processorState());
            assertArrayEquals(original, Files.readAllBytes(file));
            assertThrows(IllegalArgumentException.class, () -> db.putProcessorState(""));
            assertEquals(1, db.metadataBatch(Set.of()).version());
            db.putProcessorState("新值");
            assertEquals(2, db.metadataBatch(Set.of()).version());
            assertTrue(db.metadata(LEGACY).isEmpty());
            assertThrows(IllegalStateException.class, () -> db.putMetadata(LEGACY, "stale"));
            assertThrows(ConcurrentModificationException.class,
                    () -> db.updateMetadata(1, java.util.Map.of("a", "1"), Set.of()));
        }
        try (var db = new PrivateWorkspace(file, key)) {
            assertEquals(Optional.of("新值"), db.processorState());
            assertTrue(db.metadata(LEGACY).isEmpty());
        }
    }

    @Test
    void invalidUtf8AndCapacityNeverReplacePreviousState() throws Exception {
        var key = PrivateMetadataTest.key();
        try (var db = new PrivateWorkspace(dir.resolve("limit"), key)) {
            db.putProcessorState("previous");
            assertThrows(IllegalArgumentException.class, () -> db.putProcessorState(Character.toString(0xd800)));
            assertThrows(IllegalArgumentException.class,
                    () -> db.putProcessorState("数".repeat(PrivateWorkspace.MAX_PROCESSOR_BYTES / 3 + 1)));
            assertEquals(Optional.of("previous"), db.processorState());
            assertEquals(0, db.metadataBatch(Set.of()).version());
        }
    }

    @Test
    void snapshotFailureDoesNotExposeHalfMigratedState() throws Exception {
        var key = PrivateMetadataTest.key();
        var file = dir.resolve("save");
        var copy = dir.resolve("copy");
        try (var db = new PrivateWorkspace(file, key)) {
            db.putMetadata(LEGACY, "previous");
            db.exportBackup(copy);
            Files.writeString(file, "simulated-damage");
            assertThrows(IllegalStateException.class, () -> db.putProcessorState("next"));
            assertThrows(IllegalStateException.class, db::processorState);
            assertEquals("simulated-damage", Files.readString(file));
        }
        try (var db = new PrivateWorkspace(copy, key)) {
            assertEquals(Optional.of("previous"), db.processorState());
            assertEquals(db.metadata(LEGACY), db.processorState());
        }
    }
}
