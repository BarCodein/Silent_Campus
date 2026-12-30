package org.quietcampus.yuketang;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Parses a synthetic passive preview. Every question, option, page and frame must be
 * complete and internally consistent; a partial sheet is never returned.
 */
final class QuizPreviewParser {
    private static final Set<String> META_FIELDS = Set.of("deployment", "account", "classId", "lessonId",
            "quizId", "previewId", "revision", "reviewState", "answered", "selectSubmits", "missingImages",
            "pageCount");
    private static final Set<String> FRAME_FIELDS = Set.of("frameId", "pageIndex", "pageId", "questions");
    private static final Set<String> QUESTION_FIELDS = Set.of("questionId", "kind", "prompt", "pageId",
            "choices", "imageRequired", "imageComplete");
    private static final Set<String> CHOICE_FIELDS = Set.of("choiceId", "text", "imageRequired",
            "imageComplete");

    private QuizPreviewParser() {
    }

    static Parsed parse(String metadataJson, List<String> framesJson, QuizInput.Target target,
                        SourceBinding expectedBinding, QuizCatalogEntry expectedEntry) throws InputFailure {
        JsonObject metadata = WireJson.object(metadataJson);
        WireJson.onlyFields(metadata, META_FIELDS);
        String deployment = WireJson.identifier(metadata, "deployment");
        String account = WireJson.identifier(metadata, "account");
        String classId = WireJson.identifier(metadata, "classId");
        String lessonId = WireJson.identifier(metadata, "lessonId");
        String quizId = WireJson.identifier(metadata, "quizId");
        String previewId = WireJson.identifier(metadata, "previewId");
        long revision = WireJson.nonNegativeLong(metadata, "revision");
        String reviewState = WireJson.requiredString(metadata, "reviewState");
        boolean answered = WireJson.bool(metadata, "answered");
        boolean selectSubmits = WireJson.bool(metadata, "selectSubmits");
        boolean missingImages = WireJson.bool(metadata, "missingImages");
        int pageCount = WireJson.nonNegativeInt(metadata, "pageCount");
        if (!deployment.equals(expectedBinding.deployment()) || !account.equals(expectedBinding.account())
                || !classId.equals(expectedBinding.classId())
                || !lessonId.equals(expectedEntry.lesson().lessonId())
                || !quizId.equals(expectedEntry.quizId())
                || !previewId.equals(target.attemptId())
                || !previewId.equals(expectedEntry.previewBatchId())
                || revision != target.revision() || revision != expectedEntry.revision()
                || !"ENDED_READONLY".equals(reviewState) || answered || selectSubmits || missingImages
                || !expectedEntry.previewSafe() || pageCount < 1 || pageCount > 40) {
            throw WireJson.invalid();
        }
        Map<String, Frame> frameById = new LinkedHashMap<>();
        Map<Integer, Frame> pageByIndex = new LinkedHashMap<>();
        Map<String, Integer> indexByPageId = new LinkedHashMap<>();
        Map<String, String> pageByQuestion = new LinkedHashMap<>();
        int duplicateFrames = 0;
        for (String frameJson : framesJson) {
            JsonObject frameObject = WireJson.object(frameJson);
            WireJson.onlyFields(frameObject, FRAME_FIELDS);
            String frameId = WireJson.identifier(frameObject, "frameId");
            int pageIndex = WireJson.nonNegativeInt(frameObject, "pageIndex");
            String pageId = WireJson.identifier(frameObject, "pageId");
            if (pageIndex >= pageCount) {
                throw WireJson.invalid();
            }
            JsonArray questionsArray = WireJson.array(frameObject, "questions");
            List<QuizInput.Question> questions = new ArrayList<>();
            List<QuizPlacement> placements = new ArrayList<>();
            Set<String> inFrame = new HashSet<>();
            for (JsonElement questionElement : questionsArray) {
                JsonObject questionObject = WireJson.objectElement(questionElement);
                WireJson.onlyFields(questionObject, QUESTION_FIELDS);
                String questionId = WireJson.identifier(questionObject, "questionId");
                QuizInput.Kind kind = kind(WireJson.requiredString(questionObject, "kind"));
                String prompt = WireJson.requiredString(questionObject, "prompt");
                String questionPageId = WireJson.identifier(questionObject, "pageId");
                if (!questionPageId.equals(pageId)) {
                    throw WireJson.invalid();
                }
                boolean imageRequired = WireJson.optionalBool(questionObject, "imageRequired", false);
                boolean imageComplete = WireJson.optionalBool(questionObject, "imageComplete", true);
                if (imageRequired && !imageComplete) {
                    throw WireJson.invalid();
                }
                JsonArray choicesArray = WireJson.array(questionObject, "choices");
                List<QuizInput.Choice> choices = new ArrayList<>();
                List<String> choiceIds = new ArrayList<>();
                for (JsonElement choiceElement : choicesArray) {
                    JsonObject choiceObject = WireJson.objectElement(choiceElement);
                    WireJson.onlyFields(choiceObject, CHOICE_FIELDS);
                    String choiceId = WireJson.identifier(choiceObject, "choiceId");
                    String text = WireJson.requiredString(choiceObject, "text");
                    boolean choiceImageRequired = WireJson.optionalBool(choiceObject, "imageRequired", false);
                    boolean choiceImageComplete = WireJson.optionalBool(choiceObject, "imageComplete", true);
                    if (choiceImageRequired && !choiceImageComplete) {
                        throw WireJson.invalid();
                    }
                    try {
                        choices.add(new QuizInput.Choice(choiceId, text));
                    } catch (IllegalArgumentException invalid) {
                        throw WireJson.invalid();
                    }
                    choiceIds.add(choiceId);
                }
                if (!inFrame.add(questionId)) {
                    throw WireJson.invalid();
                }
                QuizInput.Question question;
                try {
                    question = new QuizInput.Question(questionId, kind, prompt, choices);
                } catch (IllegalArgumentException invalid) {
                    throw WireJson.invalid();
                }
                questions.add(question);
                placements.add(new QuizPlacement(questionId, pageId, pageIndex, choiceIds));
            }
            Frame frame = new Frame(pageIndex, pageId, List.copyOf(questions), List.copyOf(placements));
            Frame sameFrameId = frameById.get(frameId);
            if (sameFrameId != null) {
                if (!sameFrameId.equals(frame)) {
                    throw WireJson.invalid();
                }
                duplicateFrames++;
                continue;
            }
            Integer priorIndex = indexByPageId.get(pageId);
            if (priorIndex != null && priorIndex != pageIndex) {
                throw WireJson.invalid();
            }
            Frame samePage = pageByIndex.get(pageIndex);
            if (samePage != null) {
                if (!samePage.equals(frame)) {
                    throw WireJson.invalid();
                }
                frameById.put(frameId, frame);
                duplicateFrames++;
                continue;
            }
            for (QuizPlacement placement : placements) {
                if (pageByQuestion.containsKey(placement.questionId())) {
                    throw WireJson.invalid();
                }
            }
            for (QuizPlacement placement : placements) {
                pageByQuestion.put(placement.questionId(), pageId);
            }
            frameById.put(frameId, frame);
            pageByIndex.put(pageIndex, frame);
            indexByPageId.put(pageId, pageIndex);
        }
        if (pageByIndex.size() != pageCount) {
            throw WireJson.invalid();
        }
        List<QuizInput.Question> orderedQuestions = new ArrayList<>();
        List<QuizPlacement> orderedPlacements = new ArrayList<>();
        for (int index = 0; index < pageCount; index++) {
            Frame frame = pageByIndex.get(index);
            if (frame == null) {
                throw WireJson.invalid();
            }
            orderedQuestions.addAll(frame.questions());
            orderedPlacements.addAll(frame.placements());
        }
        if (orderedQuestions.isEmpty() || orderedQuestions.size() > 40) {
            throw WireJson.invalid();
        }
        QuizInput.Sheet sheet;
        try {
            sheet = new QuizInput.Sheet(target, orderedQuestions);
        } catch (IllegalArgumentException invalid) {
            throw WireJson.invalid();
        }
        return new Parsed(sheet, List.copyOf(orderedPlacements), duplicateFrames);
    }

    private static QuizInput.Kind kind(String value) throws InputFailure {
        try {
            return QuizInput.Kind.valueOf(value);
        } catch (IllegalArgumentException failure) {
            throw WireJson.invalid();
        }
    }

    private record Frame(int pageIndex, String pageId, List<QuizInput.Question> questions,
                         List<QuizPlacement> placements) {
    }

    record Parsed(QuizInput.Sheet sheet, List<QuizPlacement> placements, int duplicateFrames) {
        Parsed {
            placements = List.copyOf(placements);
            if (duplicateFrames < 0) {
                throw new IllegalArgumentException("Invalid duplicate count");
            }
        }
    }
}
