package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.LocalGroups;
import org.quietcampus.desktop.WorkspaceSetup;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.dingtalk.DwsDirectory;
import org.quietcampus.storage.PrivateWorkspace;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceEnrollmentTest {
    @TempDir Path root;
    private static final Instant START = Instant.parse("2026-12-30T01:02:03Z");
    private static final Clock CLOCK = Clock.fixed(START, ZoneOffset.UTC);

    private static final class FakeDirectory implements WorkspaceEnrollment.Directory {
        private final DwsDirectory.Option group = new DwsDirectory.Option(UUID.randomUUID(), "虚构班级", DwsBinding.Kind.GROUP);
        private final DwsDirectory.Option peer = new DwsDirectory.Option(UUID.randomUUID(), "合成同学", DwsBinding.Kind.DIRECT);
        private int loads;
        private int resolutions;
        private boolean mismatch;
        private boolean unavailable;

        @Override public List<DwsDirectory.Option> load() {
            loads++;
            if (unavailable) throw new IllegalStateException("sensitive-server-data");
            return List.of(group, peer);
        }

        @Override public Map<UUID, DwsBinding> resolve(List<DwsDirectory.Option> options) {
            resolutions++;
            assertEquals(List.of(peer), options);
            return Map.of(peer.id(), mismatch
                    ? new DwsBinding("org", "student", DwsBinding.Kind.GROUP, "team", "team")
                    : new DwsBinding("org", "student", DwsBinding.Kind.DIRECT, "sample-peer", "sample-chat"));
        }
    }

    private PersonalVault vault() {
        return new PersonalVault(root.resolve("new"), new WindowsProtection());
    }

    @Test void noImplicitDirectoryReadOrAccountCreation() throws Exception {
        var remote = new FakeDirectory();
        var enrollment = new WorkspaceEnrollment(vault(), CLOCK, remote);
        assertEquals(0, remote.loads);
        var choices = enrollment.load().toCompletableFuture().join();
        assertEquals(2, choices.size());
        assertTrue(choices.getLast().direct());
        assertFalse(choices.toString().contains("虚构班级"));
        assertFalse(Files.exists(root.resolve("new")));
        var last = choices.getLast();
        var altered = new WorkspaceSetup.Choice(last.id(), "篡改", true);
        for (var selection : List.of(List.of(altered), List.of(last, last))) {
            assertThrows(CompletionException.class, () -> enrollment.create(selection).toCompletableFuture().join());
        }
        remote.unavailable = true;
        var error = assertThrows(CompletionException.class, () -> enrollment.load().toCompletableFuture().join());
        assertFalse(error.toString().contains("sensitive-server-data"));
        assertThrows(CompletionException.class, () -> enrollment.create(List.of(last)).toCompletableFuture().join());
        assertEquals(0, remote.resolutions);
        assertTrue(vault().load().isEmpty());
    }

    @Test void rejectedDirectoryRecheckDoesNotWriteAnyProfile() throws Exception {
        var remote = new FakeDirectory();
        var enrollment = new WorkspaceEnrollment(vault(), CLOCK, remote);
        var option = enrollment.load().toCompletableFuture().join().getLast();
        remote.mismatch = true;
        assertThrows(CompletionException.class, () -> enrollment.create(List.of(option)).toCompletableFuture().join());
        assertTrue(vault().load().isEmpty());
        assertFalse(Files.exists(root.resolve("new")));
    }

    @Test void explicitEnrollmentPersistsOnlySelectedScopeAndNeverRecreatesLostData() throws Exception {
        var remote = new FakeDirectory();
        var vault = vault();
        var enrollment = new WorkspaceEnrollment(vault, CLOCK, remote);
        var selected = enrollment.load().toCompletableFuture().join().getLast();
        enrollment.create(List.of(selected)).toCompletableFuture().join();
        var profile = vault.load().orElseThrow();
        assertEquals(START, profile.since());
        assertEquals(1, profile.bindings().size());
        var source = profile.bindings().keySet().iterator().next();
        assertEquals("sample-peer", profile.bindings().get(source).targetId());
        try (var db = PrivateWorkspace.openExisting(vault.dataFile(), profile.key())) {
            var labels = new LocalGroups(db.metadata("workspace.labels").orElseThrow());
            assertEquals(Optional.of("合成同学"), labels.labels(source, Optional.empty()).courseAlias());
            assertTrue(db.inbox().items(source).isEmpty());
        }
        assertThrows(CompletionException.class, () -> enrollment.load().toCompletableFuture().join());
        assertEquals(1, remote.loads);
        for (var file : List.of(vault.dataFile(), root.resolve("new/profile.dpapi"))) {
            var stored = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            assertFalse(stored.contains("合成同学"));
            assertFalse(stored.contains("sample-peer"));
        }
        Files.move(vault.dataFile(), root.resolve("held.qc"));
        assertThrows(java.io.IOException.class, vault::load);
        assertThrows(CompletionException.class, () -> enrollment.load().toCompletableFuture().join());
        assertEquals(1, remote.loads);
        assertTrue(Files.notExists(vault.dataFile()));
    }

    @Test void executableIsNeverSelectedFromUnrelatedWorkingDirectory() throws Exception {
        var classes = root.resolve("project/app/target-app/classes");
        var cli = root.resolve("project/.local/dws-p0/dws.exe");
        var local = root.resolve("user");
        Files.createDirectories(cli.getParent());
        Files.createFile(cli);
        var safe = local.resolve("QuietCampus/Tools/dws.exe");
        assertEquals(safe, DwsLocation.resolve(null, local, classes));
        Files.createDirectories(root.resolve("project/tools"));
        Files.createFile(root.resolve("project/tools/dev.ps1"));
        assertEquals(cli, DwsLocation.resolve(null, local, classes));
        assertEquals(safe, DwsLocation.resolve(null, local, root.resolve("install/app.jar")));
        assertEquals(cli, DwsLocation.resolve(cli.toString(), local, root.resolve("install/app.jar")));
        assertThrows(IllegalArgumentException.class, () -> DwsLocation.resolve("./dws.exe", local, classes));
        assertThrows(IllegalArgumentException.class, () -> DwsLocation.resolve(root.resolve("other.exe").toString(),
                local, classes));
    }
}
