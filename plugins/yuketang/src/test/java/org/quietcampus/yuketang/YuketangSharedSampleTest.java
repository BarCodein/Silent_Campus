package org.quietcampus.yuketang;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput;
import org.quietcampus.api.QuizRehearsal;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YuketangSharedSampleTest {
    private final SourceBinding binding = TestWire.binding("d1", "sample", "class-a");
    private final SourceKey source = binding.source();
    private final UUID requestId = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    void sharedSampleFromInputToReadback() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.catalog = request -> QuizTestData.safeCatalog(request.binding());
        transport.preview = request -> new YuketangTransport.QuizPreviewPage(
                QuizTestData.metadataJson(binding), QuizTestData.sampleFrames());
        YuketangPlugin plugin = TestWire.plugin(transport, binding);

        PullInput.Page page = plugin.pull(source, Optional.empty());
        assertEquals(1, page.items().size());
        RawItem selected = page.items().getFirst();
        assertEquals(RawItem.Kind.QUIZ, selected.kind());
        assertEquals("quiz-7", selected.key().localId());
        assertEquals(source, selected.key().source());
        assertEquals(2, selected.revision());
        assertEquals("yuketang", plugin.id());
        assertEquals(1, plugin.apiMajor());
        assertEquals(CampusPlugin.Origin.DEMO, plugin.origin());
        RawItem replaySelected = quizItem(plugin.pull(source, Optional.empty()));
        assertEquals(selected.key(), replaySelected.key());
        assertEquals(selected.revision(), replaySelected.revision());
        YuketangPlugin restarted = TestWire.plugin(transport, binding);
        RawItem restartedSelected = quizItem(restarted.pull(source, Optional.empty()));
        assertEquals(selected.key(), restartedSelected.key());
        assertEquals(selected.revision(), restartedSelected.revision());

        Optional<QuizInput.Target> located = QuizDiscovery.checked(plugin, selected);
        assertTrue(located.isPresent());
        QuizInput.Target target = located.orElseThrow();
        assertEquals(selected.key(), target.item());
        assertEquals(2, target.revision());
        assertEquals("preview-a", target.attemptId());
        int previewCallsBefore = transport.previewCalls;

        QuizInput.Sheet sheet = plugin.read(target);
        assertEquals(previewCallsBefore + 1, transport.previewCalls);
        assertEquals(target, sheet.target());
        assertEquals(List.of("q9", "q2", "q6"),
                sheet.questions().stream().map(QuizInput.Question::id).toList());
        QuizInput.Question q9 = sheet.questions().get(0);
        assertEquals(QuizInput.Kind.SINGLE, q9.kind());
        assertEquals("二加三等于多少？", q9.prompt());
        assertEquals(List.of("c8", "c1"),
                q9.choices().stream().map(QuizInput.Choice::id).toList());
        assertEquals(List.of("四", "五"),
                q9.choices().stream().map(QuizInput.Choice::text).toList());
        QuizInput.Question q2 = sheet.questions().get(1);
        assertEquals(QuizInput.Kind.MULTIPLE, q2.kind());
        assertEquals("选出偶数。", q2.prompt());
        assertEquals(List.of("n5", "n7", "n3"),
                q2.choices().stream().map(QuizInput.Choice::id).toList());
        assertEquals(List.of("二", "三", "四"),
                q2.choices().stream().map(QuizInput.Choice::text).toList());
        QuizInput.Question q6 = sheet.questions().get(2);
        assertEquals(QuizInput.Kind.SINGLE, q6.kind());
        assertEquals("需要核实吗？", q6.prompt());
        assertEquals(List.of("yes", "no"),
                q6.choices().stream().map(QuizInput.Choice::id).toList());

        QuizLayout layout = plugin.quizLayout(selected.key()).orElseThrow();
        assertEquals(2, layout.revision());
        assertEquals("preview-a", layout.previewId());
        assertEquals(List.of("q9", "q2", "q6"),
                layout.placements().stream().map(QuizPlacement::questionId).toList());
        QuizPlacement placementQ9 = layout.placements().get(0);
        assertEquals("page-1", placementQ9.pageId());
        assertEquals(0, placementQ9.pageIndex());
        assertEquals(List.of("c8", "c1"), placementQ9.choiceIds());
        QuizPlacement placementQ2 = layout.placements().get(1);
        assertEquals("page-1", placementQ2.pageId());
        assertEquals(List.of("n5", "n7", "n3"), placementQ2.choiceIds());
        QuizPlacement placementQ6 = layout.placements().get(2);
        assertEquals("page-2", placementQ6.pageId());
        assertEquals(1, placementQ6.pageIndex());
        assertEquals(List.of("yes", "no"), placementQ6.choiceIds());

        QuizDraft draft = new QuizDraft(requestId, sheet, List.of(
                new QuizDraft.Select("q9", List.of("c1")),
                new QuizDraft.Select("q2", List.of("n5", "n3")),
                new QuizDraft.Review("q6")));
        InMemoryQuizRehearsal rehearsal = new InMemoryQuizRehearsal(sheet);
        int previewCallsAfterRead = transport.previewCalls;
        QuizRehearsal.Counts counts = QuizRehearsal.checked(rehearsal, draft);
        assertEquals(new QuizRehearsal.Counts(2, 1), counts);
        assertEquals(previewCallsAfterRead, transport.previewCalls);
        assertEquals(1, transport.previewCalls);
        QuizDraft readback = rehearsal.lastReadback().orElseThrow();
        assertNotSame(draft, readback);
        assertEquals(draft, readback);
        assertEquals(List.of("c1"), rehearsal.selectedChoices().get("q9"));
        assertEquals(List.of("n5", "n3"), rehearsal.selectedChoices().get("q2"));
        assertTrue(rehearsal.selectedChoices().get("q6").isEmpty());
        assertTrue(rehearsal.writtenTexts().isEmpty());
        assertFalse(rehearsal.isClean());
        assertEquals(QuizDraft.Select.class, readback.values().get(0).getClass());
        assertEquals(QuizDraft.Select.class, readback.values().get(1).getClass());
        assertEquals(QuizDraft.Review.class, readback.values().get(2).getClass());
        assertEquals(sheet, plugin.read(target));
        assertEquals(2, transport.previewCalls);
    }

    @Test
    void staleDraftIsBlockedBeforeFirstChangeForAccountBatchOrOptionOrder() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.catalog = request -> QuizTestData.safeCatalog(request.binding());
        transport.preview = request -> new YuketangTransport.QuizPreviewPage(
                QuizTestData.metadataJson(binding), QuizTestData.sampleFrames());
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        RawItem selected = plugin.pull(source, Optional.empty()).items().getFirst();
        QuizInput.Target target = QuizDiscovery.checked(plugin, selected).orElseThrow();
        QuizInput.Sheet sheet = plugin.read(target);
        QuizDraft draft = new QuizDraft(requestId, sheet, List.of(
                new QuizDraft.Select("q9", List.of("c1")),
                new QuizDraft.Select("q2", List.of("n5", "n3")),
                new QuizDraft.Review("q6")));

        QuizInput.Sheet otherAccount = new QuizInput.Sheet(new QuizInput.Target(
                new ItemKey(new SourceKey("yuketang", "other", "class-a"), "quiz-7"), 2, "preview-a"),
                sheet.questions());
        QuizInput.Sheet otherBatch = new QuizInput.Sheet(new QuizInput.Target(
                sheet.target().item(), 2, "preview-b"), sheet.questions());
        List<QuizInput.Question> reordered = new ArrayList<>(sheet.questions());
        QuizInput.Question first = reordered.get(0);
        reordered.set(0, new QuizInput.Question(first.id(), first.kind(), first.prompt(),
                List.of(first.choices().get(1), first.choices().get(0))));
        QuizInput.Sheet swappedOptions = new QuizInput.Sheet(sheet.target(), reordered);

        for (QuizInput.Sheet formSheet : List.of(otherAccount, otherBatch, swappedOptions)) {
            InMemoryQuizRehearsal rehearsal = new InMemoryQuizRehearsal(formSheet);
            InputFailure failure = assertThrows(InputFailure.class,
                    () -> QuizRehearsal.checked(rehearsal, draft));
            assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
            assertTrue(rehearsal.isClean());
            assertTrue(rehearsal.lastReadback().isEmpty());
            assertTrue(rehearsal.selectedChoices().values().stream().allMatch(List::isEmpty));
            assertTrue(rehearsal.writtenTexts().values().stream().allMatch(String::isBlank));
        }
    }

    @Test
    void reviewOnlyDraftLeavesEveryControlBlankAndSingleUseAdapterIsRejected() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.catalog = request -> QuizTestData.safeCatalog(request.binding());
        transport.preview = request -> new YuketangTransport.QuizPreviewPage(
                QuizTestData.metadataJson(binding), QuizTestData.sampleFrames());
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        RawItem selected = plugin.pull(source, Optional.empty()).items().getFirst();
        QuizInput.Sheet sheet = plugin.read(QuizDiscovery.checked(plugin, selected).orElseThrow());
        QuizDraft draft = new QuizDraft(requestId, sheet, List.of(
                new QuizDraft.Review("q9"),
                new QuizDraft.Review("q2"),
                new QuizDraft.Review("q6")));
        InMemoryQuizRehearsal rehearsal = new InMemoryQuizRehearsal(sheet);
        QuizRehearsal.Counts counts = QuizRehearsal.checked(rehearsal, draft);
        assertEquals(new QuizRehearsal.Counts(0, 3), counts);
        assertEquals(draft, rehearsal.lastReadback().orElseThrow());
        assertTrue(rehearsal.selectedChoices().values().stream().allMatch(List::isEmpty));
        assertTrue(rehearsal.writtenTexts().isEmpty());

        InputFailure reuse = assertThrows(InputFailure.class,
                () -> QuizRehearsal.checked(rehearsal, draft));
        assertEquals(InputFailure.Reason.INVALID_DATA, reuse.reason());
        assertFalse(rehearsal.isClean());
    }

    private static RawItem quizItem(PullInput.Page page) {
        return page.items().stream().filter(item -> item.kind() == RawItem.Kind.QUIZ)
                .findFirst().orElseThrow();
    }
}
