package org.quietcampus.mooc;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.api.QuizInput;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.InputFailure.Reason.*;
import static org.quietcampus.mooc.MoocSource.*;
import static org.quietcampus.mooc.Samples.*;

class MoocPluginTest {
    private final Samples data = new Samples();
    private final MoocPlugin plugin = data.plugin();

    static void invalid(Executable call) {
        assertEquals(INVALID_DATA, assertThrows(InputFailure.class, call).reason());
    }

    @Test void dualEntryResumesInEitherOrderAcrossTwoRestarts() throws Exception {
        var a = plugin.pull(MAIN.source(), Optional.empty());
        var b = plugin.pull(SYNC.source(), Optional.empty());
        for (var page : List.of(a, b)) {
            assertFalse(page.hasMore());
            assertEquals(12, page.items().size());
            assertEquals(6, page.items().stream().filter(i -> i.kind() == RawItem.Kind.QUIZ).count());
            assertEquals(6, page.items().stream().filter(i -> i.kind() == RawItem.Kind.ASSIGNMENT).count());
        }
        assertTrue(a.items().stream().allMatch(i -> i.progress() == RawItem.Progress.UNKNOWN));
        assertTrue(b.items().stream().allMatch(i -> i.progress() == RawItem.Progress.DONE));
        assertNotEquals(a.nextCursor(), b.nextCursor());
        for (int i = 0; i < 2; i++) {
            var fresh = new Samples();
            var main = fresh.pages.get(MAIN);
            fresh.pages.put(MAIN, new Snapshot(MAIN, List.of(), 8, true, main.rows().reversed()));
            var restarted = fresh.plugin();
            assertEquals(b, restarted.pull(SYNC.source(), b.nextCursor()));
            assertEquals(a, restarted.pull(MAIN.source(), a.nextCursor()));
            assertEquals(Optional.of(8L), fresh.resumes.get(MAIN));
            assertEquals(Optional.of(3L), fresh.resumes.get(SYNC));
        }
        invalid(() -> plugin.pull(SYNC.source(), a.nextCursor()));
        data.failed = SYNC;
        assertEquals(LOGIN_REQUIRED, assertThrows(InputFailure.class,
                () -> plugin.pull(SYNC.source(), b.nextCursor())).reason());
        assertEquals(a, plugin.pull(MAIN.source(), a.nextCursor()));
        data.failure = UNAVAILABLE;
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class,
                () -> plugin.pull(SYNC.source(), b.nextCursor())).reason());
        data.failed = null;
        assertEquals(b, plugin.pull(SYNC.source(), b.nextCursor()));
        data.pages.put(SYNC, dozen(SYNC, 2, Receipt.UNKNOWN));
        invalid(() -> plugin.pull(SYNC.source(), b.nextCursor()));
    }

    @Test void independentTermAndAccountNeverShareIdentity() throws Exception {
        var other = new Binding(new SourceKey("mooc", "second", "class-a"), Entry.MOOC, "course", "term", "term");
        var independent = new Binding(new SourceKey("mooc", "sample", "class-c"),
                Entry.SPOC, "campus", "independent", "independent");
        data.pages.put(other, dozen(other, 8, Receipt.CONFIRMED));
        data.pages.put(independent, dozen(independent, 8, Receipt.UNKNOWN));
        invalid(() -> plugin.pull(other.source(), Optional.empty()));
        var expanded = data.plugin();
        var page = expanded.pull(MAIN.source(), Optional.empty());
        for (var binding : List.of(other, independent)) {
            var separate = expanded.pull(binding.source(), Optional.empty());
            assertEquals(12, separate.items().size());
            assertTrue(separate.items().stream().noneMatch(i -> page.items().stream()
                    .anyMatch(j -> j.key().equals(i.key()))));
            invalid(() -> expanded.pull(binding.source(), page.nextCursor()));
        }
    }

    @Test void rejectIncompleteConflictingOrUnidentifiedPages() throws Exception {
        for (var bad : List.of(new Snapshot(SYNC, List.of("term", "other"), 9, true, List.of()),
                new Snapshot(SYNC, List.of(), 9, true, List.of()),
                new Snapshot(SYNC, List.of("term"), 9, false, List.of()), data.pages.get(MAIN))) {
            data.pages.put(SYNC, bad);
            invalid(() -> plugin.pull(SYNC.source(), Optional.empty()));
        }
        data.rows(quiz(), row("", Stage.SUBMISSION, Receipt.UNKNOWN, 1, Access.UNKNOWN, null));
        invalid(() -> plugin.pull(MAIN.source(), Optional.empty()));
        data.rows(quiz(), row("quiz-7", Stage.SUBMISSION, Receipt.CONFIRMED, 2, Access.UNKNOWN, null));
        invalid(() -> plugin.pull(MAIN.source(), Optional.empty()));
        data.rows();
        assertTrue(plugin.pull(MAIN.source(), Optional.empty()).items().isEmpty());
    }

    @Test void duplicatesAndReschedulingPreserveStageIdentity() throws Exception {
        data.rows(quiz(), quiz());
        var first = plugin.pull(MAIN.source(), Optional.empty());
        assertEquals(1, first.items().size());
        var old = first.items().getFirst();
        data.rows(row("quiz-7", Stage.SUBMISSION, Receipt.UNKNOWN, 3, Access.ENDED_PASSIVE, "preview-b"),
                row("work", Stage.SUBMISSION, Receipt.CONFIRMED, 2, Access.ENDED_PASSIVE, "p"),
                row("work", Stage.PEER_REVIEW, Receipt.OUTSTANDING, 2, Access.ENDED_PASSIVE, "p"));
        var updated = plugin.pull(MAIN.source(), first.nextCursor()).items();
        assertEquals(3, updated.size());
        assertEquals(RawItem.Progress.OPEN, updated.get(0).progress());
        assertTrue(plugin.locate(updated.get(0)).isEmpty());
        assertEquals(RawItem.Progress.DONE, updated.get(1).progress());
        assertEquals(old.key(), updated.getLast().key());
        assertNotEquals(old.dueAt(), updated.getLast().dueAt());
        assertEquals(3, updated.getLast().revision());
        invalid(() -> plugin.locate(old));
    }

    @Test void noDiscoveryForUnsafeOrUnboundPreview() throws Exception {
        for (Access access : Access.values()) {
            data.rows(row("quiz-7", Stage.SUBMISSION, Receipt.UNKNOWN, 2, access,
                    access == Access.ENDED_PASSIVE ? null : "preview-a"));
            var item = plugin.pull(MAIN.source(), Optional.empty()).items().getFirst();
            assertTrue(QuizDiscovery.checked(plugin, item).isEmpty());
        }
        assertTrue(data.gaps.contains(MoocPlugin.Gap.NO_BATCH));
        assertEquals(0, data.reads);
    }

    @Test void recheckCourseBatchLoginAndAccessAtRead() throws Exception {
        data.rows(quiz());
        var item = plugin.pull(MAIN.source(), Optional.empty()).items().getFirst();
        var target = QuizDiscovery.checked(plugin, item).orElseThrow();
        data.failed = MAIN;
        assertEquals(LOGIN_REQUIRED, assertThrows(InputFailure.class, () -> plugin.read(target)).reason());
        data.failed = null;
        invalid(() -> plugin.read(new QuizInput.Target(item.key(), 2, "another")));
        assertEquals(0, data.reads);
        data.paperCourse = SYNC;
        invalid(() -> plugin.read(target));
        data.paperCourse = MAIN;
        data.access = Access.HISTORY_DISABLED;
        invalid(() -> plugin.read(target));
        data.rows(row("quiz-7", Stage.SUBMISSION, Receipt.UNKNOWN, 2, Access.TIMED, "preview-a"));
        invalid(() -> plugin.read(target));
        assertEquals(2, data.reads);
    }

    @Test void incompletePaperNeverBecomesPartialSheet() throws Exception {
        data.rows(quiz());
        var item = plugin.pull(MAIN.source(), Optional.empty()).items().getFirst();
        var target = plugin.locate(item).orElseThrow();
        for (var material : List.of(Material.IMAGE, Material.FORMULA, Material.HIDDEN, Material.MISSING)) {
            data.blocks = List.of(THREE.getFirst(), new Block("bad", QuizInput.Kind.OPEN, material, "混排", List.of()));
            invalid(() -> plugin.read(target));
            assertEquals(material.name(), data.gaps.getLast().name());
        }
        for (var option : List.of(new Option("b", Material.IMAGE, ""), opt("b", "相同"), opt("a", "不同"))) {
            data.blocks = List.of(new Block("q", QuizInput.Kind.SINGLE, Material.TEXT, "选择",
                    List.of(opt("a", "相同"), option)));
            invalid(() -> plugin.read(target));
        }
        data.blocks = THREE;
        data.omitted = 1;
        invalid(() -> plugin.read(target));
        assertEquals(MoocPlugin.Gap.INCOMPLETE, data.gaps.getLast());
        assertEquals(item, plugin.pull(MAIN.source(), Optional.empty()).items().getFirst());
    }

    @Test void interruptionDoesNotStartARead() {
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> plugin.pull(MAIN.source(), Optional.empty()));
            assertTrue(data.resumes.isEmpty());
        } finally {
            Thread.interrupted();
        }
    }
}
