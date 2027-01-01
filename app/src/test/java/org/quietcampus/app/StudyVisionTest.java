package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.QuizInput.Kind;
import org.quietcampus.desktop.StudyAssistant.Failure;
import org.quietcampus.desktop.StudyAssistant.Reason;
import org.quietcampus.mooc.MoocReview.Question;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudyVisionTest {
    @Test void requestInputCarriesTheSameShapeUsedByTheDecoder() throws Exception {
        var sample = ReviewVisionTest.sample();
        var history = ReviewVision.encode(sample);
        assertEquals(10, history.fields().size());
        assertTrue(history.fields().stream()
                .allMatch(field -> field.kind() == Kind.SINGLE && field.choices() == 4));

        var choices = List.of(List.of(text("甲")), List.of(text("乙")), List.of(text("丙")),
                List.of(text("丁")), List.of(text("戊")));
        var prompt = List.of(text("合成题"));
        var mixed = List.of(new Question(0, prompt, choices.subList(0, 3)),
                new Question(1, prompt, choices.subList(0, 4), Kind.MULTIPLE),
                new Question(2, prompt, choices));
        var shots = Collections.nCopies(3, sample.getFirst().prompt().get(1));
        var live = ReviewVision.screenshots(mixed, shots);
        assertEquals(List.of(Kind.SINGLE, Kind.MULTIPLE, Kind.SINGLE),
                live.fields().stream().map(StudyVision.Field::kind).toList());
        assertEquals(List.of(3, 4, 5), live.fields().stream().map(StudyVision.Field::choices).toList());
        assertEquals(Map.of(0, "B", 1, "AC", 2, "E"),
                live.decode("{\"Q1\":\"B\",\"Q2\":\"AC\",\"Q3\":\"E\"}"));
        assertEquals(Map.of(0, "B", 1, "AC", 2, "E"),
                live.decode("{\"Q1\":\" b \",\"Q2\":\"cA\",\"Q3\":\"e\"}"));
        assertThrows(IllegalArgumentException.class,
                () -> live.decode("{\"Q1\":\"B\",\"Q2\":\"aA\",\"Q3\":\"E\"}"));
    }

    @Test void sharedShapeStillRejectsWrongQuestionOrder() throws Exception {
        var sample = ReviewVisionTest.sample();
        var reordered = new ArrayList<>(sample);
        var first = reordered.getFirst();
        reordered.set(0, new Question(1, first.prompt(), first.choices(), first.kind()));
        assertEquals(Reason.INVALID,
                assertThrows(Failure.class, () -> ReviewVision.encode(reordered)).reason());
        var shots = Collections.nCopies(10, first.prompt().get(1));
        assertEquals(Reason.INVALID,
                assertThrows(Failure.class, () -> ReviewVision.screenshots(reordered, shots)).reason());
    }

    private static org.quietcampus.mooc.MoocReview.Part text(String value) {
        return new org.quietcampus.mooc.MoocReview.Part(value, new byte[0]);
    }
}
