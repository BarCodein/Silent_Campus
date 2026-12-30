package org.quietcampus.api;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The only payload a quiz draft adapter needs. No model text can name a control, operation or URL.
 * Holding a draft confers no authority to open an attempt, submit it or change any live system.
 */
public record QuizDraft(UUID requestId, QuizInput.Sheet source, List<Value> values) {
    public sealed interface Value permits Select, Write, Review {
        String questionId();
    }

    /** Stable option IDs in source order. Never presentation letters. */
    public record Select(String questionId, List<String> optionIds) implements Value {
        public Select {
            optionIds = List.copyOf(optionIds);
            if (optionIds.isEmpty()) throw invalid();
        }
        @Override public String toString() { return "Select[count=" + optionIds.size() + "]"; }
    }

    /** Literal plain text. The control type is taken from the source, never from the model. */
    public record Write(String questionId, String text) implements Value {
        public Write {
            if (text.isBlank() || text.length() > 2_000 || !StandardCharsets.UTF_8.newEncoder().canEncode(text)
                    || text.codePoints().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t')) {
                throw invalid();
            }
        }
        @Override public String toString() { return "Write[redacted]"; }
    }

    /** Deliberate abstention. Leave the corresponding control untouched. */
    public record Review(String questionId) implements Value {
        @Override public String toString() { return "Review[redacted]"; }
    }

    public QuizDraft {
        Objects.requireNonNull(requestId);
        values = List.copyOf(values);
        if (source.questions().size() != values.size()) throw invalid();
        for (int i = 0; i < values.size(); i++) {
            var question = source.questions().get(i);
            var value = values.get(i);
            if (!question.id().equals(value.questionId())) throw invalid();
            switch (value) {
                case Review ignored -> { }
                case Write field -> {
                    if (!question.choices().isEmpty()) throw invalid();
                    if (question.kind() == QuizInput.Kind.FILL && (field.text().indexOf('\n') >= 0
                            || field.text().indexOf('\t') >= 0)) throw invalid();
                }
                case Select choice -> {
                    var known = question.choices().stream().map(QuizInput.Choice::id).toList();
                    if (known.isEmpty() || (question.kind() != QuizInput.Kind.MULTIPLE
                            && choice.optionIds().size() != 1)) throw invalid();
                    int previous = -1;
                    for (String id : choice.optionIds()) {
                        int position = known.indexOf(id);
                        if (position <= previous) throw invalid();
                        previous = position;
                    }
                }
            }
        }
    }

    public boolean matches(QuizInput.Sheet current) { return source.equals(current); }

    private static IllegalArgumentException invalid() { return new IllegalArgumentException("Invalid quiz draft"); }
    @Override public String toString() { return "QuizDraft[count=" + values.size() + "]"; }
}
