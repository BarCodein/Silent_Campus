package org.quietcampus.mooc;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput.Sheet;
import org.quietcampus.api.QuizRehearsal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static org.quietcampus.api.InputFailure.Reason.INVALID_DATA;
import static org.quietcampus.mooc.MoocPlugin.interrupt;

/** One local copy per request. There is deliberately no public page or transport parameter. */
public final class MoocRehearsal implements QuizRehearsal {
    record Field(String question, String option) {}
    record State(Sheet sheet, Map<Field, String> values) {
        State { values = Map.copyOf(values); }
        @Override public String toString() { return "State[size=" + values.size() + "]"; }
    }

    // Package-private seam for the disconnected browser fixture. Verify auxiliary controls on every scan.
    interface Copy {
        State scan() throws InterruptedException, InputFailure;
        void change(Field field, String value) throws InterruptedException, InputFailure;
    }

    private static final class MemoryCopy implements Copy {
        private final Sheet sheet;
        private final Map<Field, String> controls;

        MemoryCopy(Sheet sheet) {
            this.sheet = sheet;
            controls = blank(sheet);
        }

        @Override public State scan() { return new State(sheet, controls); }

        @Override public void change(Field field, String value) {
            if (!controls.replace(field, "", value)) throw new IllegalStateException();
        }
    }

    private static Map<Field, String> blank(Sheet sheet) {
        var fields = new LinkedHashMap<Field, String>();
        for (var q : sheet.questions()) {
            if (q.choices().isEmpty()) fields.put(new Field(q.id(), ""), "");
            for (var option : q.choices()) fields.put(new Field(q.id(), option.id()), "");
        }
        return fields;
    }

    /** One-based question positions. An unverified change may already have taken effect. */
    public record Report(List<Integer> verifiedWrites, int uncertainQuestion, List<Integer> mismatches) {
        public Report {
            verifiedWrites = List.copyOf(verifiedWrites);
            mismatches = List.copyOf(mismatches);
        }
    }

    private final UUID request;
    private final Copy copy;
    private final List<Integer> verified = new ArrayList<>();
    private final List<Integer> mismatches = new ArrayList<>();
    private int pending;
    private boolean used;

    public MoocRehearsal(UUID request, Sheet fresh) {
        this(request, new MemoryCopy(fresh));
    }

    MoocRehearsal(UUID request, Copy copy) {
        this.request = Objects.requireNonNull(request);
        this.copy = Objects.requireNonNull(copy);
    }

    public synchronized Report report() { return new Report(verified, pending, mismatches); }

    @Override
    public synchronized QuizDraft replay(QuizDraft proposed) throws InputFailure, InterruptedException {
        interrupt();
        if (used || !request.equals(proposed.requestId())) throw new InputFailure(INVALID_DATA);
        used = true;
        try {
            Sheet sheet = proposed.source();
            var expected = blank(sheet);
            verify(sheet, expected);
            int position = 0;
            for (var answer : proposed.values()) {
                position++;
                switch (answer) {
                    case QuizDraft.Review ignored -> { }
                    case QuizDraft.Write text -> apply(sheet, expected, position,
                            new Field(text.questionId(), ""), text.text());
                    case QuizDraft.Select selection -> {
                        for (String option : selection.optionIds()) {
                            apply(sheet, expected, position, new Field(selection.questionId(), option), "1");
                        }
                    }
                }
            }
            return reconstruct(verify(sheet, expected));
        } catch (RuntimeException invalid) {
            interrupt();
            throw new InputFailure(INVALID_DATA);
        }
    }

    private State verify(Sheet sheet, Map<Field, String> expected) throws InputFailure, InterruptedException {
        interrupt();
        State now = copy.scan();
        interrupt();
        if (!sheet.equals(now.sheet())) throw new InputFailure(INVALID_DATA);
        if (!expected.equals(now.values())) {
            int position = 0;
            for (var question : sheet.questions()) {
                position++;
                if (expected.entrySet().stream().anyMatch(e -> e.getKey().question().equals(question.id())
                        && !e.getValue().equals(now.values().get(e.getKey())))) {
                    mismatches.add(position);
                }
            }
            throw new InputFailure(INVALID_DATA);
        }
        return now;
    }

    private void apply(Sheet sheet, Map<Field, String> expected, int position, Field field, String value)
            throws InputFailure, InterruptedException {
        verify(sheet, expected);
        pending = position;
        copy.change(field, value);
        expected.put(field, value);
        verify(sheet, expected);
        verified.add(position);
        pending = 0;
    }

    private QuizDraft reconstruct(State state) {
        var answers = new ArrayList<QuizDraft.Value>();
        for (var q : state.sheet().questions()) {
            String text = state.values().getOrDefault(new Field(q.id(), ""), "");
            var selected = q.choices().stream()
                    .filter(c -> "1".equals(state.values().get(new Field(q.id(), c.id()))))
                    .map(c -> c.id()).toList();
            if (!selected.isEmpty()) answers.add(new QuizDraft.Select(q.id(), selected));
            else if (!text.isEmpty()) answers.add(new QuizDraft.Write(q.id(), text));
            else answers.add(new QuizDraft.Review(q.id()));
        }
        return new QuizDraft(request, state.sheet(), answers);
    }
}
