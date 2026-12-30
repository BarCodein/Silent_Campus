package org.quietcampus.yuketang;

import org.quietcampus.api.InputFailure;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Read-only transport boundary. Every JSON payload exchanged here is a synthetic
 * protocol invented for this exercise; no field name below is claimed to match the
 * real Yuketang platform. A future live adapter must be verified separately.
 */
public interface YuketangTransport extends AutoCloseable {
    HistoryPage fetchHistory(HistoryRequest request) throws InputFailure, InterruptedException;

    String fetchDiscovery(DiscoveryRequest request) throws InputFailure, InterruptedException;

    String fetchQuizCatalog(QuizCatalogRequest request) throws InputFailure, InterruptedException;

    QuizPreviewPage fetchQuizPreview(QuizPreviewRequest request) throws InputFailure, InterruptedException;

    @Override
    default void close() {
    }

    record HistoryRequest(SourceBinding binding, Optional<String> pageToken) {
        public HistoryRequest {
            Objects.requireNonNull(binding);
            Objects.requireNonNull(pageToken);
        }
    }

    /** Page flags are transport evidence, never inferred from the number of rows. */
    record HistoryPage(List<String> recordsJson, Optional<String> nextPageToken, boolean hasMore,
                       boolean endMarkerSeen, boolean explicitlyUnpublished) {
        public HistoryPage {
            recordsJson = List.copyOf(Objects.requireNonNull(recordsJson));
            Objects.requireNonNull(nextPageToken);
        }
    }

    record DiscoveryRequest(SourceBinding binding) {
        public DiscoveryRequest {
            Objects.requireNonNull(binding);
        }
    }

    record QuizCatalogRequest(SourceBinding binding) {
        public QuizCatalogRequest {
            Objects.requireNonNull(binding);
        }
    }

    record QuizPreviewRequest(SourceBinding binding, String quizId, String previewId, long revision) {
        public QuizPreviewRequest {
            Objects.requireNonNull(binding);
            Identifiers.require(quizId, "quiz id");
            Identifiers.require(previewId, "preview id");
            if (revision < 0) {
                throw new IllegalArgumentException("Invalid revision");
            }
        }
    }

    record QuizPreviewPage(String metadataJson, List<String> framesJson) {
        public QuizPreviewPage {
            Objects.requireNonNull(metadataJson);
            framesJson = List.copyOf(Objects.requireNonNull(framesJson));
        }
    }
}
