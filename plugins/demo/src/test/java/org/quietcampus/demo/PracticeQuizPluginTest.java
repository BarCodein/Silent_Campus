package org.quietcampus.demo;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;
import org.quietcampus.api.QuizInput.Choice;
import org.quietcampus.api.QuizInput.Kind;
import org.quietcampus.api.QuizInput.Question;
import org.quietcampus.api.QuizInput.Target;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.util.HashSet;
import java.util.List;
import java.util.ServiceLoader;

import static org.junit.jupiter.api.Assertions.*;

final class PracticeQuizPluginTest {
    private final QuizInput plugin = new PracticeQuizPlugin();
    private final Target target = PracticeQuizPlugin.target();

    @Test
    void explicitDemoOnlyAndOriginalProviderIsUnchanged() {
        assertEquals("practice.quiz", plugin.id());
        assertEquals(plugin.id(), target.item().source().pluginId());
        assertEquals(CampusPlugin.API_MAJOR, plugin.apiMajor());
        assertEquals(CampusPlugin.Origin.DEMO, plugin.origin());
        var registered = ServiceLoader.load(CampusPlugin.class).stream().map(ServiceLoader.Provider::type).toList();
        assertTrue(registered.contains(DemoPlugin.class));
        assertFalse(registered.contains(PracticeQuizPlugin.class));
        assertTrue(ServiceLoader.load(QuizInput.class).stream().noneMatch(p -> p.type() == PracticeQuizPlugin.class));
    }

    @Test
    void oneSheetHasFiveKindsAndUnambiguousVisibleOptions() throws Exception {
        var questions = plugin.read(target).questions();
        assertEquals(List.of(Kind.SINGLE, Kind.MULTIPLE, Kind.TRUE_FALSE, Kind.FILL, Kind.OPEN),
                questions.stream().map(Question::kind).toList());
        assertEquals(List.of("18 ÷ 3 × 2 = ?", "以下哪些式子的值是 0.75？", "−3^2 = 9",
                        "√(49 + 32) − 5 ÷ 4 = ____", "请举例说明怎样检查一个分数和一个小数是否相等。"),
                questions.stream().map(Question::prompt).toList());
        assertEquals(List.of(List.of("3", "6", "12", "18"), List.of("1/4", "3 ÷ 4", "0.7", "1 − 1/4"),
                        List.of("正确", "错误"), List.of(), List.of()),
                questions.stream().map(q -> q.choices().stream().map(Choice::text).toList()).toList());
    }

    @Test
    void reconstructedTargetAndRepeatedReadsKeepStableIdsAndImmutableMaterial() throws Exception {
        var reconstructed = new Target(
                new ItemKey(new SourceKey("practice.quiz", "offline", "arithmetic"), "practice-sheet"), 1, "preview-001");
        var sheet = plugin.read(reconstructed);
        assertEquals(target, sheet.target());
        assertEquals(sheet, new PracticeQuizPlugin().read(target));
        assertEquals(List.of("q-71", "q-28", "q-62", "q-93", "q-45"),
                sheet.questions().stream().map(Question::id).toList());
        assertEquals(List.of("c-308", "c-127", "c-456", "c-209", "c-513", "c-480", "c-827", "c-314", "c-745", "c-601"),
                sheet.questions().stream().flatMap(q -> q.choices().stream()).map(Choice::id).toList());
        var ids = new HashSet<String>();
        for (Question question : sheet.questions()) {
            assertTrue(ids.add(question.id()));
            for (Choice choice : question.choices()) assertTrue(ids.add(choice.id()));
        }
        assertThrows(UnsupportedOperationException.class, () -> sheet.questions().clear());
        assertThrows(UnsupportedOperationException.class, () -> sheet.questions().getFirst().choices().clear());
    }

    @Test
    void mismatchedPluginAccountScopeAndItemFailWithoutLeakingInput() throws Exception {
        var key = target.item();
        var source = key.source();
        for (SourceKey other : List.of(new SourceKey("demo", source.account(), source.scope()),
                new SourceKey(plugin.id(), "other-account", source.scope()),
                new SourceKey(plugin.id(), source.account(), "other-scope"))) {
            reject(new Target(new ItemKey(other, key.localId()), target.revision(), target.attemptId()));
        }
        reject(new Target(new ItemKey(source, "other-item"), target.revision(), target.attemptId()));
        reject(null);
        assertEquals(target, plugin.read(target).target());
    }

    @Test
    void staleOrFutureRevisionAndDifferentAttemptAreNotInterchangeable() {
        reject(new Target(target.item(), target.revision() - 1, target.attemptId()));
        reject(new Target(target.item(), target.revision() + 1, target.attemptId()));
        reject(new Target(target.item(), target.revision(), "preview-002"));
        reject(new Target(target.item(), target.revision(), "PREVIEW-001"));
    }

    @Test
    void interruptionStopsReadAndDoesNotInvalidateLaterUse() throws Exception {
        try {
            Thread.currentThread().interrupt();
            assertThrows(InterruptedException.class, () -> plugin.read(target));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        assertEquals(target, plugin.read(target).target());
    }

    private void reject(Target other) {
        var failure = assertThrows(InputFailure.class, () -> plugin.read(other));
        assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        assertEquals("INVALID_DATA", failure.getMessage());
    }
}
