package org.quietcampus.core.material;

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

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaterialAnswersTest {
    @Test
    void demoSnapshotMapsAllFiveKindsAndOriginalIds() throws Exception {
        try (var catalog = new PluginCatalog(List.of(
                new MaterialFixtures.DemoQuizPlugin(MaterialFixtures.QUESTIONS)))) {
            var original = catalog.readQuiz(MaterialFixtures.TARGET, CampusPlugin.Origin.DEMO);
            var fresh = catalog.readQuiz(MaterialFixtures.TARGET, CampusPlugin.Origin.DEMO);
            var materials = MaterialFixtures.materials(original);
            for (int i = 0; i < materials.size(); i++) {
                if (i == 5) {
                    assertTrue(materials.get(i).requiresReview(), "The missing-figure stem is flagged");
                } else {
                    assertFalse(materials.get(i).requiresReview(), "Unexpected review at " + i);
                }
            }

            var raw = new QuizExchange(original, MaterialFixtures.REQUEST)
                    .draft(MaterialFixtures.VALID_JSON, fresh);
            var draft = MaterialAnswers.draft(original, MaterialFixtures.REQUEST,
                    MaterialFixtures.VALID_JSON, fresh, materials);

            assertEquals(MaterialFixtures.REQUEST, draft.requestId());
            assertEquals(original.target(), draft.source().target());
            assertEquals(9, draft.values().size());
            assertEquals(List.of(
                    new QuizDraft.Select("q-single-formula", List.of("opt-f1")),
                    new QuizDraft.Select("q-multiple", List.of("opt-m2", "opt-m4")),
                    new QuizDraft.Select("q-judge", List.of("opt-false")),
                    new QuizDraft.Write("q-fill", "5"),
                    new QuizDraft.Write("q-open", "位移与时间的比值。\n方向与位移相同。"),
                    new QuizDraft.Review("q-image"),
                    new QuizDraft.Select("q-same-a", List.of("sa-1")),
                    new QuizDraft.Select("q-same-b", List.of("sb-2")),
                    new QuizDraft.Select("q-table", List.of("opt-t2"))), draft.values());

            // Only the independently flagged figure question is overridden; all other raw IDs survive.
            assertEquals(new QuizDraft.Select("q-image", List.of("opt-p1")), raw.values().get(5));
            for (int i = 0; i < raw.values().size(); i++) {
                if (i != 5) assertEquals(raw.values().get(i), draft.values().get(i));
            }
            assertEquals("q-same-a", draft.source().questions().get(6).id());
            assertEquals("q-same-b", draft.source().questions().get(7).id());
            assertEquals(original.questions().get(6).prompt(), original.questions().get(7).prompt());
            assertEquals(original.questions().get(6).options(), original.questions().get(7).options());
            assertNotEquals(draft.values().get(6), draft.values().get(7));
            assertFalse(draft.toString().contains("q-"));
        }
    }

    @Test
    void missingStemOrOptionForcesReviewWithoutShiftingLaterQuestions() throws Exception {
        var original = MaterialFixtures.review(MaterialFixtures.QUESTIONS, MaterialFixtures.TARGET);
        var fresh = MaterialFixtures.review(MaterialFixtures.QUESTIONS, MaterialFixtures.TARGET);
        var materials = new ArrayList<>(MaterialFixtures.materials(original));

        var multiple = materials.get(1);
        var optionResults = new ArrayList<>(multiple.optionMaterials());
        optionResults.set(1, MaterialMarkdown.render(List.of(
                new Block.Text("4"), new Block.Image(""))));
        materials.set(1, new QuestionMaterial(multiple.prompt(), multiple.options(),
                multiple.stem(), optionResults));

        var draft = MaterialAnswers.draft(original, MaterialFixtures.REQUEST,
                MaterialFixtures.VALID_JSON, fresh, materials);
        assertEquals(9, draft.values().size());
        assertEquals(new QuizDraft.Review("q-multiple"), draft.values().get(1));
        assertEquals(new QuizDraft.Review("q-image"), draft.values().get(5));
        assertEquals(new QuizDraft.Select("q-same-a", List.of("sa-1")), draft.values().get(6));
        assertEquals(new QuizDraft.Select("q-same-b", List.of("sb-2")), draft.values().get(7));
        assertEquals(new QuizDraft.Select("q-table", List.of("opt-t2")), draft.values().get(8));
    }

    @Test
    void contentCountAndOrderMismatchesRejectTheWholeRequest() throws Exception {
        var original = MaterialFixtures.review(MaterialFixtures.QUESTIONS, MaterialFixtures.TARGET);
        var fresh = MaterialFixtures.review(MaterialFixtures.QUESTIONS, MaterialFixtures.TARGET);
        var materials = MaterialFixtures.materials(original);

        var reversed = new ArrayList<>(materials);
        for (int i = 0; i < materials.size(); i++) {
            reversed.set(i, materials.get(materials.size() - 1 - i));
        }
        assertInvalidMaterial(original, MaterialFixtures.REQUEST, MaterialFixtures.VALID_JSON,
                fresh, reversed);

        assertInvalidMaterial(original, MaterialFixtures.REQUEST, MaterialFixtures.VALID_JSON,
                fresh, materials.subList(0, materials.size() - 1));

        var first = materials.get(0);
        var changedPrompt = new QuestionMaterial("另一段题干", first.options(),
                first.stem(), first.optionMaterials());
        var changedPromptList = new ArrayList<>(materials);
        changedPromptList.set(0, changedPrompt);
        assertInvalidMaterial(original, MaterialFixtures.REQUEST, MaterialFixtures.VALID_JSON,
                fresh, changedPromptList);

        var changedOptions = new QuestionMaterial(first.prompt(),
                List.of("$x \\neq 1$", "$x \\neq 9$", "$x \\ge 1$"),
                first.stem(), first.optionMaterials());
        var changedOptionsList = new ArrayList<>(materials);
        changedOptionsList.set(0, changedOptions);
        assertInvalidMaterial(original, MaterialFixtures.REQUEST, MaterialFixtures.VALID_JSON,
                fresh, changedOptionsList);

        var fewerOptionResults = new QuestionMaterial(first.prompt(),
                first.options().subList(0, 2), first.stem(),
                first.optionMaterials().subList(0, 2));
        var fewerOptionList = new ArrayList<>(materials);
        fewerOptionList.set(0, fewerOptionResults);
        assertInvalidMaterial(original, MaterialFixtures.REQUEST, MaterialFixtures.VALID_JSON,
                fresh, fewerOptionList);

        var nullItem = new ArrayList<>(materials);
        nullItem.set(4, null);
        assertInvalidMaterial(original, MaterialFixtures.REQUEST, MaterialFixtures.VALID_JSON,
                fresh, nullItem);

        var baseline = new ArrayList<>(materials);
        var afterFailures = MaterialAnswers.draft(original, MaterialFixtures.REQUEST,
                MaterialFixtures.VALID_JSON, fresh, materials);
        assertEquals(new QuizDraft.Review("q-image"), afterFailures.values().get(5));
        assertEquals(baseline, materials);

        assertThrows(IllegalArgumentException.class, () -> new QuestionMaterial(
                first.prompt(), List.of("只有一个"), first.stem(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new QuestionMaterial(
                null, List.of(), MaterialFixtures.result(new Block.Text("题面")), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new QuestionMaterial(
                first.prompt(), first.options(), null, first.optionMaterials()));
    }

    @Test
    void missingReviewInformationIsRejected() throws Exception {
        var original = MaterialFixtures.review(MaterialFixtures.QUESTIONS, MaterialFixtures.TARGET);
        var fresh = MaterialFixtures.review(MaterialFixtures.QUESTIONS, MaterialFixtures.TARGET);
        var materials = MaterialFixtures.materials(original);

        assertInvalidMaterial(null, MaterialFixtures.REQUEST, MaterialFixtures.VALID_JSON,
                fresh, materials);
        assertInvalidMaterial(original, null, MaterialFixtures.VALID_JSON, fresh, materials);
        assertInvalidMaterial(original, MaterialFixtures.REQUEST, null, fresh, materials);
        assertInvalidMaterial(original, MaterialFixtures.REQUEST, MaterialFixtures.VALID_JSON,
                null, materials);
        assertInvalidMaterial(original, MaterialFixtures.REQUEST, MaterialFixtures.VALID_JSON,
                fresh, null);
    }

    @Test
    void wrongRequestMalformedJsonAndProtocolViolationsRejectTheWholeObject() throws Exception {
        var original = MaterialFixtures.review(MaterialFixtures.QUESTIONS, MaterialFixtures.TARGET);
        var fresh = MaterialFixtures.review(MaterialFixtures.QUESTIONS, MaterialFixtures.TARGET);
        var materials = MaterialFixtures.materials(original);

        String q9 = "{\"question\":\"Q9\",\"choices\":[\"B\"]}";
        var invalid = List.of(
                MaterialFixtures.VALID_JSON.replace(MaterialFixtures.REQUEST.toString(),
                        "99999999-9999-4999-8999-999999999999"),
                MaterialFixtures.VALID_JSON.replace(q9 + ",", ""),
                MaterialFixtures.VALID_JSON.replace(q9 + ",",
                        "{\"question\":\"Q9\",\"choices\":[\"B\"]},{\"question\":\"Q9\",\"choices\":[\"A\"]},"),
                MaterialFixtures.VALID_JSON.replace(q9,
                        "{\"question\":\"Q9\",\"choices\":[\"B\"],\"action\":\"choose\"}"),
                MaterialFixtures.VALID_JSON.replace(q9,
                        "{\"question\":\"Q9\",\"choices\":[\"B\"],\"SENTINEL\":\"SECRET-VALUE\"}"),
                MaterialFixtures.VALID_JSON.replace(q9, q9.replace("[\"B\"]", "[\"Z\"]")),
                MaterialFixtures.VALID_JSON.replace("\"version\":1", "\"version\":1,\"version\":1"),
                MaterialFixtures.VALID_JSON.replace("\"answers\":", "\"answers\":[],\"answers\":"));
        for (var json : invalid) {
            var error = assertThrows(IllegalArgumentException.class,
                    () -> MaterialAnswers.draft(original, MaterialFixtures.REQUEST, json, fresh, materials));
            assertEquals("Invalid quiz reply", error.getMessage());
            assertNull(error.getCause());
            assertFalse(error.getMessage().contains("SECRET"));
        }
    }

    @Test
    void revisionAttemptAndQuestionOrderChangesRejectTheOldDraft() throws Exception {
        var original = MaterialFixtures.review(MaterialFixtures.QUESTIONS, MaterialFixtures.TARGET);
        var materials = MaterialFixtures.materials(original);
        var staleTargets = List.of(
                new QuizInput.Target(MaterialFixtures.TARGET.item(),
                        MaterialFixtures.TARGET.revision() + 1, MaterialFixtures.TARGET.attemptId()),
                new QuizInput.Target(MaterialFixtures.TARGET.item(),
                        MaterialFixtures.TARGET.revision(), "attempt-2"));
        for (var target : staleTargets) {
            var fresh = MaterialFixtures.review(MaterialFixtures.QUESTIONS, target);
            var error = assertThrows(ConcurrentModificationException.class,
                    () -> MaterialAnswers.draft(original, MaterialFixtures.REQUEST,
                            MaterialFixtures.VALID_JSON, fresh, materials));
            assertEquals("Quiz changed", error.getMessage());
        }
        var reordered = MaterialFixtures.review(MaterialFixtures.QUESTIONS.reversed(),
                MaterialFixtures.TARGET);
        var error = assertThrows(ConcurrentModificationException.class,
                () -> MaterialAnswers.draft(original, MaterialFixtures.REQUEST,
                        MaterialFixtures.VALID_JSON, reordered, materials));
        assertEquals("Quiz changed", error.getMessage());
    }

    @Test
    void duplicateIdsCannotBeHiddenByMaterialsOrRepairedByThePluginCatalog() {
        Question first = MaterialFixtures.QUESTIONS.get(0);
        var duplicateQuestion = assertThrows(IllegalArgumentException.class,
                () -> new QuizInput.Sheet(MaterialFixtures.TARGET, List.of(first, first)));
        assertEquals("Duplicate question id", duplicateQuestion.getMessage());
        assertFalse(duplicateQuestion.getMessage().contains("q-single-formula"));

        var duplicateChoice = assertThrows(IllegalArgumentException.class,
                () -> new Question("q-new", Kind.SINGLE, "合成题干",
                        List.of(new Choice("duplicate-id", "甲"), new Choice("duplicate-id", "乙"))));
        assertEquals("Ambiguous quiz choice", duplicateChoice.getMessage());
        assertFalse(duplicateChoice.getMessage().contains("duplicate-id"));

        var duplicateVisible = assertThrows(IllegalArgumentException.class,
                () -> new Question("q-new", Kind.SINGLE, "合成题干",
                        List.of(new Choice("one", "同字"), new Choice("two", " 同字 "))));
        assertEquals("Ambiguous quiz choice", duplicateVisible.getMessage());

        var failure = assertThrows(InputFailure.class,
                () -> MaterialFixtures.review(List.of(first, first), MaterialFixtures.TARGET));
        assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        assertFalse(failure.getMessage().contains("q-single-formula"));
        assertNull(failure.getCause());
    }

    @Test
    void replayIsStatelessAndUserTextNeverReachesToStringsOrErrors() throws Exception {
        var original = MaterialFixtures.review(MaterialFixtures.QUESTIONS, MaterialFixtures.TARGET);
        var fresh = MaterialFixtures.review(MaterialFixtures.QUESTIONS, MaterialFixtures.TARGET);
        var mutable = new ArrayList<>(MaterialFixtures.materials(original));
        var before = new ArrayList<>(mutable);

        var first = MaterialAnswers.draft(original, MaterialFixtures.REQUEST,
                MaterialFixtures.VALID_JSON, fresh, mutable);
        var second = MaterialAnswers.draft(original, MaterialFixtures.REQUEST,
                MaterialFixtures.VALID_JSON, fresh, mutable);
        assertEquals(first, second);
        assertNotSame(first, second);
        assertEquals(before, mutable);
        assertFalse(first.toString().contains("q-"));
        assertFalse(first.values().toString().contains("q-"));
        assertFalse(first.toString().contains("位移与时间"));

        var material = new QuestionMaterial("SECRET-PROMPT", List.of("SECRET-OPTION"),
                MaterialFixtures.result(new Block.Text("SECRET-STEM")),
                List.of(MaterialFixtures.result(new Block.Text("SECRET-OPTION-RESULT"))));
        assertFalse(material.toString().contains("SECRET"));
        assertFalse(material.stem().toString().contains("SECRET"));
        assertFalse(material.optionMaterials().getFirst().toString().contains("SECRET"));

        var wrong = MaterialFixtures.VALID_JSON.replace(MaterialFixtures.REQUEST.toString(),
                "99999999-9999-4999-8999-999999999999");
        var error = assertThrows(IllegalArgumentException.class,
                () -> MaterialAnswers.draft(original, MaterialFixtures.REQUEST, wrong, fresh, mutable));
        assertEquals("Invalid quiz reply", error.getMessage());
        assertNull(error.getCause());
        assertFalse(error.getMessage().contains(MaterialFixtures.REQUEST.toString()));
    }

    private static void assertInvalidMaterial(QuizReview original, UUID request,
                                              String json, QuizReview fresh,
                                              List<QuestionMaterial> materials) {
        var error = assertThrows(IllegalArgumentException.class,
                () -> MaterialAnswers.draft(original, request, json, fresh, materials));
        assertEquals("Invalid quiz material", error.getMessage());
        assertNull(error.getCause());
    }
}
