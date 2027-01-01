package org.quietcampus.app;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import org.quietcampus.api.QuizInput.Kind;
import org.quietcampus.mooc.MoocReview.Question;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * The single paper-shape boundary for historical and live screenshots. It owns the question
 * label/index conversion, allowed kind/choice ranges, answer-letter sets and response decoding.
 */
final class StudyVision {
    private StudyVision() {}

    private static final int HISTORY_COUNT = 10;
    private static final int HISTORY_CHOICES = 4;
    private static final int MAX_CHOICES = 26;

    // Keep only the answer shape in the decoder, not the original images or option text.
    record Field(Kind kind, int choices) {
        String check(String letters) {
            if (letters.isEmpty() || letters.length() > choices
                    || kind == Kind.SINGLE && letters.length() != 1) throw invalid();
            char[] sorted = letters.toCharArray();
            Arrays.sort(sorted);
            for (int i = 0; i < sorted.length; i++) {
                if (sorted[i] < 'A' || sorted[i] >= 'A' + choices
                        || i > 0 && sorted[i] == sorted[i - 1]) throw invalid();
            }
            return new String(sorted);
        }
    }

    static List<Field> historyFields() {
        return Collections.nCopies(HISTORY_COUNT, new Field(Kind.SINGLE, HISTORY_CHOICES));
    }

    static boolean fits(List<Question> questions, List<Field> fields) {
        if (questions == null || fields == null || questions.size() != fields.size()) return false;
        for (int i = 0; i < questions.size(); i++) {
            var question = questions.get(i);
            var field = fields.get(i);
            if (question == null || field == null || question.index() != i
                    || question.kind() != field.kind()
                    || question.choices() == null || question.choices().size() != field.choices()) return false;
        }
        return true;
    }

    static List<Field> fields(List<Question> questions) {
        if (questions == null || questions.isEmpty()) throw invalid();
        var fields = new ArrayList<Field>(questions.size());
        for (int i = 0; i < questions.size(); i++) {
            var question = questions.get(i);
            if (question == null || question.index() != i
                    || question.kind() != Kind.SINGLE && question.kind() != Kind.MULTIPLE
                    || question.choices() == null || question.choices().size() < 2
                    || question.choices().size() > MAX_CHOICES) throw invalid();
            fields.add(new Field(question.kind(), question.choices().size()));
        }
        return List.copyOf(fields);
    }

    static String label(int index) {
        return "Q" + (index + 1);
    }

    private static int index(String name, int count) {
        if (!name.matches("Q[1-9][0-9]*")) return -1;
        try {
            int index = Integer.parseInt(name.substring(1)) - 1;
            return index >= 0 && index < count ? index : -1;
        } catch (NumberFormatException malformed) {
            return -1;
        }
    }

    static Map<Integer, String> decode(String text) {
        return decode(text, historyFields());
    }

    static Map<Integer, String> decode(String text, List<Field> fields) {
        return decode(text, fields, ignored -> {});
    }

    static Map<Integer, String> decode(String text, List<Field> fields, IntConsumer badQuestion) {
        int question = 0;
        try (var reader = new JsonReader(new StringReader(text))) {
            reader.setStrictness(Strictness.STRICT);
            reader.beginObject();
            var result = new HashMap<Integer, String>();
            while (reader.hasNext()) {
                String name = reader.nextName();
                int index = index(name, fields.size());
                if (index < 0) throw invalid();
                question = index + 1;
                if (reader.peek() != JsonToken.STRING || result.containsKey(index)) throw invalid();
                result.put(index, fields.get(index).check(reader.nextString()));
                question = 0;
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw invalid();
            for (int i = 0; i < fields.size(); i++) {
                if (!result.containsKey(i)) {
                    question = i + 1;
                    throw invalid();
                }
            }
            return Map.copyOf(result);
        } catch (IOException | RuntimeException malformed) {
            if (question > 0) badQuestion.accept(question);
            throw invalid();
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid or incomplete review response");
    }
}
