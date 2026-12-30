package org.quietcampus.yuketang;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.api.QuizInput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuizPreviewTest {
    private final SourceBinding binding = TestWire.binding("d1", "sample", "class-a");
    private final SourceKey source = binding.source();
    private final ItemKey quizKey = new ItemKey(source, "quiz-7");

    @Test
    void unsafeQuizStatesAreNeitherDiscoveredNorReadable() throws Exception {
        List<Map<String, Object>> entries = new ArrayList<>();
        Map<String, Object> active = QuizTestData.quizEntry();
        active.put("reviewState", "ACTIVE");
        entries.add(active);
        Map<String, Object> answered = QuizTestData.quizEntry();
        answered.put("answered", true);
        entries.add(answered);
        Map<String, Object> selectSubmits = QuizTestData.quizEntry();
        selectSubmits.put("selectSubmits", true);
        entries.add(selectSubmits);
        Map<String, Object> missingImages = QuizTestData.quizEntry();
        missingImages.put("missingImages", true);
        entries.add(missingImages);
        Map<String, Object> timedOut = QuizTestData.quizEntry();
        timedOut.put("reviewState", "TIMED_OUT");
        entries.add(timedOut);
        for (Map<String, Object> entry : entries) {
            Fixture fixture = fixture(TestWire.catalogJson(binding, false, List.of(entry)),
                    QuizTestData.metadataJson(binding), QuizTestData.sampleFrames());
            assertNotNull(fixture.quiz);
            assertEquals(RawItem.Kind.QUIZ, fixture.quiz.kind());
            assertTrue(QuizDiscovery.checked(fixture.plugin, fixture.quiz).isEmpty());
            assertTrue(fixture.plugin.locate(fixture.quiz).isEmpty());
            QuizInput.Target forged = new QuizInput.Target(fixture.quiz.key(), 2, "preview-a");
            InputFailure failure = assertThrows(InputFailure.class, () -> fixture.plugin.read(forged));
            assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
            assertEquals(0, fixture.transport.previewCalls);
            assertTrue(fixture.plugin.quizLayout(quizKey).isEmpty());
        }

        Map<String, Object> unpublishedEntry = QuizTestData.quizEntry();
        unpublishedEntry.put("reviewState", "UNPUBLISHED");
        Fixture unpublished = fixture(TestWire.catalogJson(binding, false, List.of(unpublishedEntry)),
                QuizTestData.metadataJson(binding), QuizTestData.sampleFrames());
        assertEquals(null, unpublished.quiz);
        assertTrue(unpublished.plugin.evidence().stream().anyMatch(item ->
                item.kind() == Evidence.Kind.QUIZ_UNPUBLISHED
                        && item.outcome() == Evidence.Outcome.UNPUBLISHED));

        Fixture catalogUnpublished = fixture(TestWire.catalogJson(binding, true, List.of()),
                QuizTestData.metadataJson(binding), QuizTestData.sampleFrames());
        assertEquals(null, catalogUnpublished.quiz);
        assertTrue(catalogUnpublished.plugin.evidence().stream().anyMatch(item ->
                item.kind() == Evidence.Kind.QUIZ_CATALOG
                        && item.outcome() == Evidence.Outcome.UNPUBLISHED));
        assertTrue(catalogUnpublished.plugin.evidence().stream().anyMatch(item ->
                item.kind() == Evidence.Kind.QUIZ_UNPUBLISHED));
    }

    @Test
    void absentEntryRevokesCachedPreviewWithoutInventingDeletion() throws Exception {
        Fixture fixture = fixture(QuizTestData.sampleFrames());
        var target = fixture.plugin.locate(fixture.quiz).orElseThrow();
        fixture.plugin.read(target);
        assertTrue(fixture.plugin.quizLayout(quizKey).isPresent());
        fixture.transport.catalog = request -> TestWire.emptyQuizCatalog(binding);
        var page = fixture.plugin.pull(source, Optional.empty());
        assertTrue(page.items().stream().noneMatch(item -> item.key().equals(quizKey)));
        assertTrue(fixture.plugin.locate(fixture.quiz).isEmpty());
        assertTrue(fixture.plugin.quizLayout(quizKey).isEmpty());
        assertThrows(InputFailure.class, () -> fixture.plugin.read(target));
        assertEquals(1, fixture.transport.previewCalls);
        fixture.transport.catalog = request -> QuizTestData.safeCatalog(binding);
        fixture.plugin.pull(source, Optional.empty());
        assertEquals(Optional.of(target), fixture.plugin.locate(fixture.quiz));
    }

    @Test
    void explicitUnpublishedClearsPreviouslyObservedPreview() throws Exception {
        Fixture fixture = fixture(QuizTestData.sampleFrames());
        QuizInput.Target target = new QuizInput.Target(fixture.quiz.key(), 2, "preview-a");
        assertEquals(3, fixture.plugin.read(target).questions().size());
        assertEquals(1, fixture.transport.previewCalls);

        fixture.transport.catalog = request -> TestWire.catalogJson(binding, true, List.of());
        fixture.plugin.pull(source, Optional.empty());
        assertTrue(fixture.plugin.locate(fixture.quiz).isEmpty());
        InputFailure failure = assertThrows(InputFailure.class, () -> fixture.plugin.read(target));
        assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        assertEquals(1, fixture.transport.previewCalls);
        assertTrue(fixture.plugin.quizLayout(quizKey).isEmpty());
        assertTrue(fixture.plugin.evidence().stream().anyMatch(item ->
                item.kind() == Evidence.Kind.QUIZ_UNPUBLISHED));

        Fixture perEntry = fixture(QuizTestData.sampleFrames());
        assertEquals(3, perEntry.plugin.read(new QuizInput.Target(perEntry.quiz.key(), 2,
                "preview-a")).questions().size());
        Map<String, Object> unpublishedEntry = QuizTestData.quizEntry();
        unpublishedEntry.put("reviewState", "UNPUBLISHED");
        perEntry.transport.catalog = request -> TestWire.catalogJson(binding, false,
                List.of(unpublishedEntry));
        perEntry.plugin.pull(source, Optional.empty());
        assertTrue(perEntry.plugin.locate(perEntry.quiz).isEmpty());
        assertThrows(InputFailure.class, () -> perEntry.plugin.read(new QuizInput.Target(
                perEntry.quiz.key(), 2, "preview-a")));
        assertEquals(1, perEntry.transport.previewCalls);
    }

    @Test
    void catalogRevisionChangeInvalidatesOldSelectionAndRegressionIsRejected() throws Exception {
        Fixture fixture = fixture(QuizTestData.sampleFrames());
        QuizInput.Target oldTarget = new QuizInput.Target(fixture.quiz.key(), 2, "preview-a");
        Map<String, Object> nextEntry = QuizTestData.quizEntry();
        nextEntry.put("revision", 3L);
        nextEntry.put("previewBatchId", "preview-b");
        fixture.transport.catalog = request -> TestWire.catalogJson(binding, false, List.of(nextEntry));
        PullInput.Page nextPage = fixture.plugin.pull(source, Optional.empty());
        RawItem nextQuiz = nextPage.items().stream()
                .filter(item -> item.kind() == RawItem.Kind.QUIZ).findFirst().orElseThrow();
        assertEquals(3, nextQuiz.revision());
        assertTrue(fixture.plugin.locate(fixture.quiz).isEmpty());
        InputFailure staleRead = assertThrows(InputFailure.class, () -> fixture.plugin.read(oldTarget));
        assertEquals(InputFailure.Reason.INVALID_DATA, staleRead.reason());
        assertEquals(0, fixture.transport.previewCalls);
        assertEquals(Optional.of("preview-b"), QuizDiscovery.checked(fixture.plugin, nextQuiz)
                .map(QuizInput.Target::attemptId));

        fixture.transport.catalog = request -> QuizTestData.safeCatalog(binding);
        InputFailure regression = assertThrows(InputFailure.class,
                () -> fixture.plugin.pull(source, Optional.empty()));
        assertEquals(InputFailure.Reason.INVALID_DATA, regression.reason());
        assertTrue(fixture.plugin.evidence().stream().anyMatch(item ->
                item.kind() == Evidence.Kind.QUIZ_CATALOG
                        && item.outcome() == Evidence.Outcome.REJECTED));
    }

    @Test
    void malformedPreviewFramesAreRejectedWithoutPartialSheet() throws Exception {
        // Duplicate question inside one frame.
        Map<String, Object> duplicateInFrame = QuizTestData.frameOne();
        questions(duplicateInFrame).add(questions(duplicateInFrame).get(0));
        assertPreviewRejected(QuizTestData.metadataJson(binding),
                List.of(TestWire.json(duplicateInFrame), TestWire.json(QuizTestData.frameTwo())));

        // Duplicate question across pages.
        Map<String, Object> q9OnPageTwo = new LinkedHashMap<>(QuizTestData.pageOneQuestions().get(0));
        q9OnPageTwo.put("pageId", "page-2");
        Map<String, Object> pageTwoWithQ9 = TestWire.frameFields("f2", 1, "page-2",
                List.of(q9OnPageTwo, QuizTestData.pageTwoQuestions().get(0)));
        assertPreviewRejected(QuizTestData.metadataJson(binding),
                List.of(TestWire.json(QuizTestData.frameOne()), TestWire.json(pageTwoWithQ9)));

        // Question page contradicts its frame page.
        Map<String, Object> q9WrongPage = new LinkedHashMap<>(QuizTestData.pageOneQuestions().get(0));
        q9WrongPage.put("pageId", "page-2");
        Map<String, Object> contradiction = TestWire.frameFields("f1", 0, "page-1",
                List.of(q9WrongPage, QuizTestData.pageOneQuestions().get(1)));
        assertPreviewRejected(QuizTestData.metadataJson(binding),
                List.of(TestWire.json(contradiction), TestWire.json(QuizTestData.frameTwo())));

        // A question image is known to be missing.
        Map<String, Object> missingImageQuestion = new LinkedHashMap<>(QuizTestData.pageOneQuestions().get(0));
        missingImageQuestion.put("imageRequired", true);
        missingImageQuestion.put("imageComplete", false);
        Map<String, Object> missingImageFrame = TestWire.frameFields("f1", 0, "page-1",
                List.of(missingImageQuestion, QuizTestData.pageOneQuestions().get(1)));
        assertPreviewRejected(QuizTestData.metadataJson(binding),
                List.of(TestWire.json(missingImageFrame), TestWire.json(QuizTestData.frameTwo())));

        // Envelope declares incomplete images.
        Map<String, Object> metadataMissingImages = QuizTestData.metadata(binding);
        metadataMissingImages.put("missingImages", true);
        assertPreviewRejected(TestWire.json(metadataMissingImages), QuizTestData.sampleFrames());

        // Declared pages are incomplete.
        Map<String, Object> metadataThreePages = QuizTestData.metadata(binding);
        metadataThreePages.put("pageCount", 3);
        assertPreviewRejected(TestWire.json(metadataThreePages), QuizTestData.sampleFrames());

        // Conflicting duplicate frame (same frame id, reordered options).
        Map<String, Object> frameOneSwapped = swappedFrameOne();
        assertPreviewRejected(QuizTestData.metadataJson(binding),
                List.of(TestWire.json(QuizTestData.frameOne()), TestWire.json(frameOneSwapped),
                        TestWire.json(QuizTestData.frameTwo())));

        // Conflicting page with a new frame id.
        Map<String, Object> conflictingPage = new LinkedHashMap<>(swappedFrameOne());
        conflictingPage.put("frameId", "f1b");
        assertPreviewRejected(QuizTestData.metadataJson(binding),
                List.of(TestWire.json(QuizTestData.frameOne()), TestWire.json(conflictingPage),
                        TestWire.json(QuizTestData.frameTwo())));
    }

    @Test
    void identicalDuplicateFramesAreDeduplicated() throws Exception {
        Fixture fixture = fixture(QuizTestData.safeCatalog(binding), QuizTestData.metadataJson(binding),
                List.of(TestWire.json(QuizTestData.frameOne()), TestWire.json(QuizTestData.frameOne()),
                        TestWire.json(QuizTestData.frameTwo())));
        QuizInput.Sheet sheet = fixture.plugin.read(new QuizInput.Target(fixture.quiz.key(), 2,
                "preview-a"));
        assertEquals(List.of("q9", "q2", "q6"),
                sheet.questions().stream().map(QuizInput.Question::id).toList());
        QuizLayout layout = fixture.plugin.quizLayout(quizKey).orElseThrow();
        assertEquals(3, layout.placements().size());
        assertEquals(List.of("c8", "c1"), layout.placements().getFirst().choiceIds());
    }

    @Test
    void optionReorderAtSameRevisionIsRejectedAndLastLayoutIsPreserved() throws Exception {
        Fixture fixture = fixture(QuizTestData.sampleFrames());
        QuizInput.Target target = new QuizInput.Target(fixture.quiz.key(), 2, "preview-a");
        QuizInput.Sheet original = fixture.plugin.read(target);
        assertEquals(List.of("c8", "c1"), original.questions().getFirst().choices().stream()
                .map(QuizInput.Choice::id).toList());

        fixture.transport.preview = request -> new YuketangTransport.QuizPreviewPage(
                QuizTestData.metadataJson(binding),
                List.of(TestWire.json(swappedFrameOne()), TestWire.json(QuizTestData.frameTwo())));
        InputFailure failure = assertThrows(InputFailure.class, () -> fixture.plugin.read(target));
        assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        assertEquals(2, fixture.transport.previewCalls);
        QuizLayout preserved = fixture.plugin.quizLayout(quizKey).orElseThrow();
        assertEquals(List.of("c8", "c1"), preserved.placements().getFirst().choiceIds());
        assertTrue(fixture.plugin.evidence().stream().anyMatch(item ->
                item.kind() == Evidence.Kind.QUIZ_READ && item.outcome() == Evidence.Outcome.REJECTED));

        fixture.transport.preview = request -> new YuketangTransport.QuizPreviewPage(
                QuizTestData.metadataJson(binding), QuizTestData.sampleFrames());
        assertEquals(original, fixture.plugin.read(target));
        assertEquals(3, fixture.transport.previewCalls);
    }

    @Test
    void transportFailureTimeoutAndInterruptionKeepNoPartialLayout() throws Exception {
        Fixture fixture = fixture(QuizTestData.sampleFrames());
        QuizInput.Target target = new QuizInput.Target(fixture.quiz.key(), 2, "preview-a");
        fixture.transport.preview = request -> {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        };
        InputFailure timeout = assertThrows(InputFailure.class, () -> fixture.plugin.read(target));
        assertEquals(InputFailure.Reason.UNAVAILABLE, timeout.reason());
        assertTrue(fixture.plugin.quizLayout(quizKey).isEmpty());
        assertTrue(fixture.plugin.evidence().stream().anyMatch(item ->
                item.kind() == Evidence.Kind.QUIZ_READ && item.outcome() == Evidence.Outcome.FAILED));

        Fixture interrupted = fixture(QuizTestData.sampleFrames());
        QuizInput.Target interruptedTarget = new QuizInput.Target(interrupted.quiz.key(), 2,
                "preview-a");
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> interrupted.plugin.read(interruptedTarget));
            assertEquals(0, interrupted.transport.previewCalls);
            assertTrue(interrupted.plugin.quizLayout(quizKey).isEmpty());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void locateUsesOnlyPreviouslyObservedRecordsAndNeverOpensAnAttempt() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        RawItem unobserved = new RawItem(quizKey, 2, RawItem.Kind.QUIZ, "随堂测验", "",
                TestWire.NOW, Optional.empty(), RawItem.Progress.OPEN);
        assertTrue(plugin.locate(unobserved).isEmpty());
        assertTrue(QuizDiscovery.checked(plugin, unobserved).isEmpty());
        RawItem lesson = new RawItem(new ItemKey(source, "lesson/d1/class-a/L1/log/r1"), 1,
                RawItem.Kind.LESSON, "随堂测验 quiz-7 回顾", "", TestWire.NOW, Optional.empty(),
                RawItem.Progress.UNKNOWN);
        assertTrue(plugin.locate(lesson).isEmpty());
        assertThrows(InputFailure.class, () -> QuizDiscovery.checked(plugin, lesson));
        assertEquals(0, transport.historyCalls);
        assertEquals(0, transport.discoveryCalls);
        assertEquals(0, transport.catalogCalls);
        assertEquals(0, transport.previewCalls);

        Fixture fixture = fixture(QuizTestData.sampleFrames());
        assertEquals(Optional.of("preview-a"), fixture.plugin.locate(fixture.quiz)
                .map(QuizInput.Target::attemptId));
        assertEquals(Optional.of("preview-a"), fixture.plugin.locate(fixture.quiz)
                .map(QuizInput.Target::attemptId));
        assertEquals(0, fixture.transport.previewCalls);
        InputFailure wrongBatch = assertThrows(InputFailure.class, () -> fixture.plugin.read(
                new QuizInput.Target(fixture.quiz.key(), 2, "preview-b")));
        assertEquals(InputFailure.Reason.INVALID_DATA, wrongBatch.reason());
        assertEquals(0, fixture.transport.previewCalls);
        assertEquals(3, fixture.plugin.read(new QuizInput.Target(fixture.quiz.key(), 2, "preview-a"))
                .questions().size());
        assertEquals(1, fixture.transport.previewCalls);
    }

    @Test
    void catalogScopeMismatchAndNonIndependentEntriesAreNotPublished() throws Exception {
        SourceBinding other = TestWire.binding("d2", "sample", "class-a", "class-a-d2");
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.catalog = request -> TestWire.catalogJson(other, false, List.of(QuizTestData.quizEntry()));
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        InputFailure mismatch = assertThrows(InputFailure.class,
                () -> plugin.pull(source, Optional.empty()));
        assertEquals(InputFailure.Reason.INVALID_DATA, mismatch.reason());
        assertTrue(plugin.evidence().stream().anyMatch(item ->
                item.kind() == Evidence.Kind.QUIZ_CATALOG
                        && item.outcome() == Evidence.Outcome.REJECTED));
        assertEquals(0, transport.previewCalls);

        Map<String, Object> assignment = QuizTestData.quizEntry();
        assignment.put("kind", "ASSIGNMENT");
        TestWire.FakeTransport skipTransport = new TestWire.FakeTransport();
        skipTransport.catalog = request -> TestWire.catalogJson(binding, false, List.of(assignment));
        YuketangPlugin skipPlugin = TestWire.plugin(skipTransport, binding);
        PullInput.Page page = skipPlugin.pull(source, Optional.empty());
        assertTrue(page.items().isEmpty());
        assertTrue(skipPlugin.evidence().stream().anyMatch(item ->
                item.kind() == Evidence.Kind.QUIZ_CATALOG
                        && item.outcome() == Evidence.Outcome.REJECTED && item.count() == 1));
        assertEquals(0, skipTransport.previewCalls);
    }

    @Test
    void logTitleCannotCreateQuizPreview() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.history = request -> new YuketangTransport.HistoryPage(
                List.of(TestWire.historyRecord(binding, "L1", "r1", 1,
                        "随堂测验 quiz-7 回顾", "日志正文", "UNKNOWN")),
                Optional.empty(), false, true, false);
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        PullInput.Page page = plugin.pull(source, Optional.empty());
        assertEquals(1, page.items().size());
        RawItem log = page.items().getFirst();
        assertEquals(RawItem.Kind.LESSON, log.kind());
        assertTrue(plugin.locate(log).isEmpty());
        assertThrows(InputFailure.class, () -> QuizDiscovery.checked(plugin, log));
        assertEquals(0, transport.previewCalls);
        assertTrue(plugin.quizLayout(log.key()).isEmpty());
    }

    private void assertPreviewRejected(String metadataJson, List<String> frames) throws Exception {
        Fixture fixture = fixture(QuizTestData.safeCatalog(binding), metadataJson, frames);
        assertNotNull(fixture.quiz);
        QuizInput.Target target = new QuizInput.Target(fixture.quiz.key(), 2, "preview-a");
        InputFailure failure = assertThrows(InputFailure.class, () -> fixture.plugin.read(target));
        assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        assertEquals(1, fixture.transport.previewCalls);
        assertTrue(fixture.plugin.quizLayout(quizKey).isEmpty());
        assertTrue(fixture.plugin.evidence().stream().anyMatch(item ->
                item.kind() == Evidence.Kind.QUIZ_READ && item.outcome() == Evidence.Outcome.REJECTED));
    }

    private Fixture fixture(List<String> frames) throws Exception {
        return fixture(QuizTestData.safeCatalog(binding), QuizTestData.metadataJson(binding), frames);
    }

    private Fixture fixture(String catalogJson, String metadataJson, List<String> frames) throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.catalog = request -> catalogJson;
        transport.preview = request -> new YuketangTransport.QuizPreviewPage(metadataJson, frames);
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        PullInput.Page page = plugin.pull(source, Optional.empty());
        RawItem quiz = page.items().stream()
                .filter(item -> item.kind() == RawItem.Kind.QUIZ).findFirst().orElse(null);
        return new Fixture(transport, plugin, quiz);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> questions(Map<String, Object> frame) {
        return (List<Map<String, Object>>) frame.get("questions");
    }

    private static Map<String, Object> swappedFrameOne() {
        List<Map<String, Object>> questions = new ArrayList<>();
        questions.add(TestWire.questionFields("q9", "SINGLE", "二加三等于多少？", "page-1", List.of(
                TestWire.choiceFields("c1", "五"),
                TestWire.choiceFields("c8", "四"))));
        questions.add(QuizTestData.pageOneQuestions().get(1));
        return TestWire.frameFields("f1", 0, "page-1", questions);
    }

    private record Fixture(TestWire.FakeTransport transport, YuketangPlugin plugin, RawItem quiz) {
    }
}
