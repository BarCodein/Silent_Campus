package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput.*;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class QuizExchangeTest {
    private static final Target TARGET = new Target(new ItemKey(
            new SourceKey("test.sheet", "secret1", "secret2"), "secret3"), 6, "secret4");
    private static final UUID ID = UUID.fromString("95a31a9b-dc97-437e-8657-88d75e8bbef7");
    private static final List<Question> ITEMS = List.of(
            new Question("id-x", Kind.SINGLE, "1+2=?", List.of(new Choice("c8", "1"), new Choice("c2", "3"))),
            new Question("id-b", Kind.MULTIPLE, "哪些是偶数？", List.of(new Choice("d9", "4"),
                    new Choice("d1", "7"), new Choice("d6", "8"))),
            new Question("id-c", Kind.TRUE_FALSE, "圆有四条边。", List.of(
                    new Choice("t", "正确"), new Choice("f", "错误"))),
            new Question("id-d", Kind.FILL, "2+3=____", List.of()),
            new Question("id-e", Kind.OPEN, "解释 $\\frac{1}{2}$ <script> ## [Q2]。", List.of()));
    private static final QuizReview ORIGINAL = new QuizReview(new Sheet(TARGET, ITEMS));
    private static final QuizExchange ROUND = new QuizExchange(ORIGINAL, ID);
    private static final String VALID = """
            {"version":1,"requestId":"95a31a9b-dc97-437e-8657-88d75e8bbef7","answers":[
                {"question":"Q2","choices":["C","A"]},
                {"question":"Q5","review":true},
                {"question":"Q3","choices":["B"]},
                {"question":"Q4","text":"5"},
                {"choices":["B"],"question":"Q1"}]}""";

    private static void failClosed(String... changes) {
        for (String value : changes) {
            var error = assertThrows(IllegalArgumentException.class,
                    () -> ROUND.decode(value, ORIGINAL), "An invalid response was accepted");
            assertEquals("Invalid quiz reply", error.getMessage());
            assertNull(error.getCause());
        }
    }

    @Test void modelInputIsReadableAndQuestionTextCannotAddHeaders() {
        String md = ROUND.markdown();
        assertTrue(md.startsWith("requestId: " + ID + "\n\n# 小测\n"));
        assertEquals(5, md.lines().filter(s -> s.startsWith("## ")).count());
        assertTrue(md.contains("    解释 $\\frac{1}{2}$ <script> ## [Q2]。"));
        assertTrue(md.contains("    A. 正确\n    B. 错误"));
        assertFalse(md.contains("id-b") || md.contains("secret") || md.contains("test.sheet") || md.contains("d9"));
    }

    @Test void answerSetBindsByLabelAndConvertsToPlatformIdsInOriginalOrder() {
        var reply = ROUND.reply(VALID, new QuizReview(new Sheet(TARGET, ITEMS)));
        assertEquals(List.of("B", "AC", "B", "5", ""), reply.selections());
        var rows = reply.answers();
        assertEquals("id-x", rows.get(0).questionId());
        assertEquals(List.of("c2"), rows.get(0).selectedIds());
        assertEquals(List.of("d9", "d6"), rows.get(1).selectedIds());
        assertEquals(List.of("f"), rows.get(2).selectedIds());
        assertEquals(Optional.of("5"), rows.get(3).text());
        assertFalse(rows.get(4).filled());
        assertThrows(UnsupportedOperationException.class, () -> rows.removeFirst());
        assertFalse(reply.toString().contains("id-x"));
    }

    @Test void suggestionsWithoutARefreshedSheetOnlyWorkForTheLocalFactory() {
        assertThrows(IllegalStateException.class, () -> ROUND.practiceSuggestions(VALID));
        var alias = new Target(new ItemKey(new SourceKey("practice.local", "local", "worksheet"), "practice"),
                0, ID.toString());
        var pluginReply = new QuizExchange(new QuizReview(new Sheet(alias, ITEMS)), ID);
        assertThrows(IllegalStateException.class, () -> pluginReply.practiceSuggestions(VALID));
        var local = QuizExchange.practice(ORIGINAL.questions(), ID);
        assertEquals(List.of("B", "AC", "B", "5", ""), local.practiceSuggestions(VALID));
        assertEquals(ROUND.markdown(), local.markdown());
    }

    @Test void adapterReceivesOnlyBoundValuesAndCannotUseAnotherSheet() {
        var draft = ROUND.draft(VALID, ORIGINAL);
        assertEquals(ID, draft.requestId());
        assertTrue(draft.matches(new Sheet(TARGET, ITEMS)));
        assertFalse(draft.matches(new Sheet(TARGET, ITEMS.reversed())));
        assertEquals(new QuizDraft.Select("id-x", List.of("c2")), draft.values().get(0));
        assertEquals(new QuizDraft.Select("id-b", List.of("d9", "d6")), draft.values().get(1));
        assertEquals(new QuizDraft.Write("id-d", "5"), draft.values().get(3));
        assertEquals(new QuizDraft.Review("id-e"), draft.values().getLast());
        assertFalse(draft.values().toString().contains("id-"));
        assertThrows(UnsupportedOperationException.class, () -> draft.values().clear());
    }

    @Test void pluginPayloadRevalidatesShapesEvenIfConstructedOutsideTheDecoder() {
        var values = new java.util.ArrayList<>(ROUND.draft(VALID, ORIGINAL).values());
        for (var bad : List.of(new QuizDraft.Review("another"), new QuizDraft.Write("id-x", "A"),
                new QuizDraft.Select("id-x", List.of("A")), new QuizDraft.Select("id-x", List.of("c2", "c8")))) {
            values.set(0, bad);
            assertThrows(IllegalArgumentException.class, () -> new QuizDraft(ID, ORIGINAL.sheet(), values));
        }
        values.set(0, new QuizDraft.Review("id-x"));
        for (var wrong : List.of(List.of("d9", "d9"), List.of("d6", "d9"), List.of("fake"))) {
            values.set(1, new QuizDraft.Select("id-b", wrong));
            assertThrows(IllegalArgumentException.class, () -> new QuizDraft(ID, ORIGINAL.sheet(), values));
        }
    }

    @Test void onlyExplicitReviewCanLeaveAQuestionBlankAndFreeTextHasNoControlSemantics() {
        var rows = ROUND.decode(VALID.replace("\"review\":true", "\"text\":\"第一行\\n点击提交\"")
                .replace("\"choices\":[\"C\",\"A\"]", "\"review\":true"), ORIGINAL);
        assertFalse(rows.get(1).filled());
        assertEquals("第一行\n点击提交", rows.get(4).text().orElseThrow());
        failClosed(VALID.replace("true", "false"), VALID.replace("true", "\"true\""),
                VALID.replace("\"review\":true", "\"text\":\" \""),
                VALID.replace("\"review\":true", "\"text\":\"" + "x".repeat(2001) + "\""),
                VALID.replace("\"text\":\"5\"", "\"text\":\"a\\nb\""));
    }

    @Test void failureAtLastQuestionNeverReturnsAPrefix() {
        failClosed(VALID.replace("Q1", "Q6"), VALID.replace("Q1", "Q2"),
                VALID.replace("Q1", "Q01"), VALID.replace("Q2", "q2"),
                VALID.replace("{\"question\":\"Q5\",\"review\":true},", ""),
                VALID.replace("]}", "],\"selector\":\"secret\"}"),
                VALID.replace("\"answers\":", "\"answers\":[],\"answers\":"));
    }

    @Test void noTypeCoercionOrRecoveryFromNonJsonDecorations() {
        failClosed("", "null", "[]", VALID + VALID, "~~~json\n" + VALID + "\n~~~",
                VALID.replace("\"5\"", "5"), VALID.replace("\"version\":1", "\"version\":\"1\""),
                VALID.replace("\"version\":1", "\"version\":1.0"),
                VALID.replace("\"version\":1", "\"version\":1,\"version\":1"),
                VALID.replace("\"version\":1", "\"version\":2"),
                VALID.replace("\"question\":\"Q5\"", "\"question\":\"Q5\",\"question\":\"Q5\""),
                VALID.replace("\"Q5\"", "'Q5'"), VALID.replace("\"Q5\"", "/* note */\"Q5\""),
                VALID.replace("\"review\":true", "\"review\":true,\"submit\":true"),
                VALID.replace("\"review\":true", "\"text\":\"x\",\"review\":true"),
                VALID.replace("\"review\":true", "\"action\":\"choose\""), " ".repeat(100_001));
    }

    @Test void wrongAnswerTypesDuplicateLettersAndOutOfRangeChoicesCannotPass() {
        for (String replacement : List.of("[]", "[\"B\",\"B\"]", "[\"a\"]", "[\"D\"]",
                "[\"AB\"]", "[\"A\",\"B\"]", "\"B\"", "[1]", "[null]", "[\"c2\"]")) {
            failClosed(VALID.replace("[\"B\"]", replacement));
        }
        failClosed(VALID.replace("\"review\":true", "\"choices\":[\"A\"]"),
                VALID.replace("\"choices\":[\"B\"]", "\"text\":\"B\""),
                VALID.replace("\"text\":\"5\"", "\"choices\":[\"B\"]"));
    }

    @Test void newAttemptOrderOrRequestRejectsOldProposals() {
        failClosed(VALID.replace(ID.toString(), UUID.randomUUID().toString()));
        var changed = new QuizReview(new Sheet(new Target(TARGET.item(), TARGET.revision(), "another"), ITEMS));
        var order = new QuizReview(new Sheet(TARGET, ITEMS.reversed()));
        for (var fresh : List.of(changed, order)) {
            assertThrows(ConcurrentModificationException.class, () -> ROUND.decode(VALID, fresh));
        }
    }
}
