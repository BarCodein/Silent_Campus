package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.core.LocalTaskEditor;
import org.quietcampus.desktop.WorkspaceStudy;
import org.quietcampus.desktop.WorkspaceStudy.Draft;
import org.quietcampus.desktop.WorkspaceStudy.Paper;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class StudyDraftStoreTest {
    private static final Draft DEMO = new Draft("笔记", "private-sample-731 $\\sqrt{2}$",
            Paper.RULED, true, "[填空] 1+2 = ____", List.of("3"));
    private static final Draft EDIT = new Draft("笔记", "new content", Paper.GRID, false, "", List.of());
    private static final Optional<UUID> PAD = Optional.empty();
    private final SecretKeySpec secret = new SecretKeySpec(new byte[32], "AES");
    @TempDir Path folder;

    private PrivateWorkspace open() {
        return new PrivateWorkspace(folder.resolve("practice.qc"), secret);
    }

    @Test void olderNotebookRetainsQuizAndPaperWhenAddingARequirementsList() throws Exception {
        var data = new java.io.ByteArrayOutputStream();
        String key = "study.notebook.scratch";
        try (var out = new java.io.DataOutputStream(data)) {
            out.writeByte(1);
            out.writeUTF(key);
            out.writeLong(15);
            out.writeUTF(DEMO.title());
            out.writeUTF(DEMO.body());
            out.writeUTF(DEMO.paper().name());
            out.writeBoolean(DEMO.handwriting());
            out.writeUTF(DEMO.questions());
            out.writeByte(1);
            out.writeUTF("3");
        }
        var next = new Draft(DEMO.title(), DEMO.body(), DEMO.paper(), true, DEMO.questions(), DEMO.answers(),
                "报告的要求", List.of("步骤", "数据来源"));
        try (var db = open()) {
            db.putMetadata(key, java.util.Base64.getEncoder().encodeToString(data.toByteArray()));
            var notes = new StudyDraftStore(db);
            assertEquals(DEMO, notes.read(PAD).draft().orElseThrow());
            assertEquals(16, notes.save(PAD, 15, next).version());
            assertThrows(ConcurrentModificationException.class, () -> notes.save(PAD, 15, DEMO));
        }
        try (var db = open()) {
            assertEquals(next, new StudyDraftStore(db).read(PAD).draft().orElseThrow());
        }
    }

    @Test void invalidOrDuplicateChecksCannotBeSaved() {
        for (var items : List.of(List.of(" "), List.of("a", "a"), List.of("x".repeat(129)))) {
            assertThrows(IllegalArgumentException.class,
                    () -> new Draft("", "", Paper.RULED, true, "", List.of(), "报告", items));
        }
        assertThrows(IllegalArgumentException.class,
                () -> new Draft("", "", Paper.RULED, true, "", List.of(), "", List.of("x")));
    }

    @Test void encryptedSaveIsIdempotentAcrossRestartAndNeverFinishesATask() throws Exception {
        var id = Optional.of(UUID.randomUUID());
        try (var db = open()) {
            var notes = new StudyDraftStore(db);
            assertEquals(WorkspaceStudy.Snapshot.empty(), notes.read(PAD));
            assertThrows(IllegalArgumentException.class, () -> notes.save(id, 0, DEMO));
            var task = new LocalTaskEditor(db.tasks()).create(id.get(), "练习", Optional.empty());
            var first = notes.save(id, 0, DEMO);
            assertEquals(1, first.version());
            assertEquals(first, notes.save(id, 0, DEMO));
            assertEquals(first, notes.save(id, 1, DEMO));
            assertEquals(1, notes.save(PAD, 0, EDIT).version());
            assertEquals(task, db.tasks().find(id.get()).orElseThrow());
        }
        var bytes = Files.readAllBytes(folder.resolve("practice.qc"));
        assertFalse(new String(bytes, StandardCharsets.ISO_8859_1).contains("private-sample-731"));
        try (var db = open()) {
            assertEquals(DEMO, new StudyDraftStore(db).read(id).draft().orElseThrow());
            assertEquals(EDIT, new StudyDraftStore(db).read(PAD).draft().orElseThrow());
        }
    }

    @Test void staleEditsFailWithoutLosingPriorRevisionOrOtherMetadata() {
        try (var db = open()) {
            var notes = new StudyDraftStore(db);
            notes.save(PAD, 0, DEMO);
            db.putMetadata("other", "untouched");
            assertThrows(ConcurrentModificationException.class, () -> notes.save(PAD, 0, EDIT));
            var next = notes.save(PAD, 1, EDIT);
            assertEquals(2, next.version());
            assertThrows(ConcurrentModificationException.class, () -> notes.save(PAD, 1, DEMO));
            assertEquals(next, notes.read(PAD));
            assertEquals("untouched", db.metadata("other").orElseThrow());
        }
    }

    @Test void brokenOrMisdirectedNotebookIsNotSilentlyReplaced() {
        try (var db = open()) {
            var notes = new StudyDraftStore(db);
            var id = UUID.randomUUID();
            new LocalTaskEditor(db.tasks()).create(id, "练习", Optional.empty());
            notes.save(PAD, 0, DEMO);
            var value = db.metadata("study.notebook.scratch").orElseThrow();
            db.putMetadata("study.notebook." + id, value);
            assertThrows(IllegalStateException.class, () -> notes.read(Optional.of(id)));
            db.putMetadata("study.notebook.scratch", "invalid");
            assertThrows(IllegalStateException.class, () -> notes.save(PAD, 0, EDIT));
            assertEquals("invalid", db.metadata("study.notebook.scratch").orElseThrow());
        }
    }

    @Test void unicodeAtMaximumLengthRoundTripsInsideOneSlot() {
        try (var db = open()) {
            var notes = new StudyDraftStore(db);
            var large = new Draft("学".repeat(120), "汉".repeat(20000), Paper.PLAIN, false,
                    "字".repeat(20000), java.util.Collections.nCopies(40, "答".repeat(2000)));
            notes.save(PAD, 0, large);
            assertEquals(large, notes.read(PAD).draft().orElseThrow());
        }
    }

    @Test void productionWorkspaceDoesNotAcquireTheOfflineStudyCapability() {
        var clock = Clock.systemUTC();
        var db = open();
        var sync = PersonalSync.messages(q -> { throw new AssertionError("No sync"); },
                WorkspaceApplication.samples().keySet(), db, clock, CampusPlugin.Origin.LIVE, clock.instant(), null);
        try (var host = new PersonalHost(db, folder.resolve("state.db"), WorkspaceApplication.samples(),
                clock, sync, onApp -> () -> {})) {
            assertTrue(host.study().isEmpty());
        }
    }

    @Test void studyCallsAreSerializedAndRejectSavesAfterHostShutdown() throws Exception {
        var clock = Clock.systemUTC();
        var db = open();
        var sync = WorkspaceApplication.practice(db, clock, clock.instant().minusSeconds(60));
        WorkspaceStudy study;
        try (var host = new PersonalHost(db, folder.resolve("state.db"), WorkspaceApplication.samples(),
                clock, sync, onApp -> () -> {})) {
            study = host.study().orElseThrow();
            var first = study.save(PAD, 0, DEMO);
            var second = study.save(PAD, 0, EDIT);
            assertEquals(1, first.toCompletableFuture().get(5, TimeUnit.SECONDS).version());
            assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> second.toCompletableFuture().get(5, TimeUnit.SECONDS));
            assertEquals(DEMO, study.load(PAD).toCompletableFuture().get(5, TimeUnit.SECONDS).draft().orElseThrow());
        }
        assertTrue(study.save(PAD, 1, EDIT).toCompletableFuture().isCompletedExceptionally());
    }

    @Test void structuredSheetReopensWithItsOriginalOptionIdsAndWithoutWriteAccess() throws Exception {
        var clock = Clock.systemUTC();
        for (int step = 0; step < 2; step++) {
            var db = open();
            var sync = WorkspaceApplication.practice(db, clock, clock.instant().minusSeconds(60));
            try (var host = new PersonalHost(db, folder.resolve("state.db"), WorkspaceApplication.samples(),
                    clock, sync, onApp -> () -> {})) {
                var study = host.study().orElseThrow();
                var review = study.sampleQuiz().orElseThrow().read().toCompletableFuture().get(5, TimeUnit.SECONDS);
                if (step == 0) {
                    var selections = review.questions().stream()
                            .map(org.quietcampus.core.StudyQuiz::suggest).map(s -> s.answer().orElse("")).toList();
                    assertEquals(List.of("C", "BD", "B", "7.75", ""), selections);
                    var typed = new Draft("", "", Paper.RULED, true, org.quietcampus.core.StudyQuiz.format(review.questions()),
                            selections, "", List.of(), Optional.of(review.fingerprint()));
                    study.save(PAD, 0, typed).toCompletableFuture().get(5, TimeUnit.SECONDS);
                } else {
                    var draft = study.load(PAD).toCompletableFuture().get(5, TimeUnit.SECONDS).draft().orElseThrow();
                    var mapped = review.reviewSaved(draft.quizFingerprint().orElseThrow(),
                            org.quietcampus.core.StudyQuiz.parse(draft.questions()), draft.answers());
                    assertEquals(List.of("c-456"), mapped.get(0).selectedIds());
                    assertEquals(List.of("c-480", "c-314"), mapped.get(1).selectedIds());
                    assertEquals(List.of("c-601"), mapped.get(2).selectedIds());
                    assertEquals(Optional.of("7.75"), mapped.get(3).text());
                    assertFalse(mapped.get(4).filled());
                }
                assertEquals(0, db.health().actions());
            }
        }
    }
}
