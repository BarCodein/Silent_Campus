package org.quietcampus.api;

import org.quietcampus.domain.ItemKey;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * Optional v1 capability for reading an already available, specifically selected quiz.
 * Never start an attempt, enter a lesson, submit, or change a field. If a passive read
 * cannot be guaranteed, fail before navigation. IDs are opaque aliases, never tokens.
 */
public interface QuizInput extends CampusPlugin {
    Sheet read(Target target) throws InputFailure, InterruptedException;

    enum Kind { SINGLE, MULTIPLE, TRUE_FALSE, FILL, OPEN }

    /** The caller must know a stable attempt or preview ID in advance. */
    record Target(ItemKey item, long revision, String attemptId) {
        public Target {
            Objects.requireNonNull(item);
            if (revision < 0) throw new IllegalArgumentException("Invalid quiz revision");
            identifier(attemptId);
        }
        @Override public String toString() { return "Target[redacted]"; }
    }

    /** One source, one version, one attempt. Order is authoritative for this snapshot only. */
    record Sheet(Target target, List<Question> questions) {
        public Sheet {
            Objects.requireNonNull(target);
            if (questions.isEmpty() || questions.size() > 40) throw new IllegalArgumentException("Invalid quiz size");
            questions = List.copyOf(questions);
            var ids = new HashSet<String>();
            int length = 0;
            for (var question : questions) {
                if (!ids.add(question.id())) throw new IllegalArgumentException("Duplicate question id");
                length += question.prompt().length();
                for (var choice : question.choices()) length += choice.text().length();
                if (length > 20_000) throw new IllegalArgumentException("Quiz too long");
            }
        }
        @Override public String toString() { return "Sheet[questions=" + questions.size() + "]"; }
    }

    /** TRUE_FALSE supplies 正确, 错误 in that order, each with its own ID. */
    record Question(String id, Kind kind, String prompt, List<Choice> choices) {
        public Question {
            identifier(id);
            field(prompt, 20_000);
            Objects.requireNonNull(kind);
            if (choices.size() > 26) throw new IllegalArgumentException("Too many choices");
            choices = List.copyOf(choices);
            boolean valid = switch (kind) {
                case SINGLE, MULTIPLE -> choices.size() >= 2;
                case TRUE_FALSE -> choices.size() == 2 && "正确".equals(choices.get(0).text())
                        && "错误".equals(choices.get(1).text());
                case FILL, OPEN -> choices.isEmpty();
            };
            if (!valid) throw new IllegalArgumentException("Incompatible choices");
            var ids = new HashSet<String>();
            var visible = new HashSet<String>();
            for (var option : choices) {
                if (!ids.add(option.id()) || !visible.add(option.text().strip())) {
                    throw new IllegalArgumentException("Ambiguous quiz choice");
                }
            }
        }
        @Override public String toString() { return "Question[kind=" + kind + ", choices=" + choices.size() + "]"; }
    }

    record Choice(String id, String text) {
        public Choice {
            identifier(id);
            field(text, 20_000);
        }
        @Override public String toString() { return "Choice[redacted]"; }
    }

    private static void identifier(String id) {
        field(id, 256);
        if (!id.equals(id.strip()) || id.codePoints().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("Invalid quiz identifier");
        }
    }

    private static void field(String text, int limit) {
        if (text == null || text.isBlank() || text.length() > limit || !StandardCharsets.UTF_8.newEncoder().canEncode(text)
                || text.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT)) {
            throw new IllegalArgumentException("Invalid quiz field");
        }
    }
}
