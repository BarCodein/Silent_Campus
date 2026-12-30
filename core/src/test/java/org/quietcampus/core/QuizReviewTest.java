package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.CampusPlugin.Origin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;
import org.quietcampus.api.QuizInput.*;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class QuizReviewTest {
    private static final SourceKey SOURCE = new SourceKey("sample.quiz", "alias", "private-section");
    private static final Target TARGET = new Target(new ItemKey(SOURCE, "private-item"), 4, "private-attempt");
    private static final Choice TWO = new Choice("private-two", "2");
    private static final Choice THREE = new Choice("private-three", "3");
    private static final Question ONE = new Question("private-stem", Kind.SINGLE, "1+2=?", List.of(TWO, THREE));
    private static final Question MANY = new Question("other", Kind.MULTIPLE, "下列哪些算式等于 2？",
            List.of(new Choice("sum", "1+1"), new Choice("sub", "5-1"), new Choice("divide", "4/2")));
    private static final Question OPEN = new Question("essay", Kind.OPEN, "示例题干", List.of());
    private static final List<Question> THREE_QUESTIONS = List.of(ONE, MANY, OPEN);
    private static final Sheet CURRENT = new Sheet(TARGET, THREE_QUESTIONS);

    @FunctionalInterface
    private interface Source extends QuizInput {
        @Override default int apiMajor() { return API_MAJOR; }
        @Override default String id() { return SOURCE.pluginId(); }
        @Override default Origin origin() { return Origin.DEMO; }
    }

    private PluginCatalog catalog(Source source) { return new PluginCatalog(List.of(source)); }

    @Test void separateQuizInputNeedsNeitherSyncNorWriteAndPreservesStableChoiceIds() throws Exception {
        try (var plugins = catalog(ignored -> CURRENT)) {
            var caps = plugins.capabilities().get(SOURCE.pluginId());
            assertTrue(caps.quizInput());
            assertFalse(caps.output() || caps.pull() || caps.push());
            var quiz = plugins.readQuiz(TARGET, Origin.DEMO);
            assertTrue(quiz.markdown().contains("## [Q1] 单选\n\n    1+2=?\n\n    A. 2\n    B. 3"));
            assertTrue(quiz.markdown().contains("## [Q3] 简答"));
            assertFalse(quiz.markdown().contains("private"));
            assertFalse(quiz.markdown().contains("sample.quiz"));
            assertEquals(TARGET, quiz.target());
            assertEquals("B", StudyQuiz.suggest(quiz.questions().getFirst()).answer().orElseThrow());
            var second = plugins.readQuiz(TARGET, Origin.DEMO);
            var mapped = quiz.reviewAgainst(second, List.of("B", "AC", "手动内容"));
            assertEquals(mapped, second.reviewSaved(quiz.fingerprint(), quiz.questions(), List.of("B", "AC", "手动内容")));
            assertThrows(ConcurrentModificationException.class,
                    () -> second.reviewSaved(quiz.fingerprint(), List.of(), List.of("B", "AC", "手动内容")));
            assertEquals(List.of("private-three"), mapped.getFirst().selectedIds());
            assertEquals(List.of("sum", "divide"), mapped.get(1).selectedIds());
            assertEquals(Optional.of("手动内容"), mapped.getLast().text());
            assertEquals("essay", mapped.getLast().questionId());
            assertTrue(quiz.reviewAgainst(second, List.of("", "", "")).stream().noneMatch(QuizReview.Answer::filled));
            for (var value : List.of(quiz, mapped, mapped.getFirst(), TARGET, CURRENT, ONE, THREE)) {
                assertFalse(value.toString().matches(".*(private|手动|示例题干).*"));
            }
        }
    }

    @Test void refusesAnotherScopeAttemptOrVersionBeforeShowingAnyContent() throws Exception {
        for (var other : List.of(
                new Target(new ItemKey(new SourceKey("sample.quiz", "other", "private-section"), "private-item"),
                        4, TARGET.attemptId()),
                new Target(new ItemKey(new SourceKey("sample.quiz", "alias", "other"), "private-item"),
                        4, TARGET.attemptId()),
                new Target(new ItemKey(SOURCE, "other"), 4, TARGET.attemptId()),
                new Target(TARGET.item(), 5, TARGET.attemptId()),
                new Target(TARGET.item(), 4, "other"))) {
            try (var plugins = catalog(ignored -> new Sheet(other, THREE_QUESTIONS))) {
                var error = assertThrows(InputFailure.class, () -> plugins.readQuiz(TARGET, Origin.DEMO));
                assertEquals(InputFailure.Reason.INVALID_DATA, error.reason());
                var before = new QuizReview(CURRENT);
                var after = plugins.readQuiz(other, Origin.DEMO);
                assertNotEquals(before.fingerprint(), after.fingerprint());
                assertThrows(ConcurrentModificationException.class,
                        () -> before.reviewAgainst(after, List.of("A", "BC", "manual")));
            }
        }
    }

    @Test void rejectsSameLettersWhenChoiceOrderIdsOrQuestionOrderChanged() {
        var before = new QuizReview(CURRENT);
        for (var first : List.of(new Question("private-stem", Kind.SINGLE, "1+2=?", List.of(THREE, TWO)),
                new Question("private-stem", Kind.SINGLE, "1+2=?", List.of(new Choice("new", "2"), THREE)),
                new Question("other-stem", Kind.SINGLE, "1+2=?", List.of(TWO, THREE)),
                new Question("private-stem", Kind.SINGLE, "1+1=?", List.of(TWO, THREE)))) {
            var current = new QuizReview(new Sheet(TARGET, List.of(first, MANY, OPEN)));
            assertThrows(ConcurrentModificationException.class, () ->
                    current.reviewSaved(before.fingerprint(), before.questions(), List.of("A", "", "")));
            assertThrows(ConcurrentModificationException.class, () -> before.reviewAgainst(current, List.of("B", "", "")));
        }
        assertFalse(before.matches(new QuizReview(new Sheet(TARGET, List.of(MANY, ONE, OPEN)))));
    }

    @Test void noConversionThroughPasteSyntaxIsNeededForStructuredOptions() throws Exception {
        var text = new Question("wording", Kind.SINGLE, "选一项", List.of(new Choice("x", "甲 B. 乙"), THREE));
        try (var plugins = catalog(t -> new Sheet(t, List.of(text)))) {
            var raw = plugins.readQuiz(TARGET, Origin.DEMO);
            assertEquals("甲 B. 乙", raw.questions().getFirst().options().getFirst());
            assertThrows(IllegalArgumentException.class, () -> StudyQuiz.format(raw.questions()));
        }
    }

    @Test void noCoercionOfUnknownChoicesOrPartialQuestionLists() {
        var quiz = new QuizReview(CURRENT);
        for (var answers : List.of(List.of("B"), List.of("C", "", ""), List.of("AB", "A", ""),
                List.of("A", "ACB", ""), List.of("A", "AA", ""), List.of("", "", "answer\u0000"))) {
            assertThrows(IllegalArgumentException.class, () -> quiz.reviewAgainst(quiz, answers));
        }
        assertThrows(IllegalArgumentException.class, () -> new Sheet(TARGET, List.of(ONE, ONE)));
        assertThrows(IllegalArgumentException.class, () -> new Question("x", Kind.MULTIPLE, "题干", List.of(TWO, TWO)));
        assertThrows(IllegalArgumentException.class, () -> new Question("x", Kind.TRUE_FALSE, "题干", List.of(TWO, THREE)));
        assertThrows(IllegalArgumentException.class, () -> new Sheet(TARGET, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Target(TARGET.item(), 0, " "));
        assertThrows(IllegalArgumentException.class, () -> new Choice("a", "a\u202eb"));
        var choices = new ArrayList<>(ONE.choices());
        var item = new Question("x", Kind.SINGLE, "题干", choices);
        choices.clear();
        assertEquals(2, item.choices().size());
    }

    @Test void unknownStateIsNotAnEmptyQuizAndProviderErrorsDoNotEscape() {
        for (Source invalid : List.<Source>of(t -> null,
                t -> { throw new IllegalArgumentException("private"); })) {
            try (var plugins = catalog(invalid)) {
                var error = assertThrows(InputFailure.class, () -> plugins.readQuiz(TARGET, Origin.DEMO));
                assertEquals(InputFailure.Reason.INVALID_DATA, error.reason());
                assertNull(error.getCause());
                assertTrue(plugins.whenReleased(SOURCE).toCompletableFuture().isDone());
            }
        }
        try (var plugins = catalog(t -> { throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED); })) {
            var error = assertThrows(InputFailure.class, () -> plugins.readQuiz(TARGET, Origin.DEMO));
            assertEquals(InputFailure.Reason.LOGIN_REQUIRED, error.reason());
        }
    }

    @Test void checksModePermissionAndInterruptionBeforeCallingPlugin() {
        var calls = new AtomicInteger();
        try (var plugins = catalog(t -> { calls.incrementAndGet(); return CURRENT; })) {
            assertThrows(IllegalArgumentException.class, () -> plugins.readQuiz(TARGET, Origin.LIVE));
            Thread.currentThread().interrupt();
            try {
                assertThrows(InterruptedException.class, () -> plugins.readQuiz(TARGET, Origin.DEMO));
            } finally {
                Thread.interrupted();
            }
            plugins.disable(SOURCE.pluginId());
            assertThrows(IllegalStateException.class, () -> plugins.readQuiz(TARGET, Origin.DEMO));
            assertEquals(0, calls.get());
        }
    }

    @Test void disableThenReenableDuringAnInFlightReadCannotPublishTheOldQuiz() throws Exception {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor();
             var plugins = catalog(t -> {
                 started.countDown();
                 if (!release.await(4, TimeUnit.SECONDS)) throw new InterruptedException();
                 return CURRENT;
             })) {
            var result = pool.submit(() -> plugins.readQuiz(TARGET, Origin.DEMO));
            assertTrue(started.await(3, TimeUnit.SECONDS));
            var done = plugins.whenReleased(SOURCE);
            assertFalse(done.toCompletableFuture().isDone());
            assertThrows(IllegalStateException.class, () -> plugins.readQuiz(TARGET, Origin.DEMO));
            plugins.disable(SOURCE.pluginId());
            plugins.enable(SOURCE.pluginId());
            release.countDown();
            assertInstanceOf(InterruptedException.class, assertThrows(ExecutionException.class, result::get).getCause());
            done.toCompletableFuture().get(3, TimeUnit.SECONDS);
            assertEquals(3, plugins.readQuiz(TARGET, Origin.DEMO).questions().size());
        }
    }
}
