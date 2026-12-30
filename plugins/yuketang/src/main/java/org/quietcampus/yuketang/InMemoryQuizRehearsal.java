package org.quietcampus.yuketang;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput;
import org.quietcampus.api.QuizRehearsal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Disconnected in-memory blank controls for a local rehearsal only. It is single-use:
 * filled controls are never reused for another proposed draft. No network, account,
 * server write, submission or receipt exists in this class.
 */
public final class InMemoryQuizRehearsal implements QuizRehearsal {
    private final QuizInput.Sheet form;
    private final Map<String, Map<String, Boolean>> choiceControls = new LinkedHashMap<>();
    private final Map<String, String> textControls = new LinkedHashMap<>();
    private boolean touched;
    private QuizDraft lastReadback;

    public InMemoryQuizRehearsal(QuizInput.Sheet blankForm) {
        this.form = Objects.requireNonNull(blankForm);
        for (QuizInput.Question question : form.questions()) {
            if (question.choices().isEmpty()) {
                textControls.put(question.id(), "");
            } else {
                Map<String, Boolean> controls = new LinkedHashMap<>();
                for (QuizInput.Choice choice : question.choices()) {
                    controls.put(choice.id(), false);
                }
                choiceControls.put(question.id(), controls);
            }
        }
    }

    @Override
    public synchronized QuizDraft replay(QuizDraft proposed) throws InputFailure, InterruptedException {
        Objects.requireNonNull(proposed);
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
        if (touched || !controlsBlank() || !form.equals(proposed.source())) {
            throw invalid();
        }
        List<QuizInput.Question> questions = form.questions();
        List<QuizDraft.Value> values = proposed.values();
        if (questions.size() != values.size()) {
            throw invalid();
        }
        for (int index = 0; index < questions.size(); index++) {
            QuizInput.Question question = questions.get(index);
            QuizDraft.Value value = values.get(index);
            if (!question.id().equals(value.questionId())) {
                throw invalid();
            }
            switch (value) {
                case QuizDraft.Review ignored -> {
                }
                case QuizDraft.Select select -> validateSelect(question, select);
                case QuizDraft.Write write -> validateWrite(question, write);
            }
        }
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
        for (int index = 0; index < questions.size(); index++) {
            QuizInput.Question question = questions.get(index);
            QuizDraft.Value value = values.get(index);
            switch (value) {
                case QuizDraft.Review ignored -> {
                    // Deliberately leave all controls of this question untouched.
                }
                case QuizDraft.Select select -> {
                    Map<String, Boolean> controls = choiceControls.get(question.id());
                    for (String optionId : select.optionIds()) {
                        controls.put(optionId, true);
                    }
                }
                case QuizDraft.Write write -> textControls.put(question.id(), write.text());
            }
        }
        touched = true;
        List<QuizDraft.Value> readback = new ArrayList<>();
        for (QuizInput.Question question : questions) {
            if (question.choices().isEmpty()) {
                String text = textControls.getOrDefault(question.id(), "");
                if (text.isBlank()) {
                    readback.add(new QuizDraft.Review(question.id()));
                } else {
                    readback.add(new QuizDraft.Write(question.id(), text));
                }
            } else {
                Map<String, Boolean> controls = choiceControls.get(question.id());
                List<String> selected = new ArrayList<>();
                for (QuizInput.Choice choice : question.choices()) {
                    if (Boolean.TRUE.equals(controls.get(choice.id()))) {
                        selected.add(choice.id());
                    }
                }
                if (selected.isEmpty()) {
                    readback.add(new QuizDraft.Review(question.id()));
                } else {
                    readback.add(new QuizDraft.Select(question.id(), selected));
                }
            }
        }
        QuizDraft observed;
        try {
            observed = new QuizDraft(proposed.requestId(), form, readback);
        } catch (IllegalArgumentException invalid) {
            throw invalid();
        }
        lastReadback = observed;
        return observed;
    }

    public synchronized Optional<QuizDraft> lastReadback() {
        return Optional.ofNullable(lastReadback);
    }

    /** True only while every control is still blank and no rehearsal has been applied. */
    public synchronized boolean isClean() {
        return !touched && controlsBlank();
    }

    public synchronized Map<String, List<String>> selectedChoices() {
        Map<String, List<String>> snapshot = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, Boolean>> entry : choiceControls.entrySet()) {
            List<String> selected = new ArrayList<>();
            for (Map.Entry<String, Boolean> control : entry.getValue().entrySet()) {
                if (Boolean.TRUE.equals(control.getValue())) {
                    selected.add(control.getKey());
                }
            }
            snapshot.put(entry.getKey(), List.copyOf(selected));
        }
        return Collections.unmodifiableMap(snapshot);
    }

    public synchronized Map<String, String> writtenTexts() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(textControls));
    }

    private static void validateSelect(QuizInput.Question question, QuizDraft.Select select) throws InputFailure {
        if (question.choices().isEmpty()) {
            throw invalid();
        }
        List<String> known = question.choices().stream().map(QuizInput.Choice::id).toList();
        if (select.optionIds().isEmpty()) {
            throw invalid();
        }
        int previous = -1;
        for (String optionId : select.optionIds()) {
            int position = known.indexOf(optionId);
            if (position <= previous) {
                throw invalid();
            }
            previous = position;
        }
        if (question.kind() != QuizInput.Kind.MULTIPLE && select.optionIds().size() != 1) {
            throw invalid();
        }
    }

    private static void validateWrite(QuizInput.Question question, QuizDraft.Write write) throws InputFailure {
        if (!question.choices().isEmpty()
                || (question.kind() != QuizInput.Kind.FILL && question.kind() != QuizInput.Kind.OPEN)) {
            throw invalid();
        }
        if (question.kind() == QuizInput.Kind.FILL
                && (write.text().indexOf('\n') >= 0 || write.text().indexOf('\t') >= 0)) {
            throw invalid();
        }
    }

    private boolean controlsBlank() {
        for (Map<String, Boolean> controls : choiceControls.values()) {
            if (controls.values().stream().anyMatch(Boolean::booleanValue)) {
                return false;
            }
        }
        return textControls.values().stream().allMatch(String::isBlank);
    }

    private static InputFailure invalid() {
        return new InputFailure(InputFailure.Reason.INVALID_DATA);
    }
}
