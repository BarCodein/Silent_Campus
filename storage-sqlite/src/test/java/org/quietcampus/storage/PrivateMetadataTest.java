package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import java.nio.file.Path;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PrivateMetadataTest {
    @TempDir Path dir;

    static SecretKey key() throws Exception {
        var generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        return generator.generateKey();
    }

    @Test
    void updatesAndDeletesAtomicallyWithLegacyAccessAndReopen() throws Exception {
        var file = dir.resolve("data.qc");
        var key = key();
        try (var w = new PrivateWorkspace(file, key)) {
            var keys = Set.of("a", "b", "c");
            assertEquals(0, w.metadataBatch(keys).version());
            w.putMetadata("a", "one");
            assertThrows(ConcurrentModificationException.class, () -> w.updateMetadata(0, Map.of("b", "two"), Set.of("a")));
            assertEquals(2, w.updateMetadata(1, Map.of("b", "two", "c", "three"), Set.of("a")));
            assertTrue(w.metadata("a").isEmpty());
            assertEquals(2, w.updateMetadata(2, Map.of("b", "two"), Set.of("missing")));
            assertThrows(IllegalArgumentException.class, () -> w.updateMetadata(2, Map.of("a", "a"), Set.of("a")));
            assertThrows(IllegalArgumentException.class, () -> w.updateMetadata(2,
                    Map.of("a", "a", "d", "x".repeat(1048577)), Set.of("c")));
            assertEquals(Map.of("b", "two", "c", "three"), w.metadataBatch(keys).values());
        }
        try (var w = new PrivateWorkspace(file, key)) {
            assertEquals(2, w.metadataBatch(Set.of()).version());
            assertEquals(Optional.of("three"), w.metadata("c"));
            assertFalse(w.metadataBatch(Set.of("b")).toString().contains("two"));
        }
    }

    @Test
    void prefixCursorIsLiteralScopedAndInvalidatedByCompetingWriter() throws Exception {
        var file = dir.resolve("data.qc");
        var key = key();
        try (var w = new PrivateWorkspace(file, key)) {
            var values = Map.of("p_b", "hidden", "p_", "hidden", "p_a", "hidden", "pXa", "other");
            w.updateMetadata(0, values, Set.of());
            var page = w.metadataPage("p_", Optional.empty(), 2);
            assertEquals(List.of("p_", "p_a"), List.copyOf(page.values().keySet()));
            assertThrows(UnsupportedOperationException.class, () -> page.values().clear());
            assertFalse(page.toString().contains("hidden"));
            assertEquals(Map.of("p_b", "hidden"), w.metadataPage("p_", page.next(), 1).values());
            assertThrows(IllegalArgumentException.class, () -> w.metadataPage("", page.next(), 1));
            var results = StorageConcurrencyTest.race(() -> update(w, "first"), () -> update(w, "second"));
            assertNotEquals(results.getFirst(), results.getLast());
            assertThrows(ConcurrentModificationException.class, () -> w.metadataPage("p_", page.next(), 1));
            assertEquals(2, w.metadataBatch(Set.of()).version());
        }
    }

    private boolean update(PrivateWorkspace workspace, String value) {
        try {
            workspace.updateMetadata(1, Map.of("state", value), Set.of("p_b"));
            return true;
        } catch (ConcurrentModificationException conflict) {
            return false;
        }
    }
}
