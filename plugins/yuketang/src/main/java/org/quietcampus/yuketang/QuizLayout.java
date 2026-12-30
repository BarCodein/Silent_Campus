package org.quietcampus.yuketang;

import org.quietcampus.domain.ItemKey;

import java.util.List;
import java.util.Objects;

/** Last successfully observed layout for a quiz revision and preview batch. */
public record QuizLayout(ItemKey item, long revision, String previewId, List<QuizPlacement> placements) {
    public QuizLayout {
        Objects.requireNonNull(item);
        if (revision < 0) {
            throw new IllegalArgumentException("Invalid revision");
        }
        Identifiers.require(previewId, "preview id");
        placements = List.copyOf(Objects.requireNonNull(placements));
    }
}
