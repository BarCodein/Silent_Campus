package org.quietcampus.mooc;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;
import org.quietcampus.domain.RawItem;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Detached history data. Only the local comparator retains an answer key. */
public final class MoocReview {
    private MoocReview() {}

    public record Part(String text, byte[] png) {
        public Part {
            if (text == null || png == null || text.isEmpty() == (png.length == 0))
                throw new IllegalArgumentException("Invalid review part");
            png = png.clone();
        }

        @Override public byte[] png() { return png.clone(); }
        @Override public String toString() { return "Part[private]"; }
        @Override public boolean equals(Object other) {
            return other instanceof Part p && text.equals(p.text) && Arrays.equals(png, p.png);
        }
        @Override public int hashCode() { return 31 * text.hashCode() + Arrays.hashCode(png); }
    }

    public record Question(int index, List<Part> prompt, List<List<Part>> choices, QuizInput.Kind kind) {
        public Question(int index, List<Part> prompt, List<List<Part>> choices) {
            this(index, prompt, choices, QuizInput.Kind.SINGLE);
        }

        public Question {
            prompt = List.copyOf(prompt);
            choices = choices.stream().map(List::copyOf).toList();
            if (index < 0 || prompt.isEmpty() || choices.size() < 2 || choices.size() > 26
                    || choices.stream().anyMatch(List::isEmpty)
                    || kind != QuizInput.Kind.SINGLE && kind != QuizInput.Kind.MULTIPLE)
                throw new IllegalArgumentException("Invalid review question");
        }
        @Override public String toString() { return "Question[private]"; }
    }

    public record Score(int comparable, int correct) {}

    public static final class Batch implements AutoCloseable {
        private List<Question> questions;
        private final byte[] key;

        Batch(List<Question> questions, byte[] key) {
            this.questions = List.copyOf(questions);
            this.key = key.clone();
            if (questions.size() != 10 || key.length != 10) throw new IllegalArgumentException();
            for (int i = 0; i < 10; i++)
                if (questions.get(i).index() != i || questions.get(i).kind() != QuizInput.Kind.SINGLE
                        || questions.get(i).choices().size() != 4) throw new IllegalArgumentException();
        }

        public synchronized List<Question> questions() {
            if (questions == null) throw new IllegalStateException("Review closed");
            return questions;
        }

        public synchronized Score compare(Map<Integer, String> predictions) {
            questions();
            var answers = Map.copyOf(predictions);
            if (answers.size() != 10) throw new IllegalArgumentException("Incomplete predictions");
            int known = 0, correct = 0;
            for (int i = 0; i < key.length; i++) {
                String value = answers.getOrDefault(i, "");
                if (!value.matches("[A-D]")) throw new IllegalArgumentException("Invalid prediction");
                if (key[i] == 0) continue;
                known++;
                if (key[i] == value.charAt(0)) correct++;
            }
            return new Score(known, correct);
        }

        @Override public synchronized void close() {
            Arrays.fill(key, (byte) 0);
            questions = null;
        }
        @Override public String toString() { return "Batch[private]"; }
    }

    public static Batch read(CourseConnector.Context context, RawItem selected, BiConsumer<String,Integer> diagnostics)
            throws InputFailure, InterruptedException {
        return MoocExercise.illustratedReview(context, selected, diagnostics);
    }
}
