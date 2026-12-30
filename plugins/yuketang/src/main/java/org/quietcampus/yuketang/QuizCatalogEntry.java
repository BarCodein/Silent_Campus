package org.quietcampus.yuketang;

import org.quietcampus.domain.RawItem;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** One synthetic independent-quiz list record. Question content is never part of the list. */
record QuizCatalogEntry(String quizId, LessonIdentity lesson, long revision, String title,
                        RawItem.Progress progress, Optional<Instant> dueAt, ReviewState reviewState,
                        boolean answered, boolean selectSubmits, boolean missingImages,
                        String previewBatchId) {
    QuizCatalogEntry {
        Identifiers.require(quizId, "quiz id");
        Objects.requireNonNull(lesson);
        if (revision < 0 || title == null || title.isBlank()) {
            throw new IllegalArgumentException("Invalid quiz catalog entry");
        }
        Objects.requireNonNull(progress);
        Objects.requireNonNull(dueAt);
        Objects.requireNonNull(reviewState);
        Objects.requireNonNull(previewBatchId);
        if (!previewBatchId.isEmpty()) {
            Identifiers.require(previewBatchId, "preview id");
        }
    }

    boolean previewSafe() {
        return reviewState == ReviewState.ENDED_READONLY && !answered && !selectSubmits && !missingImages
                && !previewBatchId.isEmpty();
    }

    enum ReviewState {
        ACTIVE,
        ENDED_READONLY,
        TIMED_OUT,
        UNPUBLISHED
    }
}
