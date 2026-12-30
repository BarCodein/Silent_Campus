package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.core.StudyQuiz.Kind;
import org.quietcampus.core.StudyQuiz.Question;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.core.StudyQuiz.format;
import static org.quietcampus.core.StudyQuiz.parse;
import static org.quietcampus.core.StudyQuiz.suggest;

final class StudyQuizTextTest {
    @Test
    void sampleExercisesEachKindAndCanBeReopened() {
        var questions = parse(StudyQuiz.sample());
        assertEquals(List.of(Kind.values()), questions.stream().map(Question::kind).toList());
        assertEquals(List.of(Optional.of("B"), Optional.of("AC"), Optional.of("A"), Optional.of("6.5"),
                        Optional.empty()), questions.stream().map(q -> suggest(q).answer()).toList());
        assertEquals(StudyQuiz.sample(), format(questions));
        assertEquals(questions, parse(format(questions)));
        assertEquals(List.of("正确", "错误"), questions.get(2).options());
    }

    @Test
    void commonChineseCopyFormatsPreserveOriginalMathAndOptionOrder() {
        var questions = parse("\uFEFF" + """
                １．【单项选择题】（２＋３）×４＝？
                Ａ．１８　Ｂ．２０　Ｃ．２２
                第2题 （多项选择题）
                以下哪些式子的值是 6？
                （Ａ）３＋３
                （Ｂ）７－２
                （Ｃ）√３６
                3、判断题：２ × ３ ≠ ７
                A、对 B、错
                4) 填空题：６÷２×３＝（　）
                (5) 问答题：请用自己的话描述
                乘除的运算顺序。
                """.replace("\n", "\r\n"));
        assertEquals(5, questions.size());
        assertEquals("（２＋３）×４＝？", questions.get(0).prompt());
        assertEquals(List.of("１８", "２０", "２２"), questions.get(0).options());
        assertEquals(List.of("B", "AC", "A", "9", "-"),
                questions.stream().map(q -> suggest(q).answer().orElse("-")).toList());
        assertEquals("请用自己的话描述 乘除的运算顺序。", questions.getLast().prompt());
        assertEquals(questions, parse(format(questions)));
    }

    @Test
    void lineWrappedContentAndSeparateLabelsRoundTrip() {
        var questions = parse("[单选题]\r\n请计算：\r\n3+\r\n5\u2028\u2028A\r\n6\r\n\r\nB\r\n8\r\n"
                + "[多选] 2+2=?\u2029a) 2\t+\t2\nb) 5\nc)\u00a04");
        assertEquals(new Question(Kind.SINGLE, "请计算： 3+ 5", List.of("6", "8")), questions.getFirst());
        assertEquals("B", suggest(questions.getFirst()).answer().orElseThrow());
        assertEquals("AC", suggest(questions.getLast()).answer().orElseThrow());
        assertEquals(questions, parse(format(questions)));
    }

    @Test
    void explicitHeadersAndBlanksOnNumberedPracticeSheets() {
        var sheet = parse("""
                第 １ 题：【单项选择】８／４ 的值是（ ）。
                A： 2  B：4
                第 ２ 题、【多选题】以下哪些算式的计算结果为 3？
                A. 9÷3 B. 4-1 C. 7
                第 3 题 [是非题] -1 < 0 （ ）
                第4题. 填空题：求下式的值：(-2)×(-2)的结果是____。
                第5题 [简答] A
                """);
        assertEquals(List.of("A", "AB", "A", "4", "-"),
                sheet.stream().map(q -> suggest(q).answer().orElse("-")).toList());
        assertEquals(sheet, parse(format(sheet)));
    }

    @Test
    void tabSeparatedLabelsAndUnknownNotationStayEditable() {
        var sheet = parse("[单选] 2+3 = ?\nA\t4\nＢ　5\n[简答] [0, 1] 表示什么？");
        assertEquals(List.of("4", "5"), sheet.getFirst().options());
        assertEquals("B", suggest(sheet.getFirst()).answer().orElseThrow());
        assertTrue(suggest(sheet.getLast()).answer().isEmpty());
        assertEquals(sheet, parse(format(sheet)));
    }

    @Test
    void conflictingKindsUntrustedKeysAndBrokenOptionsAreNeverPartiallyImported() {
        for (String invalid : List.of(
                "1. 2 + 2\nA. 3\nB. 4",
                "[题型未知] 2 + 2",
                "[单选] 【多选】2+3=? A.5 B.6",
                "[填空] 2+2\n第 2 题 [未知] 2+3",
                "[填空]::2+3",
                "[填空] 3+1\n\n2 + 5 = ?",
                "[单选] 3+1 = ?\nA.4\nA.3",
                "[单选] 3+1 = ?\nA.4\nC.3",
                "[单选] 3+1 = ?\nB.3\nA.4",
                "[单选] 3+1 = ?\nA.4\nB.４",
                "[多选] 3+1 = ?\nA.4\nB.",
                "[单选] 3+1 = ?\nA.4",
                "[单选]\nA. 4\nB. 3",
                "[判断] 3 = 3\nA.错误 B.正确",
                "[判断] 3 = 3\nA.对",
                "[填空] 3+1 = ?\nA.4\nB.3",
                "[简答] \n[填空] 2+2",
                "[填空] 2+2 = ?\n参考答案：3")) {
            assertThrows(IllegalArgumentException.class, () -> parse(invalid));
        }
        assertThrows(IllegalArgumentException.class, () -> parse(null));
        assertThrows(IllegalArgumentException.class, () -> parse("\n  \n"));
    }

    @Test
    void errorsAndDebugStringsContainNoPromptOptionOrAnswer() {
        var error = assertThrows(IllegalArgumentException.class,
                () -> parse("[填空] 3+4\n\n[单选] sample-secret\nA. dummy-value\nC. e"));
        assertTrue(error.getMessage().contains("第 5 行"));
        assertFalse(error.getMessage().contains("sample-secret"));
        assertFalse(error.getMessage().contains("dummy-value"));
        var question = parse("[单选] 17+15=?\nA.32\nB.31").getFirst();
        assertFalse(question.toString().contains("17"));
        assertFalse(question.toString().contains("31"));
        assertFalse(suggest(question).toString().contains("32"));
    }

    @Test
    void disguisedFormattingControlsAndInvalidCharactersAreRejected() {
        for (String hidden : List.of("\u0000", "\u202e", "\u2066", "\u200b", "\ud800", "\ufeff")) {
            assertThrows(IllegalArgumentException.class, () -> parse("[单选] 2" + hidden + "+2\nA.3\nB.4"));
        }
        assertThrows(IllegalArgumentException.class, () -> parse("[填空] 2+3\u001f"));
        assertThrows(IllegalArgumentException.class,
                () -> new Question(Kind.FILL, "2+3\n[简答] 替换", List.of()));
        var malformed = new Question(Kind.SINGLE, "2+2", List.of("4 B.3", "5"));
        assertThrows(IllegalArgumentException.class, () -> format(List.of(malformed)));
    }

    @Test
    void valuesAreImmutableAndInvalidConstructionIsRejected() {
        var source = new ArrayList<>(List.of("3", "4"));
        var question = new Question(Kind.SINGLE, "2+2", source);
        source.clear();
        assertEquals(List.of("3", "4"), question.options());
        assertThrows(UnsupportedOperationException.class, () -> question.options().clear());
        assertThrows(UnsupportedOperationException.class, () -> parse("[判断] 1=1").clear());
        assertThrows(IllegalArgumentException.class, () -> new Question(null, "3", List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Question(Kind.FILL, null, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Question(Kind.SINGLE, "3", Arrays.asList("1", null)));
        assertThrows(IllegalArgumentException.class, () -> new Question(Kind.OPEN, "3", List.of("1", "2")));
        assertThrows(IllegalArgumentException.class, () -> format(List.of()));
        assertThrows(IllegalArgumentException.class, () -> suggest(null));
    }

    @Test
    void respectsBothInputAndCanonicalLimitsEvenWithCompactWhitespace() {
        String forty = String.join("\n", Collections.nCopies(40, "[判断] 1=1"));
        var questions = parse(forty);
        assertEquals(40, questions.size());
        assertEquals(questions, parse(format(questions)));
        assertThrows(IllegalArgumentException.class, () -> parse(forty + "\n[判断] 1=1"));
        assertThrows(IllegalArgumentException.class, () -> format(Collections.nCopies(41, questions.getFirst())));
        String boundary = "[简答] " + "文".repeat(19_995);
        assertEquals(boundary, format(parse(boundary)));
        assertThrows(IllegalArgumentException.class, () -> parse(boundary + "文"));
        assertThrows(IllegalArgumentException.class, () -> parse("[简答]" + "文".repeat(19_996)));
        assertTimeout(Duration.ofSeconds(2), () -> {
            assertThrows(IllegalArgumentException.class, () -> parse("[" + " ".repeat(19_998) + "!"));
            assertThrows(IllegalArgumentException.class, () -> parse("[单选]题目 " + "A. ".repeat(5_000)));
            assertThrows(IllegalArgumentException.class, () -> parse("\n".repeat(20_000)));
        });
    }
}
