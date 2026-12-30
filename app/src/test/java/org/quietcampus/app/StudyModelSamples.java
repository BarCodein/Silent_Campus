package org.quietcampus.app;

import com.google.gson.Gson;

/** Plain fixtures shared by the window checks and the service tests, without a test framework. */
final class StudyModelSamples {
    private StudyModelSamples() { }

    static String envelope(String content) {
        return """
                {"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":%s}}],
                 "usage":{"prompt_tokens":100,"completion_tokens":25,"total_tokens":125}}
                """.formatted(new Gson().toJson(content));
    }

    static String quiz(String id) {
        return """
                {"version":1,"requestId":"%s","answers":[{"question":"Q1","choices":["B"]},
                {"question":"Q5","review":true},{"question":"Q2","choices":["C","A"]},
                {"question":"Q3","choices":["A"]},{"question":"Q4","text":"6.5"}]}""".formatted(id);
    }

    static String assignment(String id) {
        return """
                {"version":1,"requestId":"%s","title":"小车运动分析","body":"加速结束时 v = at = 8.00 m/s。",
                "warnings":[],"needsReview":false}""".formatted(id);
    }
}
