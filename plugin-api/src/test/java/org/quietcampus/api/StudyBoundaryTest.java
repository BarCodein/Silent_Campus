package org.quietcampus.api;

import org.junit.jupiter.api.Test;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class StudyBoundaryTest {
    private static final SourceKey SOURCE = new SourceKey("course.example", "a", "class");
    private static final ItemKey ITEM = new ItemKey(SOURCE, "work");
    private static final QuizInput.Target TARGET = new QuizInput.Target(ITEM, 2, "preview");
    private static final QuizInput.Sheet SHEET = new QuizInput.Sheet(TARGET, List.of(
            new QuizInput.Question("q1", QuizInput.Kind.SINGLE, "Pick", List.of(
                    new QuizInput.Choice("one", "A"), new QuizInput.Choice("two", "B"))),
            new QuizInput.Question("q2", QuizInput.Kind.OPEN, "Explain", List.of()),
            new QuizInput.Question("q3", QuizInput.Kind.FILL, "Value", List.of())));
    private static final UUID REQUEST = new UUID(1, 2);

    private static RawItem item(RawItem.Kind kind) {
        return new RawItem(ITEM, 2, kind, "Example", "", Instant.EPOCH, Optional.empty(), RawItem.Progress.UNKNOWN);
    }

    private static final class Preview implements QuizDiscovery {
        private int calls;
        private String id = SOURCE.pluginId();
        private int version = API_MAJOR;
        private Optional<Target> target = Optional.of(TARGET);
        private InputFailure.Reason failure;

        @Override public String id() { return id; }
        @Override public int apiMajor() { return version; }
        @Override public Origin origin() { return Origin.DEMO; }
        @Override public Sheet read(Target ignored) { throw new AssertionError("Unexpected read"); }
        @Override public Optional<Target> locate(RawItem selected) throws InputFailure {
            calls++;
            if (failure != null) throw new InputFailure(failure);
            return target;
        }
    }

    @Test
    void discoveryDoesNotReadOrStartAndSeparatesMissingFromLogin() throws Exception {
        var plugin = new Preview();
        assertEquals(Optional.of(TARGET), QuizDiscovery.checked(plugin, item(RawItem.Kind.QUIZ)));
        plugin.target = Optional.empty();
        assertTrue(QuizDiscovery.checked(plugin, item(RawItem.Kind.ASSIGNMENT)).isEmpty());
        plugin.failure = InputFailure.Reason.LOGIN_REQUIRED;
        assertEquals(plugin.failure, assertThrows(InputFailure.class,
                () -> QuizDiscovery.checked(plugin, item(RawItem.Kind.QUIZ))).reason());
    }

    @Test
    void mismatchedRequestsCannotReachPlugin() {
        var plugin = new Preview();
        for (var kind : List.of(RawItem.Kind.MESSAGE, RawItem.Kind.CHECK_IN, RawItem.Kind.LESSON)) {
            assertThrows(InputFailure.class, () -> QuizDiscovery.checked(plugin, item(kind)));
        }
        plugin.version++;
        assertThrows(InputFailure.class, () -> QuizDiscovery.checked(plugin, item(RawItem.Kind.QUIZ)));
        plugin.version--;
        plugin.id = "another";
        assertThrows(InputFailure.class, () -> QuizDiscovery.checked(plugin, item(RawItem.Kind.QUIZ)));
        assertEquals(0, plugin.calls);
    }

    @Test
    void requireFullItemAndRevisionFromProvider() {
        var plugin = new Preview();
        for (var target : List.of(
                new QuizInput.Target(new ItemKey(new SourceKey(SOURCE.pluginId(), "b", "class"), "work"), 2, "p"),
                new QuizInput.Target(new ItemKey(new SourceKey(SOURCE.pluginId(), "a", "other"), "work"), 2, "p"),
                new QuizInput.Target(new ItemKey(SOURCE, "other"), 2, "p"),
                new QuizInput.Target(ITEM, 1, "p"))) {
            plugin.target = Optional.of(target);
            assertEquals(InputFailure.Reason.INVALID_DATA, assertThrows(InputFailure.class,
                    () -> QuizDiscovery.checked(plugin, item(RawItem.Kind.QUIZ))).reason());
        }
        plugin.target = null;
        assertThrows(InputFailure.class, () -> QuizDiscovery.checked(plugin, item(RawItem.Kind.QUIZ)));
    }

    private static QuizDraft draft(String option, String text, QuizDraft.Value last) {
        return new QuizDraft(REQUEST, SHEET, List.of(
                new QuizDraft.Select("q1", List.of(option)), new QuizDraft.Write("q2", text), last));
    }

    private static QuizDraft expected() {
        return draft("one", "draft", new QuizDraft.Review("q3"));
    }

    @Test
    void countReadBackValuesAndPreserveDeliberateAbstention() throws Exception {
        assertEquals(new QuizRehearsal.Counts(2, 1), QuizRehearsal.checked(ignored -> expected(), expected()));
        assertFalse(CampusPlugin.class.isAssignableFrom(QuizRehearsal.class));
        assertFalse(ActionOutput.class.isAssignableFrom(QuizRehearsal.class));
    }

    @Test
    void neverReportLocalSuccessOnDifferentAttemptRequestOrContent() {
        var changed = new QuizInput.Sheet(new QuizInput.Target(ITEM, 2, "changed"), SHEET.questions());
        var expected = expected();
        for (var result : List.of(expected, new QuizDraft(new UUID(0, 0), SHEET, expected.values()),
                new QuizDraft(REQUEST, changed, expected.values()),
                draft("two", "draft", new QuizDraft.Review("q3")),
                draft("one", "changed", new QuizDraft.Review("q3")),
                draft("one", "draft", new QuizDraft.Write("q3", "unexpected")))) {
            var failure = assertThrows(InputFailure.class, () -> QuizRehearsal.checked(ignored -> result, expected));
            assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        }
        assertThrows(InputFailure.class, () -> QuizRehearsal.checked(ignored -> null, expected));
    }

    @Test
    void neverPropagateRawAdapterDiagnostics() {
        var failure = assertThrows(InputFailure.class, () -> QuizRehearsal.checked(ignored -> {
            throw new IllegalStateException("synthetic page details");
        }, expected()));
        assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        assertNull(failure.getCause());
        assertEquals("INVALID_DATA", failure.getMessage());
    }

    @Test
    void interruptPreventsLookupAndDiscardsLateReplay() {
        var plugin = new Preview();
        try {
            Thread.currentThread().interrupt();
            assertThrows(InterruptedException.class, () -> QuizDiscovery.checked(plugin, item(RawItem.Kind.QUIZ)));
            assertEquals(0, plugin.calls);
            assertThrows(InterruptedException.class, () -> QuizRehearsal.checked(ignored -> fail(), expected()));
        } finally {
            Thread.interrupted();
        }
        try {
            assertThrows(InterruptedException.class, () -> QuizRehearsal.checked(ignored -> {
                Thread.currentThread().interrupt();
                return expected();
            }, expected()));
        } finally {
            Thread.interrupted();
        }
    }
}
