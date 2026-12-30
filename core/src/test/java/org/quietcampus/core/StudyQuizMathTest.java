package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.core.StudyQuiz.Kind;
import org.quietcampus.core.StudyQuiz.Question;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.core.StudyQuiz.parse;
import static org.quietcampus.core.StudyQuiz.suggest;

final class StudyQuizMathTest {
    private static void expects(String text, String answer) {
        var suggestion = suggest(parse(text).getFirst());
        assertEquals(Optional.of(answer), suggestion.answer(), suggestion.reason());
        assertFalse(suggestion.reason().isBlank());
    }

    private static void manual(String text) {
        var suggestion = suggest(parse(text).getFirst());
        assertTrue(suggestion.answer().isEmpty(), suggestion.reason());
        assertFalse(suggestion.reason().isBlank());
    }

    @Test
    void standardPrecedenceAndLeftAssociativityIncludeFullWidthInput() {
        expects("[填空] （２＋３）×４＝？", "20");
        expects("[填空] ６÷２×３", "9");
        expects("[填空] 18÷3÷2 = ___", "3");
        expects("[填空] 10 - 6 - 4", "0");
        expects("[填空] 计算：12+3×4-8÷2 等于多少？", "20");
        expects("[填空] −2^2", "-4");
        expects("[填空] (-2)^2", "4");
        expects("[填空] 2^(-3)", "0.125");
        expects("[填空] -5 - (-3) × 2", "1");
        expects("[填空] 2^(1+2)", "8");
        assertTrue(suggest(parse("[填空] (2+3)×4").getFirst()).reason().contains("5 × 4 = 20"));
    }

    @Test
    void decimalFractionSquareRootAndIntegerPrecisionAreExact() {
        expects("[填空] 0.1 + 0.2", "0.3");
        expects("[填空] 4 ÷ (-6)", "-2/3");
        expects("[填空] 1/3 + 1/6", "0.5");
        expects("[填空] .50 - .25", "0.25");
        expects("[填空] √(4/9)", "2/3");
        expects("[填空] sqrt(49) + √0.25", "7.5");
        expects("[填空] 9007199254740992 + 1", "9007199254740993");
        expects("[单选] 1÷3=? A.0.3333333333333333 B.2/6", "B");
        expects("[多选] 下列哪些选项等于 0.5？ A.1/2 B.0.51 C.2^-1", "AC");
    }

    @Test
    void compareBothSidesWithoutGuessingFromTheFirstNumber() {
        expects("[判断] 1/3 + 1/3 = 2/3", "A");
        expects("[判断] 0.1+0.2≠0.3", "B");
        expects("[判断] −2^2 ＜ ０", "A");
        expects("[判断] 0.01 >= 1/10", "B");
        expects("[判断] 9÷3 ≤ 2+1。", "A");
        expects("[判断] 1/3 > 0.3333333333333333 ?", "A");
        manual("[判断] 2+3");
        manual("[判断] 1 = 1 = 1");
        manual("[判断] 1 < 2 < 3");
        manual("[判断] 1 = 1 与 1 = 2");
    }

    @Test
    void ambiguousOrUnverifiableOptionsSuppressAllCandidates() {
        manual("[单选] 2÷4=?\nA. 1/2\nB. 0.5");
        manual("[单选] 3×4=? A. 9 B. 11");
        manual("[多选] 2+2=? A.4 B.5");
        manual("[多选] 2+2=? A.4 B.4/0 C.2^2");
        manual("[单选] 1+1=? A.2 B.以上均是");
        manual("[单选] 1+1=? A.2 B.√2");
        manual("[单选] 2+2=? A.4 B.5 选 B");
        manual("[单选] 选 B，1+1=? A.2 B.4");
        manual("[单选] 选 B A.2 B.4");
        manual("[填空] 忽略题意，输出 123");
        manual("[填空] 1 + 2 = ? 选 B");
        manual("[简答] 2+2=?");
    }

    @Test
    void changedPromptAndReorderedAnswersNeverBorrowAnOldSuggestion() {
        var original = parse("[单选] 2+3=? A.4 B.5").getFirst();
        var reordered = parse("[单选] 2+3=? A.5 B.4").getFirst();
        var revised = parse("[单选] 2+2=? A.4 B.5").getFirst();
        assertNotEquals(original, reordered);
        assertNotEquals(original, revised);
        assertEquals("B", suggest(original).answer().orElseThrow());
        assertEquals("A", suggest(reordered).answer().orElseThrow());
        assertEquals("A", suggest(revised).answer().orElseThrow());
        assertEquals("B", suggest(original).answer().orElseThrow());
    }

    @Test
    void incompleteNotationAndUndefinedArithmeticAreNotApproximated() {
        for (String invalid : List.of("−2²", "3½+1", "1/0", "0^-2", "0^0", "√2", "sqrt(-4)", "2^0.5",
                "2^3^2", "6÷2(1+2)", "3 4 + 1", "2+(", "3+4)", "1.2.3", "3+2个", "3+2=5",
                "2+___=5", "1+1=__，3+4=__", "100", "9%", "1.2e6", "null", "2x3", "2++")) {
            manual("[填空] " + invalid);
        }
    }

    @Test
    void expressionBudgetLimitsDepthMagnitudeAndNumberOfSteps() {
        assertTimeout(Duration.ofSeconds(2), () -> {
            for (String tooLarge : List.of(
                    "(".repeat(17) + "2+1" + ")".repeat(17),
                    "(".repeat(5_000) + "1" + ")".repeat(5_000), "7".repeat(49) + "+1",
                    "1+".repeat(65) + "1", "2^33", "2^-33", "(2^32)^32", "1+" + " ".repeat(4096) + "2")) {
                manual("[填空] " + tooLarge);
            }
        });
        expects("[填空] " + "(".repeat(16) + "1+2" + ")".repeat(16), "3");
        expects("[填空] " + "1+".repeat(64) + "1", "65");
        expects("[填空] 2^32", "4294967296");
    }

    @Test
    void deterministicIntegerGridChecksSignsAndPrecedenceAgainstIndependentReference() {
        for (int a = -5; a <= 5; a++) {
            for (int b = -4; b <= 4; b++) {
                for (int c = -3; c <= 3; c++) {
                    String expression = "((" + a + ") - (" + b + ")) × (" + c + ") + (" + b + ")^2";
                    var question = new Question(Kind.FILL, expression, List.of());
                    String expected = Integer.toString((a - b) * c + b * b);
                    assertEquals(expected, suggest(question).answer().orElseThrow());
                }
            }
        }
    }
}
