package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.desktop.WorkspaceExtensions.Review;
import org.quietcampus.dingtalk.DingTalkInput;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Arrays;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.*;

class PracticeExtensionsTest {
    @TempDir Path root;
    private final Clock clock = Clock.systemUTC();

    private static final PersonalVault.Protection MEMORY = new PersonalVault.Protection() {
        public byte[] protect(byte[] value) { return value.clone(); }
        public byte[] unprotect(byte[] value) { return value.clone(); }
    };

    @Test void liveHostCannotSelectPluginsEvenWithoutANetworkConnection() {
        var sources = WorkspaceApplication.samples();
        try (var db = new PrivateWorkspace(root.resolve("inbox.qc"), new SecretKeySpec(new byte[32], "AES"))) {
            var input = new DingTalkInput(q -> { throw new AssertionError(); }, sources.keySet(), clock,
                    CampusPlugin.Origin.LIVE, clock.instant());
            var sync = new PersonalSync(input, sources.keySet(), db.inbox(), clock);
            try (var host = new PersonalHost(db, root.resolve("local.db"), sources, clock, sync, app -> () -> {})) {
                assertTrue(host.extensions().isEmpty());
                assertFalse(Files.exists(root.resolve("extensions")));
            }
        }
    }

    @Test void selectionIsOneTimeAndBoundToTheReviewedFile() throws Exception {
        var file = Files.writeString(root.resolve("sample.jar"), "first");
        var dir = root.resolve("extensions");
        try (var host = new PracticeExtensions(dir, MEMORY, clock)) {
            var first = host.inspect(file).toCompletableFuture().join();
            var next = host.inspect(file).toCompletableFuture().join();
            assertEquals(first, next);
            assertThrows(CompletionException.class, () -> host.openConfirmed(first).toCompletableFuture().join());
            var copy = new Review(next.fileName(), next.sha256(), next.bytes());
            assertThrows(CompletionException.class, () -> host.openConfirmed(copy).toCompletableFuture().join());
            assertTrue(Files.notExists(dir));
            Files.writeString(file, "other");
            var exception = assertThrows(CompletionException.class,
                    () -> host.openConfirmed(next).toCompletableFuture().join());
            assertInstanceOf(SecurityException.class, exception.getCause());
            Files.writeString(file, "first");
            assertThrows(CompletionException.class, () -> host.openConfirmed(next).toCompletableFuture().join());
            assertTrue(Files.notExists(dir.resolve("extension-demo-v1")));
        }
    }

    @Test void failedInspectionAndClosingInvalidateEarlierApprovals() throws Exception {
        var file = Files.writeString(root.resolve("sample.jar"), "sample");
        var host = new PracticeExtensions(root.resolve("extensions"), MEMORY, clock);
        try (host) {
            var first = host.inspect(file).toCompletableFuture().join();
            assertThrows(CompletionException.class, () -> host.inspect(root.resolve("missing.jar")).toCompletableFuture().join());
            assertThrows(CompletionException.class, () -> host.openConfirmed(first).toCompletableFuture().join());
            assertThrows(CompletionException.class, () -> host.sync().toCompletableFuture().join());
            assertThrows(CompletionException.class, () -> host.prepare("sample.both").toCompletableFuture().join());
        }
        assertThrows(CompletionException.class, () -> host.inspect(file).toCompletableFuture().join());
    }

    @Test void noReplacementKeyOnMissingOrDamagedEnvelope() throws Exception {
        var dir = root.resolve("extensions");
        var key = PracticeKey.obtain(dir, MEMORY);
        assertEquals(key, PracticeKey.obtain(dir, MEMORY));
        assertFalse(Arrays.equals(key.getEncoded(), new byte[32]));
        assertNotEquals(key, PracticeKey.obtain(root.resolve("other"), MEMORY));
        Files.writeString(dir.resolve("extension.dpapi"), "bad");
        assertThrows(IOException.class, () -> PracticeKey.obtain(dir, MEMORY));
        assertEquals("bad", Files.readString(dir.resolve("extension.dpapi")));
        Files.move(dir.resolve("extension.dpapi"), dir.resolve("missing"));
        assertThrows(IOException.class, () -> PracticeKey.obtain(dir, MEMORY));
        assertTrue(Files.notExists(dir.resolve("extension.dpapi")));
    }
}
