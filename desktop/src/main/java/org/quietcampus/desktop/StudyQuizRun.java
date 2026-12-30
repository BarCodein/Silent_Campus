package org.quietcampus.desktop;

import org.quietcampus.core.StudyQuiz;
import org.quietcampus.core.QuizReview;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** Draft answers belong to a snapshot of all questions, including option order. */
final class StudyQuizRun {
    record Item(StudyQuiz.Question question, StudyQuiz.Suggestion suggestion) {}

    private final String source;
    private final List<Item> items;
    private final List<String> answers;
    private final Optional<String> fingerprint;

    static StudyQuizRun read(String source, List<String> saved) {
        return read(source, saved, Optional.empty());
    }

    static StudyQuizRun read(String source, List<String> saved, Optional<String> fingerprint) {
        return new StudyQuizRun(source, StudyQuiz.parse(source), saved, fingerprint);
    }

    static StudyQuizRun from(QuizReview review) {
        // Formatting serves only the editable copy. The actual suggestions use the structured questions.
        return new StudyQuizRun(StudyQuiz.format(review.questions()), review.questions(), List.of(),
                Optional.of(review.fingerprint()));
    }

    private StudyQuizRun(String source, List<StudyQuiz.Question> questions, List<String> saved,
                         Optional<String> fingerprint) {
        if (!saved.isEmpty() && saved.size() != questions.size()) {
            throw new IllegalArgumentException("题目和已存答案数量不一致。");
        }
        this.fingerprint = fingerprint;
        this.source = source;
        this.items = questions.stream().map(q -> new Item(q, StudyQuiz.suggest(q))).toList();
        answers = new ArrayList<>(Collections.nCopies(items.size(), ""));
        for (int i = 0; i < saved.size(); i++) answer(i, saved.get(i));
    }

    String source() { return source; }
    Optional<String> fingerprint() { return fingerprint; }

    List<QuizReview.Answer> verify(QuizReview current) {
        return current.reviewSaved(fingerprint.orElseThrow(), items.stream().map(Item::question).toList(), answers());
    }
    List<Item> items() { return items; }
    List<String> answers() { return List.copyOf(answers); }
    String answer(int i) { return answers.get(i); }
    long filled() { return answers.stream().filter(a -> !a.isBlank()).count(); }
    long suggested() { return items.stream().filter(i -> i.suggestion.answer().isPresent()).count(); }

    boolean canApply(int i) {
        return answers.get(i).isBlank() && items.get(i).suggestion.answer().isPresent();
    }

    void answer(int i, String text) {
        QuizReview.validate(items.get(i).question(), text);
        answers.set(i, text);
    }

    int applyEmpty() {
        int changed = 0;
        for (int i = 0; i < items.size(); i++) {
            if (canApply(i)) {
                answer(i, items.get(i).suggestion.answer().orElseThrow());
                changed++;
            }
        }
        return changed;
    }

    /** Validate all suggestions first, including answers that would be skipped. */
    int applySuggestions(List<String> values) {
        var next = List.copyOf(values);
        if (next.size() != items.size()) throw new IllegalArgumentException("回复数量与当前题目不符。");
        for (int i = 0; i < next.size(); i++) {
            var question = items.get(i).question();
            String value = next.get(i);
            QuizReview.validate(question, value);
            if (question.kind() == StudyQuiz.Kind.FILL && (value.indexOf('\n') >= 0 || value.indexOf('\t') >= 0)) {
                throw new IllegalArgumentException("填空答案须为单行。");
            }
        }
        int applied = 0;
        for (int i = 0; i < next.size(); i++) {
            if (answers.get(i).isBlank() && !next.get(i).isBlank()) {
                answers.set(i, next.get(i));
                applied++;
            }
        }
        return applied;
    }

    /** Only a byte-for-byte identical input can recover previous choices without reconfirmation. */
    List<String> saveFor(String text) {
        if (filled() == 0) return List.of();
        if (!source.equals(text)) throw new IllegalStateException("题目已改，先重新解析或还原题目。");
        return answers();
    }

    String asDocument() {
        var body = new StringBuilder("## 小测整理\n");
        for (int i = 0; i < items.size(); i++) {
            var q = items.get(i).question;
            String answer = answers.get(i);
            body.append('\n').append(i + 1).append(". ").append(q.prompt()).append('\n');
            if (answer.isBlank()) {
                body.append("（待补充）");
            } else if (!q.options().isEmpty()) {
                for (int j = 0; j < answer.length(); j++) {
                    if (j > 0) body.append("、");
                    char letter = answer.charAt(j);
                    body.append(letter).append(". ").append(q.options().get(letter - 'A'));
                }
            } else {
                body.append("答　").append(answer.strip());
            }
            body.append('\n');
        }
        return body.toString().stripTrailing();
    }
}
