package org.quietcampus.core.material.html;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput;
import org.quietcampus.api.QuizInput.Choice;
import org.quietcampus.api.QuizInput.Kind;
import org.quietcampus.api.QuizInput.Question;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.QuizExchange;
import org.quietcampus.core.QuizReview;
import org.quietcampus.core.material.MaterialAnswers;
import org.quietcampus.core.material.MaterialMarkdown;
import org.quietcampus.core.material.QuestionMaterial;

import java.util.ArrayList;
import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HtmlMaterialMappingTest {
    @Test
    void htmlMaterialsMapFiveKindsAndOriginalIdsThroughFixedStandIn() throws Exception {
        try (var catalog = new PluginCatalog(List.of(
                new HtmlMaterialFixture.DemoQuizPlugin(HtmlMaterialFixture.QUESTIONS)))) {
            var original = catalog.readQuiz(HtmlMaterialFixture.TARGET, CampusPlugin.Origin.DEMO);
            var fresh = catalog.readQuiz(HtmlMaterialFixture.TARGET, CampusPlugin.Origin.DEMO);
            var materials = HtmlMaterialFixture.materials(original);

            for (int i = 0; i < materials.size(); i++) {
                if (i == 5) {
                    assertTrue(materials.get(i).requiresReview());
                    assertTrue(materials.get(i).stem().issues()
                            .contains(MaterialMarkdown.Issue.MISSING_IMAGE));
                } else {
                    assertFalse(materials.get(i).requiresReview(), "Unexpected review at " + i);
                }
            }
            assertEquals("函数 $f(x)=\\frac{1}{x-1}$ 的定义域是？",
                    materials.get(0).stem().markdown());
            assertEquals("$x \\neq 1$", materials.get(0).optionMaterials().get(0).markdown());
            assertTrue(materials.get(1).stem().markdown().contains("$x+y=5$"));
            assertTrue(materials.get(1).stem().markdown().contains("| 组 | x | y |"));
            assertTrue(materials.get(1).stem().markdown().contains("| 甲 | 2 | 3 |"));
            assertTrue(materials.get(4).stem().markdown().contains("H$_{\\text{2}}$O"));
            assertTrue(materials.get(4).stem().markdown().contains("• 写出位置"));
            assertTrue(materials.get(4).stem().markdown().contains("“2”"));

            String received = HtmlMaterialFixture.modelPrompt(original, materials);
            String reply = fixedStandIn(received, materials);
            var draft = MaterialAnswers.draft(original, HtmlMaterialFixture.REQUEST, reply, fresh, materials);

            assertEquals(8, draft.values().size());
            assertEquals(HtmlMaterialFixture.TARGET, draft.source().target());
            assertEquals(List.of(
                    new QuizDraft.Select("html-q-formula", List.of("html-q1-a")),
                    new QuizDraft.Select("html-q-table", List.of("html-q2-a", "html-q2-d")),
                    new QuizDraft.Select("html-q-truefalse", List.of("html-q3-false")),
                    new QuizDraft.Write("html-q-fill", "5"),
                    new QuizDraft.Write("html-q-open", "写出位置。\n说明作用。"),
                    new QuizDraft.Review("html-q-image"),
                    new QuizDraft.Select("html-q-same-a", List.of("html-q7-a")),
                    new QuizDraft.Select("html-q-same-b", List.of("html-q8-b"))), draft.values());

            var raw = new QuizExchange(original, HtmlMaterialFixture.REQUEST)
                    .draft(reply, fresh);
            assertEquals(new QuizDraft.Select("html-q-image", List.of("html-q6-a")),
                    raw.values().get(5));
            for (int i = 0; i < raw.values().size(); i++) {
                if (i != 5) assertEquals(raw.values().get(i), draft.values().get(i));
            }
            assertEquals(original.questions().get(6).prompt(), original.questions().get(7).prompt());
            assertEquals(original.questions().get(6).options(), original.questions().get(7).options());
            assertEquals("html-q-same-a", draft.source().questions().get(6).id());
            assertEquals("html-q-same-b", draft.source().questions().get(7).id());
            assertNotEquals(draft.values().get(6), draft.values().get(7));
            assertFalse(draft.toString().contains("html-q"));
        }
    }

    @Test
    void missingImageOnStemOrOptionForcesReviewAtTheSamePosition() throws Exception {
        var original = HtmlMaterialFixture.review(
                HtmlMaterialFixture.QUESTIONS, HtmlMaterialFixture.TARGET);
        var fresh = HtmlMaterialFixture.review(
                HtmlMaterialFixture.QUESTIONS, HtmlMaterialFixture.TARGET);
        var materials = new ArrayList<>(HtmlMaterialFixture.materials(original));

        var first = materials.getFirst();
        var optionResults = new ArrayList<>(first.optionMaterials());
        optionResults.set(0, HtmlMaterial.render("<p>x≠1</p><img alt=\"\">"));
        materials.set(0, new QuestionMaterial(first.prompt(), first.options(), first.stem(), optionResults));

        var draft = MaterialAnswers.draft(original, HtmlMaterialFixture.REQUEST,
                HtmlMaterialFixture.VALID_JSON, fresh, materials);
        assertEquals(8, draft.values().size());
        assertEquals(new QuizDraft.Review("html-q-formula"), draft.values().get(0));
        assertEquals(new QuizDraft.Review("html-q-image"), draft.values().get(5));
        assertEquals(new QuizDraft.Select("html-q-same-a", List.of("html-q7-a")), draft.values().get(6));
        assertEquals(new QuizDraft.Select("html-q-same-b", List.of("html-q8-b")), draft.values().get(7));
    }

    @Test
    void materialContentOrderAndCountMismatchesRejectTheWholeRequest() throws Exception {
        var original = HtmlMaterialFixture.review(
                HtmlMaterialFixture.QUESTIONS, HtmlMaterialFixture.TARGET);
        var fresh = HtmlMaterialFixture.review(
                HtmlMaterialFixture.QUESTIONS, HtmlMaterialFixture.TARGET);
        var materials = HtmlMaterialFixture.materials(original);

        var reversed = new ArrayList<>(materials);
        for (int i = 0; i < materials.size(); i++) {
            reversed.set(i, materials.get(materials.size() - 1 - i));
        }
        assertInvalidMaterial(original, fresh, reversed);
        assertInvalidMaterial(original, fresh, materials.subList(0, materials.size() - 1));

        var first = materials.getFirst();
        var changedPrompt = new ArrayList<>(materials);
        changedPrompt.set(0, new QuestionMaterial("另一段题干", first.options(),
                first.stem(), first.optionMaterials()));
        assertInvalidMaterial(original, fresh, changedPrompt);

        var optionOrder = new ArrayList<>(materials);
        var swappedContent = new ArrayList<>(first.options());
        Collections.swap(swappedContent, 0, 1);
        optionOrder.set(0, new QuestionMaterial(first.prompt(), swappedContent,
                first.stem(), first.optionMaterials()));
        assertInvalidMaterial(original, fresh, optionOrder);

        var nullItem = new ArrayList<>(materials);
        nullItem.set(4, null);
        assertInvalidMaterial(original, fresh, nullItem);
        assertThrows(IllegalArgumentException.class, () -> new QuestionMaterial(
                first.prompt(), first.options(), first.stem(),
                first.optionMaterials().subList(0, first.optionMaterials().size() - 1)));

        var before = new ArrayList<>(materials);
        var valid = MaterialAnswers.draft(original, HtmlMaterialFixture.REQUEST,
                HtmlMaterialFixture.VALID_JSON, fresh, materials);
        assertEquals(new QuizDraft.Review("html-q-image"), valid.values().get(5));
        assertEquals(8, materials.size());
        assertEquals(before, materials);
    }

    @Test
    void wrongRequestMalformedReplyAndStaleSnapshotsRejectTheDraft() throws Exception {
        var original = HtmlMaterialFixture.review(
                HtmlMaterialFixture.QUESTIONS, HtmlMaterialFixture.TARGET);
        var fresh = HtmlMaterialFixture.review(
                HtmlMaterialFixture.QUESTIONS, HtmlMaterialFixture.TARGET);
        var materials = HtmlMaterialFixture.materials(original);

        String wrong = HtmlMaterialFixture.VALID_JSON.replace(
                HtmlMaterialFixture.REQUEST.toString(), "99999999-9999-4999-8999-999999999999");
        assertInvalidReply(original, fresh, wrong, materials);
        assertInvalidReply(original, fresh, HtmlMaterialFixture.VALID_JSON.replace(
                "{\"question\":\"Q8\",\"choices\":[\"B\"]},", ""), materials);
        assertInvalidReply(original, fresh, HtmlMaterialFixture.VALID_JSON.replace(
                "{\"question\":\"Q8\",\"choices\":[\"B\"]}",
                "{\"question\":\"Q8\",\"choices\":[\"B\"],\"action\":\"choose\"}"), materials);

        var revision = new QuizInput.Target(HtmlMaterialFixture.TARGET.item(),
                HtmlMaterialFixture.TARGET.revision() + 1, HtmlMaterialFixture.TARGET.attemptId());
        var staleRevision = HtmlMaterialFixture.review(HtmlMaterialFixture.QUESTIONS, revision);
        var staleError = assertThrows(ConcurrentModificationException.class,
                () -> MaterialAnswers.draft(original, HtmlMaterialFixture.REQUEST,
                        HtmlMaterialFixture.VALID_JSON, staleRevision, materials));
        assertEquals("Quiz changed", staleError.getMessage());

        var reorderedQuestions = HtmlMaterialFixture.review(
                HtmlMaterialFixture.QUESTIONS.reversed(), HtmlMaterialFixture.TARGET);
        assertThrows(ConcurrentModificationException.class,
                () -> MaterialAnswers.draft(original, HtmlMaterialFixture.REQUEST,
                        HtmlMaterialFixture.VALID_JSON, reorderedQuestions, materials));

        var changedQuestions = new ArrayList<>(HtmlMaterialFixture.QUESTIONS);
        var first = changedQuestions.getFirst();
        changedQuestions.set(0, new Question(first.id(), first.kind(), first.prompt(),
                first.choices().reversed()));
        var reorderedOptions = HtmlMaterialFixture.review(
                changedQuestions, HtmlMaterialFixture.TARGET);
        assertThrows(ConcurrentModificationException.class,
                () -> MaterialAnswers.draft(original, HtmlMaterialFixture.REQUEST,
                        HtmlMaterialFixture.VALID_JSON, reorderedOptions, materials));
    }

    @Test
    void duplicateIdsCannotBeHiddenByHtmlOrRepairedByTheCatalog() {
        var first = HtmlMaterialFixture.QUESTIONS.getFirst();
        var duplicateQuestion = assertThrows(IllegalArgumentException.class,
                () -> new QuizInput.Sheet(HtmlMaterialFixture.TARGET, List.of(first, first)));
        assertEquals("Duplicate question id", duplicateQuestion.getMessage());
        assertFalse(duplicateQuestion.getMessage().contains("html-q-formula"));

        var duplicateChoice = assertThrows(IllegalArgumentException.class,
                () -> new Question("html-q-new", Kind.SINGLE, "合成题干",
                        List.of(new Choice("duplicate-id", "甲"), new Choice("duplicate-id", "乙"))));
        assertEquals("Ambiguous quiz choice", duplicateChoice.getMessage());
        var duplicateVisible = assertThrows(IllegalArgumentException.class,
                () -> new Question("html-q-new", Kind.SINGLE, "合成题干",
                        List.of(new Choice("one", "同字"), new Choice("two", " 同字 "))));
        assertEquals("Ambiguous quiz choice", duplicateVisible.getMessage());

        var failure = assertThrows(InputFailure.class, () -> HtmlMaterialFixture.review(
                List.of(first, first), HtmlMaterialFixture.TARGET));
        assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        assertNull(failure.getCause());
        assertFalse(failure.getMessage().contains("html-q-formula"));
    }

    @Test
    void replayIsStatelessAndUsesRedactedToStrings() throws Exception {
        var original = HtmlMaterialFixture.review(
                HtmlMaterialFixture.QUESTIONS, HtmlMaterialFixture.TARGET);
        var fresh = HtmlMaterialFixture.review(
                HtmlMaterialFixture.QUESTIONS, HtmlMaterialFixture.TARGET);
        var materials = new ArrayList<>(HtmlMaterialFixture.materials(original));
        var before = new ArrayList<>(materials);

        var first = MaterialAnswers.draft(original, HtmlMaterialFixture.REQUEST,
                HtmlMaterialFixture.VALID_JSON, fresh, materials);
        var second = MaterialAnswers.draft(original, HtmlMaterialFixture.REQUEST,
                HtmlMaterialFixture.VALID_JSON, fresh, materials);
        assertEquals(first, second);
        assertNotSame(first, second);
        assertEquals(before, materials);
        assertEquals("QuizDraft[count=8]", first.toString());
        assertFalse(first.values().toString().contains("html-q"));
        assertFalse(materials.getFirst().toString().contains("函数"));
        assertFalse(materials.getFirst().stem().toString().contains("函数"));
        assertFalse(materials.getFirst().optionMaterials().toString().contains("x≠1"));
        assertFalse(materials.get(5).stem().toString().contains("观察图"));
    }

    private static String fixedStandIn(String received, List<QuestionMaterial> materials) {
        for (int i = 1; i <= 8; i++) {
            assertTrue(received.contains("Q" + i + " ["), "Q label missing from stand-in request");
        }
        for (var material : materials) {
            assertTrue(received.contains(material.stem().markdown()), "Stem Markdown not received");
            for (var option : material.optionMaterials()) {
                assertTrue(received.contains(option.markdown()), "Option Markdown not received");
            }
        }
        assertTrue(received.contains("$f(x)=\\frac{1}{x-1}$"));
        assertTrue(received.contains("| 组 | x | y |"));
        assertTrue(received.contains("$_{\\text{2}}$"));
        assertFalse(received.contains("<p>"));
        assertFalse(received.contains("data-latex"));
        assertFalse(received.contains("synthetic-image"));
        assertFalse(received.contains("href="));
        return HtmlMaterialFixture.VALID_JSON;
    }

    private static void assertInvalidMaterial(QuizReview original, QuizReview fresh,
                                              List<QuestionMaterial> materials) {
        var error = assertThrows(IllegalArgumentException.class,
                () -> MaterialAnswers.draft(original, HtmlMaterialFixture.REQUEST,
                        HtmlMaterialFixture.VALID_JSON, fresh, materials));
        assertEquals("Invalid quiz material", error.getMessage());
        assertNull(error.getCause());
    }

    private static void assertInvalidReply(QuizReview original, QuizReview fresh, String reply,
                                           List<QuestionMaterial> materials) {
        var error = assertThrows(IllegalArgumentException.class,
                () -> MaterialAnswers.draft(original, HtmlMaterialFixture.REQUEST, reply, fresh, materials));
        assertEquals("Invalid quiz reply", error.getMessage());
        assertNull(error.getCause());
    }
}
