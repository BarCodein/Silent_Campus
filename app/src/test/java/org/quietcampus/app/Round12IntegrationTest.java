package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.ActionJournal;
import org.quietcampus.desktop.WorkspaceHost.Delegation;
import org.quietcampus.desktop.WorkspaceHost.Delegation.Entry;
import org.quietcampus.desktop.WorkspaceHost.Delegation.Mode;
import org.quietcampus.desktop.WorkspaceHost.Delegation.Summary;
import org.quietcampus.storage.PrivateActionJournal;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.spec.SecretKeySpec;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class Round12IntegrationTest {
    static final Clock NOW = Clock.fixed(Instant.parse("2026-12-31T08:00:00Z"), ZoneOffset.ofHours(8));
    @TempDir Path folder;

    static PersonalHost practice(Path root, Clock clock) {
        var db = new PrivateWorkspace(root.resolve("sample.qc"), new SecretKeySpec(new byte[32], "AES"));
        var sync = WorkspaceApplication.practice(db, clock, NOW.instant().minusSeconds(60));
        return new PersonalHost(db, root.resolve("local.db"), WorkspaceApplication.samples(), clock, sync,
                ignored -> { throw new AssertionError("No real monitor"); }, null);
    }

    private static Summary get(CompletionStage<Summary> stage) throws Exception {
        return stage.toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    private static List<Mode> modes(Summary state) {
        return state.entries().stream().map(Entry::mode).toList();
    }

    @Test void optInRevokeExpireAndRejectForgedPermission() throws Exception {
        try (var host = practice(folder, NOW)) {
            var panel = host.delegation().orElseThrow();
            var rows = get(panel.inspect()).entries();
            assertEquals(List.of(Mode.MANUAL, Mode.MANUAL, Mode.MANUAL), modes(get(panel.simulate())));
            assertEquals(rows.get(0).item().title(), rows.get(2).item().title());
            var fake = new Entry(rows.get(2).item(), Mode.MANUAL, java.util.Optional.empty(), true);
            assertThrows(ExecutionException.class, () -> get(panel.change(fake, true)));
            var added = get(panel.change(rows.getFirst(), true));
            assertThrows(ExecutionException.class, () -> get(panel.change(rows.getFirst(), true)));
            assertEquals(Mode.MANUAL, get(panel.change(added.entries().getFirst(), false)).entries().getFirst().mode());
            get(panel.change(rows.get(1), true));
        }
        try (var host = practice(folder, Clock.offset(NOW, java.time.Duration.ofHours(1)))) {
            var panel = host.delegation().orElseThrow();
            assertEquals(Mode.EXPIRED, get(panel.inspect()).entries().get(1).mode());
            assertEquals(0, get(panel.simulate()).newReports());
        }
    }

    @Test void mixedBatchWithModelEnvelopeAndIndependentReceiptsReportsOnceAcrossRestart() throws Exception {
        var done = List.of(Mode.COMPLETED, Mode.COMPLETED, Mode.MANUAL);
        try (var host = practice(folder, NOW)) {
            var panel = host.delegation().orElseThrow();
            var rows = get(panel.inspect()).entries();
            for (var row : rows) if (row.configurable()) get(panel.change(row, true));
        }
        try (var host = practice(folder, NOW)) {
            Delegation panel = host.delegation().orElseThrow();
            assertEquals(List.of(Mode.ALLOWED, Mode.ALLOWED, Mode.MANUAL), modes(get(panel.inspect())));
            var result = get(panel.simulate());
            assertEquals(done, modes(result));
            assertEquals(2, result.newReports());
            assertEquals(0, get(panel.simulate()).newReports());
            assertThrows(ExecutionException.class, () -> get(panel.change(result.entries().getFirst(), true)));
        }
        try (var host = practice(folder, NOW)) {
            var panel = host.delegation().orElseThrow();
            assertEquals(done, modes(get(panel.inspect())));
            var again = get(panel.simulate());
            assertEquals(done, modes(again));
            assertEquals(0, again.newReports());
        }
    }

    @Test void unsentAndRejectedReturnToManualWhilePendingStaysUncertain() {
        var file = folder.resolve("failed.qc");
        var key = new SecretKeySpec(new byte[32], "AES");
        try (var db = new PrivateWorkspace(file, key)) {
            var panel = new PracticeDelegation(db, NOW);
            var item = panel.inspect().entries().getFirst().item();
            var id = UUID.randomUUID();
            new DelegationStore(db).begin(item.key(),
                    new DelegationStore.Attempt(id, UUID.randomUUID(), 1, item.revision(), item.kind()));
            assertEquals(Mode.MANUAL, panel.inspect().entries().getFirst().mode());
            var journal = new PrivateActionJournal(db);
            var pending = new ActionJournal.Entry(id, UUID.randomUUID(), UUID.randomUUID(), ActionJournal.Status.PENDING);
            assertTrue(journal.reserve(pending));
            assertEquals(Mode.CHECK, panel.inspect().entries().getFirst().mode());
            journal.transition(pending, ActionJournal.Status.REJECTED);
        }
        try (var db = PrivateWorkspace.openExisting(file, key)) {
            var row = new PracticeDelegation(db, NOW).inspect().entries().getFirst();
            assertEquals(Mode.MANUAL, row.mode());
            assertFalse(row.configurable());
        }
    }

    @Test void missingReceiptNeverResubmitsAndLateConfirmationProducesOnlyOneReport() {
        var file = folder.resolve("receipt.qc");
        var key = new SecretKeySpec(new byte[32], "AES");
        var campus = new PracticeCampus(Instant.parse("2026-01-01T08:00:00Z"), false);
        try (var db = new PrivateWorkspace(file, key)) {
            var panel = new PracticeDelegation(db, NOW, campus);
            var entry = panel.inspect().entries().getFirst();
            panel.change(entry, true);
            var pending = panel.simulate(id -> java.util.Optional.empty());
            assertEquals(Mode.CHECK, pending.entries().getFirst().mode());
            assertEquals(0, pending.newReports());
            assertEquals(1, campus.confirmed());
        }
        try (var db = PrivateWorkspace.openExisting(file, key)) {
            var panel = new PracticeDelegation(db, NOW, campus);
            var reads = campus.reads();
            assertEquals(Mode.CHECK, panel.simulate(id -> java.util.Optional.empty()).entries().getFirst().mode());
            var late = panel.simulate();
            assertEquals(Mode.COMPLETED, late.entries().getFirst().mode());
            assertEquals(1, late.newReports());
            assertEquals(0, panel.simulate().newReports());
            assertEquals(1, campus.confirmed());
            assertEquals(reads, campus.reads());
        }
    }
}
