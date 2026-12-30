package org.quietcampus.desktop;

import org.junit.jupiter.api.Test;
import org.quietcampus.core.StudyQuiz;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StudyQuizRunTest {
    @Test void suggestionsValidateTheEntireSheetAndDoNotReplaceManualChoices() {
        var run = StudyQuizRun.read(StudyQuiz.sample(), List.of());
        run.answer(0, "C");
        var original = run.answers();
        assertThrows(IllegalArgumentException.class, () -> run.applySuggestions(List.of("B")));
        assertThrows(IllegalArgumentException.class,
                () -> run.applySuggestions(List.of("B", "AC", "A", "6\n5", "建议")));
        assertThrows(IllegalArgumentException.class,
                () -> run.applySuggestions(List.of("Z", "AC", "A", "6.5", "建议")));
        assertThrows(IllegalArgumentException.class,
                () -> run.applySuggestions(List.of("B", "AC", "A", "6.5", "字".repeat(2001))));
        assertEquals(original, run.answers());
        var suggestions = List.of("B", "AC", "A", "", "建议");
        assertEquals(3, run.applySuggestions(suggestions));
        assertEquals(0, run.applySuggestions(suggestions));
        assertEquals(List.of("C", "AC", "A", "", "建议"), run.answers());
    }

    @Test void explicitChoiceAndManualTextSurviveApplyAndReopen() {
        var input = StudyQuiz.sample();
        var run = StudyQuizRun.read(input, List.of());
        assertEquals(4, run.suggested());
        assertEquals(0, run.filled());
        run.answer(0, "C");
        run.answer(4, "先计算括号内的部分。");
        assertEquals(3, run.applyEmpty());
        assertEquals(0, run.applyEmpty());
        assertEquals(List.of("C", "AC", "A", "6.5", "先计算括号内的部分。"), run.answers());
        assertEquals(5, run.filled());
        var reopened = StudyQuizRun.read(input, run.saveFor(input));
        assertEquals(run.answers(), reopened.answers());
        assertTrue(reopened.asDocument().contains("C. 24"));
        assertTrue(reopened.asDocument().contains("先计算括号"));
        assertFalse(reopened.asDocument().contains("待补充"));
    }

    @Test void changedStemOrOptionOrderDoesNotCarryOverAnAnswer() {
        String first = "[单选] 2 + 3 = ?\nA. 5\nB. 6";
        String other = "[单选] 2 + 3 = ?\nA. 6\nB. 5";
        var run = StudyQuizRun.read(first, List.of());
        assertTrue(run.saveFor(other).isEmpty());
        run.applyEmpty();
        assertThrows(IllegalStateException.class, () -> run.saveFor(other));
        assertThrows(IllegalStateException.class, () -> run.saveFor(first.replace("2", "3")));
        assertEquals(List.of("A"), run.saveFor(first));
        var edited = StudyQuizRun.read(other, List.of());
        edited.applyEmpty();
        assertEquals(List.of("B"), edited.answers());
    }

    @Test void malformedOrIncompatibleAnswersDoNotDiscardManualReview() {
        var run = StudyQuizRun.read(StudyQuiz.sample(), List.of());
        assertThrows(IllegalArgumentException.class, () -> run.answer(0, "AA"));
        assertThrows(IllegalArgumentException.class, () -> run.answer(1, "CA"));
        assertThrows(IllegalArgumentException.class, () -> run.answer(1, "X"));
        assertThrows(IllegalArgumentException.class, () -> run.answer(4, "a".repeat(2001)));
        assertThrows(IllegalArgumentException.class, () -> StudyQuizRun.read(StudyQuiz.sample(), List.of("B")));
        assertEquals(0, run.filled());
        assertTrue(run.asDocument().contains("待补充"));
    }

    @Test void unknownOrAmbiguousAnswersRemainBlankInPrintedReview() {
        var run = StudyQuizRun.read("[填空] 含有单位的题 ____\n\n[简答] 试分析影响因素。", List.of());
        assertEquals(0, run.applyEmpty());
        assertEquals(2, run.asDocument().lines().filter(line -> line.contains("待补充")).count());
        run.answer(1, "甲\n乙");
        assertTrue(run.asDocument().contains("甲\n乙"));
        assertEquals(1, run.filled());
    }
}
