package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.domain.Task.Status.*;

class TaskProcessorTest extends RuleFixture {
    final Instant early = NOW.plusSeconds(900);
    final Instant late = NOW.plusSeconds(12000);
    final MemoryTasks store = new MemoryTasks();
    final TaskProcessor processor = new TaskProcessor(store, RULES);

    @Test
    void noMergingBasedOnSimilarTitleTimeCourseOrMessageIdAlone() {
        var courseOnly = new MessageContext(false, false, true, false, TEACHER.courseId(),
                TEACHER.sentAt(), Optional.empty());
        var otherAccount = new ItemKey(new SourceKey("offline", "b", "class"), A.localId());
        var otherPlugin = new ItemKey(new SourceKey("other", "a", "class"), A.localId());
        for (var key : List.of(A, B, otherAccount, otherPlugin)) {
            assertTrue(processor.process(work(key, 0, "第一次作业", early), courseOnly).changed());
        }
        assertEquals(4, store.tasks.size());
        assertEquals(0, store.pages);
        assertThrows(ConcurrentModificationException.class,
                () -> processor.process(work(A, 1, "第一次作业", early), TEACHER));
        assertEquals(4, store.saves);
    }

    @Test
    void trustedMappingMergesDifferentPlatformsButSeparateCoursesRemainSeparate() {
        var key = new ItemKey(new SourceKey("second", "alias", "group"), "homework");
        var first = processor.process(work(A, 1, "作业一", late), TEACHER).saved().orElseThrow();
        var result = processor.process(work(key, 5, "实验报告一", early), TEACHER);
        assertTrue(result.changed());
        var snapshot = result.saved().orElseThrow();
        assertEquals(2, snapshot.version());
        assertEquals(first.task().id(), snapshot.task().id());
        assertEquals("作业一", snapshot.task().title());
        assertEquals(List.of(A, key), snapshot.task().evidence());
        assertEquals(List.of(early, late), result.deadlineCandidates());
        assertEquals(Optional.of(early), snapshot.task().dueAt());
        assertEquals(NEEDS_CONFIRMATION, snapshot.task().status());
        assertEquals(Task.Handler.HUMAN, snapshot.task().handler());
        var otherCourse = new MessageContext(false, false, true, false, Optional.of("other"),
                TEACHER.sentAt(), TEACHER.trustedTaskId());
        processor.process(work(B, 1, "作业一", early), otherCourse);
        assertEquals(2, store.tasks.size());
        assertThrows(UnsupportedOperationException.class, () -> result.deadlineCandidates().clear());
    }

    @Test
    void newerRevisionCanReconcileEvidenceWithoutDroppingItsPeers() {
        var conflict = conflict();
        var update = processor.process(work(A, 2, "作业一修订", late), EMPTY).saved().orElseThrow();
        assertEquals(conflict.version() + 1, update.version());
        assertEquals(List.of(A, B), update.task().evidence());
        assertEquals(List.of(late), processor.deadlineCandidates(update.task().id()));
        assertEquals(OPEN, update.task().status());
        assertEquals("作业一修订", update.task().title());
        assertThrows(ConcurrentModificationException.class, () -> processor.resolve(conflict, Optional.of(early)));
    }

    @Test
    void oneSourceMayDisagreeWithItsOwnStructuredDateOrLackATime() {
        var ambiguous = new RawItem(A, 1, RawItem.Kind.ASSIGNMENT, "作业", "明天上午十点前交作业",
                NOW, Optional.of(late), RawItem.Progress.UNKNOWN);
        var result = processor.process(ambiguous, TEACHER);
        assertEquals(List.of(late, NOW.plusSeconds(86400)), result.deadlineCandidates());
        assertEquals(NEEDS_CONFIRMATION, result.saved().orElseThrow().task().status());
        var missing = processor.process(messageWith(B, 1, "明天前请提交作业"), EMPTY);
        assertEquals(NEEDS_CONFIRMATION, missing.saved().orElseThrow().task().status());
        assertTrue(missing.saved().get().task().dueAt().isEmpty());
    }

    @Test
    void observedAtIsNotARevisionAndOtherSameVersionChangesAreConflicts() {
        var original = work(A, 7, "作业一", late);
        var first = processor.process(original, EMPTY);
        var reordered = new RawItem(A, original.revision(), original.kind(), original.title(), original.body(),
                NOW.plusSeconds(86400), original.dueAt(), original.progress());
        var replay = processor.process(reordered, EMPTY);
        assertEquals(first.saved(), replay.saved());
        assertFalse(replay.changed());
        assertFalse(processor.process(work(A, 6, "旧版", early), EMPTY).changed());
        assertThrows(RevisionConflictException.class, () -> processor.process(work(A, 7, "作业一", early), EMPTY));
        assertEquals(1, store.saves);
        assertFalse(processor.process(work(A, 8, "作业一", late), EMPTY).changed());
        assertThrows(RevisionConflictException.class, () -> processor.process(work(A, 8, "错误", late), EMPTY));
        assertEquals(1, store.saves);
    }

    @Test
    void cancelledBeforeFirstDeliverySurvivesRestartWithoutCreatingOrRevivingWork() {
        var ignored = processor.process(messageWith(A, 5, "本次作业已取消"), TEACHER);
        assertTrue(ignored.saved().isEmpty());
        var resumed = new TaskProcessor(store, RULES, processor.exportState());
        assertFalse(resumed.process(work(A, 4, "旧版", late), TEACHER).changed());
        assertTrue(store.tasks.isEmpty());
        assertTrue(resumed.process(work(A, 6, "重新发布", late), TEACHER).changed());
        assertEquals(1, store.saves);
    }

    @Test
    void singleWithdrawalDoesNotCancelOtherActiveEvidenceAndUnknownNeverFinishes() {
        conflict();
        var left = processor.process(messageWith(A, 2, "作业已撤回"), TEACHER).saved().orElseThrow().task();
        assertEquals(List.of(A, B), left.evidence());
        assertEquals(Optional.of(late), left.dueAt());
        assertNotEquals(CANCELLED, left.status());
        var gone = processor.process(messageWith(B, 2, "本次作业已取消"), TEACHER).saved().orElseThrow().task();
        assertEquals(CANCELLED, gone.status());
        var revived = processor.process(work(A, 3, "再次发布", early), TEACHER).saved().orElseThrow().task();
        assertNotEquals(COMPLETED, revived.status());
        assertNotEquals(CANCELLED, revived.status());
        var unclear = processor.process(messageWith(A, 4, "收到"), TEACHER).saved().orElseThrow().task();
        assertEquals(NEEDS_CONFIRMATION, unclear.status());
    }

    @Test
    void explicitCompletionCanCloseAnExistingTaskButWillNotCreateOne() {
        var done = new RawItem(A, 2, RawItem.Kind.ASSIGNMENT, "作业", "", NOW,
                Optional.of(early), RawItem.Progress.DONE);
        assertTrue(new TaskProcessor(new MemoryTasks(), RULES).process(done, EMPTY).saved().isEmpty());
        processor.process(work(A, 1, "作业", early), EMPTY);
        assertEquals(COMPLETED, processor.process(done, EMPTY).saved().orElseThrow().task().status());
    }

    @Test
    void manualResolutionIncludingNoDeadlinePersistsAcrossEditsAndRestarts() {
        var pending = conflict();
        var resolved = processor.resolve(pending, Optional.empty());
        assertEquals(OPEN, resolved.task().status());
        assertTrue(resolved.task().dueAt().isEmpty());
        assertEquals(resolved, processor.resolve(pending, Optional.empty()));
        assertThrows(ConcurrentModificationException.class, () -> processor.resolve(pending, Optional.of(early)));
        assertThrows(IllegalArgumentException.class, () -> processor.resolve(resolved, Optional.empty()));
        var encoded = processor.exportState();
        var restored = new TaskProcessor(store, RULES, encoded);
        assertEquals(encoded, restored.exportState());
        var changed = restored.process(work(A, 2, "作业更新", NOW.plusSeconds(300)), TEACHER);
        assertEquals(OPEN, changed.saved().orElseThrow().task().status());
        assertTrue(changed.saved().get().task().dueAt().isEmpty());
        assertEquals(List.of(NOW.plusSeconds(300), late), changed.deadlineCandidates());
    }

    @Test
    void localCompletionAndChosenInstantAreRetainedWithSubsequentSourceEdits() {
        var selected = late.plusNanos(7);
        var resolved = processor.resolve(conflict(), Optional.of(selected));
        new LocalTaskActions(store).setStatus(resolved.task(), COMPLETED);
        var restored = new TaskProcessor(store, RULES, processor.exportState());
        var changed = restored.process(work(B, 2, "作业", early), TEACHER);
        var task = changed.saved().orElseThrow().task();
        assertEquals(COMPLETED, task.status());
        assertEquals(Optional.of(selected), task.dueAt());
        new LocalTaskActions(store).setStatus(task, OPEN);
        var reopened = restored.process(work(A, 2, "作业", early), TEACHER).saved().orElseThrow();
        assertEquals(OPEN, reopened.task().status());
        assertEquals(Optional.of(selected), reopened.task().dueAt());
    }

    @Test
    void failedCommitDoesNotAdvanceEvidenceOrManualChoiceAndRetryWorks() {
        processor.process(work(A, 1, "作业一", early), TEACHER);
        var saved = processor.exportState();
        store.beforeSave = () -> { throw new IllegalStateException("offline"); };
        assertThrows(IllegalStateException.class, () -> processor.process(work(B, 1, "作业一", late), TEACHER));
        assertEquals(saved, processor.exportState());
        store.beforeSave = () -> {};
        var pending = processor.process(work(B, 1, "作业一", late), TEACHER).saved().orElseThrow();
        var conflictState = processor.exportState();
        store.beforeSave = () -> { throw new IllegalStateException("offline"); };
        assertThrows(IllegalStateException.class, () -> processor.resolve(pending, Optional.of(late)));
        assertEquals(conflictState, processor.exportState());
        store.beforeSave = () -> {};
        assertEquals(OPEN, processor.resolve(pending, Optional.of(late)).task().status());
    }

    @Test
    void lostAcknowledgementOfWriteOrResolutionCanBeRetriedWithoutExtraVersions() {
        processor.process(work(A, 1, "作业一", early), TEACHER);
        store.afterSave = () -> { throw new IllegalStateException("ack lost"); };
        assertThrows(IllegalStateException.class, () -> processor.process(work(B, 1, "作业一", late), TEACHER));
        var retry = processor.process(work(B, 1, "作业一", late), TEACHER);
        assertFalse(retry.changed());
        var pending = retry.saved().orElseThrow();
        assertEquals(2, pending.version());
        assertThrows(IllegalStateException.class, () -> processor.resolve(pending, Optional.of(late)));
        assertEquals(3, processor.resolve(pending, Optional.of(late)).version());
        assertEquals(3, store.saves);
    }

    @Test
    void competingEditIsNotOverwrittenAndMissingStateCannotReplaceExistingEvidence() {
        var before = processor.process(work(A, 1, "作业一", early), TEACHER).saved().orElseThrow();
        var original = before.task();
        var manual = new Task(original.id(), "本地修改", Optional.empty(), OPEN, original.urgency(),
                original.handler(), original.evidence());
        store.beforeSave = () -> {
            store.beforeSave = () -> {};
            store.save(manual, before.version());
        };
        assertThrows(ConcurrentModificationException.class, () -> processor.process(work(B, 1, "作业", late), TEACHER));
        assertThrows(ConcurrentModificationException.class, () -> processor.process(work(B, 1, "作业", late), TEACHER));
        assertThrows(ConcurrentModificationException.class, () ->
                new TaskProcessor(store, RULES).process(work(A, 1, "作业一", early), TEACHER));
        assertEquals(manual, store.find(original.id()).orElseThrow().task());
    }

    @Test
    void oldProcessorCannotSilentlyReverseResolutionByAnotherWriter() {
        var pending = conflict();
        var old = new TaskProcessor(store, RULES, processor.exportState());
        var resolved = processor.resolve(pending, Optional.of(late));
        assertThrows(ConcurrentModificationException.class, () -> old.resolve(pending, Optional.of(early)));
        assertThrows(ConcurrentModificationException.class, () -> old.process(work(A, 2, "作业", early), TEACHER));
        assertEquals(resolved, store.find(resolved.task().id()).orElseThrow());
    }

    @Test
    void concurrentProcessingInOneHostKeepsBothEvidenceKeys() throws Exception {
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> processor.process(work(A, 1, "作业一", early), TEACHER));
            var b = executor.submit(() -> processor.process(work(B, 1, "作业二", late), TEACHER));
            assertTrue(a.get(5, TimeUnit.SECONDS).changed());
            assertTrue(b.get(5, TimeUnit.SECONDS).changed());
        }
        assertEquals(1, store.tasks.size());
        var task = store.tasks.values().iterator().next().task();
        assertEquals(NEEDS_CONFIRMATION, task.status());
        assertEquals(2, task.evidence().size());
        assertEquals(Optional.of(early), task.dueAt());
    }

    @Test
    void opaqueStateRejectsCorruptionAndOmitsRawBodyTitleAndAccount() {
        var key = new ItemKey(new SourceKey("offline", "synthetic-account", "scope"), "synthetic-key");
        var item = new RawItem(key, 1, RawItem.Kind.ASSIGNMENT, "synthetic-title", "synthetic-body",
                NOW, Optional.of(early), RawItem.Progress.UNKNOWN);
        var result = processor.process(item, EMPTY);
        String good = processor.exportState();
        var bytes = Base64.getUrlDecoder().decode(good);
        assertFalse(new String(bytes, StandardCharsets.ISO_8859_1).contains("synthetic-"));
        assertFalse(result.toString().contains("synthetic-"));
        bytes[10] ^= 1;
        var corrupt = Base64.getUrlEncoder().encodeToString(bytes);
        for (String state : List.of(corrupt, "", good + "!", good.substring(0, good.length() - 4))) {
            var failure = assertThrows(IllegalArgumentException.class, () -> new TaskProcessor(store, RULES, state));
            assertEquals("Invalid or unsupported task processor state", failure.getMessage());
        }
    }

    private TaskStore.Snapshot conflict() {
        processor.process(work(A, 1, "作业一", early), TEACHER);
        return processor.process(work(B, 1, "作业一", late), TEACHER).saved().orElseThrow();
    }

    private static RawItem messageWith(ItemKey key, int revision, String text) {
        return new RawItem(key, revision, RawItem.Kind.MESSAGE, "群消息", text, NOW,
                Optional.empty(), RawItem.Progress.UNKNOWN);
    }
}
