package org.quietcampus.core;

import java.util.List;
import java.util.Optional;

/** Local practice material. The caller owns review, edits and any association with a task. */
public final class StudyQuiz {
    public enum Kind { SINGLE, MULTIPLE, TRUE_FALSE, FILL, OPEN }

    /** Option order is significant. Compare the full question before reusing a saved answer. */
    public record Question(Kind kind, String prompt, List<String> options) {
        public Question {
            if (kind == null || options == null) {
                throw new IllegalArgumentException("缺少题型或选项列表");
            }
            prompt = StudyQuizText.field(prompt);
            options = StudyQuizText.options(kind, options);
            StudyQuizText.checkLength(prompt.length() + options.stream().mapToInt(String::length).sum());
        }

        @Override
        public String toString() {
            return "Question[kind=" + kind + ", options=" + options.size() + "]";
        }
    }

    /** Answers use A, AC, or a numeric value. Empty means the user must review the question. */
    public record Suggestion(Optional<String> answer, String reason) {
        public Suggestion {
            if (answer == null || answer.filter(String::isBlank).isPresent() || reason == null || reason.isBlank()) {
                throw new IllegalArgumentException("建议内容不完整");
            }
        }

        @Override
        public String toString() {
            return "Suggestion[answered=" + answer.isPresent() + "]";
        }
    }

    private StudyQuiz() {}

    public static String sample() {
        return """
                [单选] (2 + 3) × 4 = ?
                A. 14
                B. 20
                C. 24

                [多选] 下列哪些算式等于 6？
                A. 18 ÷ 3
                B. 2^3
                C. √36

                [判断] 0.1 + 0.2 = 0.3

                [填空] (-3)^2 − 5 ÷ 2 = ____

                [简答] 举例说明改变括号位置如何影响运算结果。""";
    }

    public static List<Question> parse(String text) {
        return StudyQuizText.parse(text);
    }

    public static String format(List<Question> questions) {
        return StudyQuizText.format(questions);
    }

    /**
     * A model-facing view, not the answer binding. One-line fields are literal data, even
     * if they include Markdown headings or HTML. Preserve exact formula spelling.
     */
    public static String markdown(List<Question> questions) {
        var entries = List.copyOf(questions);
        if (entries.isEmpty() || entries.size() > 40) throw new IllegalArgumentException("题目数量无效");
        var result = new StringBuilder("# 小测\n");
        for (int i = 0; i < entries.size(); i++) {
            var question = entries.get(i);
            var kind = switch (question.kind()) {
                case SINGLE -> "单选";
                case MULTIPLE -> "多选";
                case TRUE_FALSE -> "判断";
                case FILL -> "填空";
                case OPEN -> "简答";
            };
            result.append("\n## [Q").append(i + 1).append("] ").append(kind).append("\n\n    ")
                    .append(question.prompt()).append('\n');
            if (!question.options().isEmpty()) result.append('\n');
            for (int j = 0; j < question.options().size(); j++) {
                result.append("    ").append((char) ('A' + j)).append(". ")
                        .append(question.options().get(j)).append('\n');
            }
            if (result.length() > 32_000) throw new IllegalArgumentException("题面超过长度限制");
        }
        return result.toString();
    }

    public static Suggestion suggest(Question question) {
        if (question == null) throw new IllegalArgumentException("缺少题目");
        if (question.kind() == Kind.OPEN) {
            return new Suggestion(Optional.empty(), "简答题需要自行组织答案。");
        }
        return StudyQuizMath.suggest(question);
    }
}
