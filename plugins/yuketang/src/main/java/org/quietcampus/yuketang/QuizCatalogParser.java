package org.quietcampus.yuketang;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.RawItem;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Strict parser for the synthetic quiz catalog. Only independent quizzes are retained. */
final class QuizCatalogParser {
    private static final Set<String> ROOT_FIELDS = Set.of("unpublished", "binding", "quizzes");
    private static final Set<String> BINDING_FIELDS = Set.of("deployment", "account", "classId");
    private static final Set<String> ENTRY_FIELDS = Set.of("quizId", "lessonId", "revision", "kind", "title",
            "progress", "reviewState", "answered", "selectSubmits", "missingImages", "previewBatchId",
            "dueAt");

    private QuizCatalogParser() {
    }

    static Result parse(String json, SourceBinding expected) throws InputFailure {
        JsonObject root = WireJson.object(json);
        WireJson.onlyFields(root, ROOT_FIELDS);
        boolean unpublished = WireJson.bool(root, "unpublished");
        JsonObject bindingObject = WireJson.objectElement(root.get("binding"));
        WireJson.onlyFields(bindingObject, BINDING_FIELDS);
        String deployment = WireJson.identifier(bindingObject, "deployment");
        String account = WireJson.identifier(bindingObject, "account");
        String classId = WireJson.identifier(bindingObject, "classId");
        if (!expected.deployment().equals(deployment) || !expected.account().equals(account)
                || !expected.classId().equals(classId)) {
            throw WireJson.invalid();
        }
        JsonArray quizzes = WireJson.array(root, "quizzes");
        if (unpublished) {
            if (!quizzes.isEmpty()) {
                throw WireJson.invalid();
            }
            return new Result(true, List.of(), 0);
        }
        Map<String, QuizCatalogEntry> unique = new LinkedHashMap<>();
        int skipped = 0;
        for (JsonElement element : quizzes) {
            JsonObject object = WireJson.objectElement(element);
            WireJson.onlyFields(object, ENTRY_FIELDS);
            String kind = WireJson.requiredString(object, "kind");
            if (!"INDEPENDENT_QUIZ".equals(kind)) {
                skipped++;
                continue;
            }
            String quizId = WireJson.identifier(object, "quizId");
            String lessonId = WireJson.identifier(object, "lessonId");
            long revision = WireJson.nonNegativeLong(object, "revision");
            String title = WireJson.text(object, "title", 512, false);
            RawItem.Progress progress = progress(WireJson.requiredString(object, "progress"));
            QuizCatalogEntry.ReviewState reviewState = reviewState(
                    WireJson.requiredString(object, "reviewState"));
            boolean answered = WireJson.bool(object, "answered");
            boolean selectSubmits = WireJson.bool(object, "selectSubmits");
            boolean missingImages = WireJson.bool(object, "missingImages");
            String previewBatchId = WireJson.optionalIdentifier(object, "previewBatchId").orElse("");
            var dueAt = WireJson.optionalInstant(object, "dueAt");
            QuizCatalogEntry entry = new QuizCatalogEntry(quizId, expected.lesson(lessonId), revision,
                    title, progress, dueAt, reviewState, answered, selectSubmits, missingImages,
                    previewBatchId);
            QuizCatalogEntry previous = unique.get(quizId);
            if (previous == null) {
                unique.put(quizId, entry);
            } else if (!previous.equals(entry)) {
                throw WireJson.invalid();
            }
        }
        return new Result(false, List.copyOf(unique.values()), skipped);
    }

    private static RawItem.Progress progress(String value) throws InputFailure {
        try {
            return RawItem.Progress.valueOf(value);
        } catch (IllegalArgumentException failure) {
            throw WireJson.invalid();
        }
    }

    private static QuizCatalogEntry.ReviewState reviewState(String value) throws InputFailure {
        try {
            return QuizCatalogEntry.ReviewState.valueOf(value);
        } catch (IllegalArgumentException failure) {
            throw WireJson.invalid();
        }
    }

    record Result(boolean unpublished, List<QuizCatalogEntry> entries, int skipped) {
        Result {
            entries = List.copyOf(Objects.requireNonNull(entries));
            if (skipped < 0) {
                throw new IllegalArgumentException("Invalid skipped count");
            }
        }
    }
}
