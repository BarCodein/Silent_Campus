package org.quietcampus.yuketang;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Shared synthetic three-question sample used by the C3 tests. */
final class QuizTestData {
    static final String QUIZ_ID = "quiz-7";
    static final String LESSON_ID = "L1";
    static final long REVISION = 2;
    static final String PREVIEW_ID = "preview-a";

    private QuizTestData() {
    }

    static Map<String, Object> quizEntry() {
        return TestWire.quizFields(QUIZ_ID, LESSON_ID, REVISION, "随堂测验", "ENDED_READONLY", PREVIEW_ID);
    }

    static String safeCatalog(SourceBinding binding) {
        return TestWire.catalogJson(binding, false, List.of(quizEntry()));
    }

    static List<Map<String, Object>> pageOneQuestions() {
        List<Map<String, Object>> questions = new ArrayList<>();
        questions.add(TestWire.questionFields("q9", "SINGLE", "二加三等于多少？", "page-1", List.of(
                TestWire.choiceFields("c8", "四"),
                TestWire.choiceFields("c1", "五"))));
        questions.add(TestWire.questionFields("q2", "MULTIPLE", "选出偶数。", "page-1", List.of(
                TestWire.choiceFields("n5", "二"),
                TestWire.choiceFields("n7", "三"),
                TestWire.choiceFields("n3", "四"))));
        return questions;
    }

    static List<Map<String, Object>> pageTwoQuestions() {
        List<Map<String, Object>> questions = new ArrayList<>();
        questions.add(TestWire.questionFields("q6", "SINGLE", "需要核实吗？", "page-2", List.of(
                TestWire.choiceFields("yes", "是"),
                TestWire.choiceFields("no", "否"))));
        return questions;
    }

    static Map<String, Object> frameOne() {
        return TestWire.frameFields("f1", 0, "page-1", pageOneQuestions());
    }

    static Map<String, Object> frameTwo() {
        return TestWire.frameFields("f2", 1, "page-2", pageTwoQuestions());
    }

    static List<String> sampleFrames() {
        return List.of(TestWire.json(frameOne()), TestWire.json(frameTwo()));
    }

    static Map<String, Object> metadata(SourceBinding binding) {
        return TestWire.previewMetadataFields(binding, LESSON_ID, QUIZ_ID, PREVIEW_ID, REVISION, 2);
    }

    static String metadataJson(SourceBinding binding) {
        return TestWire.json(metadata(binding));
    }
}
