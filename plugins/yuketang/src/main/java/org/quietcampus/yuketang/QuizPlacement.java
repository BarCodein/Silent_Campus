package org.quietcampus.yuketang;

import java.util.List;
import java.util.Objects;

/** Stable placement mapping for one question: page identity and ordered option identities. */
public record QuizPlacement(String questionId, String pageId, int pageIndex, List<String> choiceIds) {
    public QuizPlacement {
        Identifiers.require(questionId, "question id");
        Identifiers.require(pageId, "page id");
        if (pageIndex < 0) {
            throw new IllegalArgumentException("Invalid page index");
        }
        choiceIds = List.copyOf(Objects.requireNonNull(choiceIds));
        for (String choiceId : choiceIds) {
            Identifiers.require(choiceId, "choice id");
        }
    }
}
