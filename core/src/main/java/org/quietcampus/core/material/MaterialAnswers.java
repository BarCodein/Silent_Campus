package org.quietcampus.core.material;

import org.quietcampus.api.QuizDraft;
import org.quietcampus.core.QuizExchange;
import org.quietcampus.core.QuizReview;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Binds a strict v1 reply to the original snapshot, then overrides any question whose supplied
 * material needs human review. No display letter is parsed here and no platform identifier is
 * guessed: IDs always come from the validated {@link QuizExchange} draft.
 */
public final class MaterialAnswers {
    private MaterialAnswers() {
    }

    /**
     * @param original   the reviewed snapshot whose request labels and IDs were shown
     * @param requestId  the same request ID used to build that request
     * @param json       one strict v1 reply, including every original question exactly once
     * @param fresh      an independently read current snapshot; exact target and sheet must match
     * @param materials  exactly one material per original question, in original order
     */
    public static QuizDraft draft(QuizReview original, UUID requestId, String json, QuizReview fresh,
                                  List<QuestionMaterial> materials) {
        if (original == null || requestId == null || json == null || fresh == null || materials == null) {
            throw invalid();
        }
        var supplied = new ArrayList<QuestionMaterial>(materials.size());
        for (var material : materials) {
            if (material == null) throw invalid();
            supplied.add(material);
        }
        var questions = original.questions();
        if (supplied.size() != questions.size()) throw invalid();
        for (int i = 0; i < questions.size(); i++) {
            var question = questions.get(i);
            var material = supplied.get(i);
            if (!question.prompt().equals(material.prompt())
                    || !question.options().equals(material.options())
                    || material.optionMaterials().size() != question.options().size()) {
                throw invalid();
            }
        }

        // Keep the existing strict JSON, request ID and exact snapshot checks as the only decoder.
        var draft = new QuizExchange(original, requestId).draft(json, fresh);
        if (!draft.requestId().equals(requestId)
                || draft.source().questions().size() != questions.size()
                || draft.values().size() != questions.size()) {
            throw invalid();
        }

        var values = new ArrayList<QuizDraft.Value>(questions.size());
        boolean overridden = false;
        for (int i = 0; i < questions.size(); i++) {
            var value = draft.values().get(i);
            if (!value.questionId().equals(draft.source().questions().get(i).id())) throw invalid();
            if (supplied.get(i).requiresReview()) {
                values.add(new QuizDraft.Review(value.questionId()));
                overridden = true;
            } else {
                values.add(value);
            }
        }
        if (!overridden) return draft;
        return new QuizDraft(requestId, draft.source(), values);
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid quiz material");
    }

    @Override
    public String toString() {
        return "MaterialAnswers[private]";
    }
}
