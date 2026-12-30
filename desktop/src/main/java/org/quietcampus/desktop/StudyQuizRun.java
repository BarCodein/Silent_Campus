package org.quietcampus.desktop;

import org.quietcampus.core.StudyQuiz;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Draft answers belong to a snapshot of all questions, including option order. */
final class StudyQuizRun {
    record Item(StudyQuiz.Question question, StudyQuiz.Suggestion suggestion) {}

    private final String source;
    private final List<Item> items;
    private final List<String> answers;

    static StudyQuizRun read(String source, List<String> saved) {
        var questions = StudyQuiz.parse(source);
        if (!saved.isEmpty() && saved.size() != questions.size()) {
            throw new IllegalArgumentException("题目和已存答案数量不一致。");
        }
        var items = questions.stream().map(q -> new Item(q, StudyQuiz.suggest(q))).toList();
        return new StudyQuizRun(source, items, saved);
    }

    private StudyQuizRun(String source, List<Item> items, List<String> saved) {
        this.source = source;
        this.items = items;
        answers = new ArrayList<>(Collections.nCopies(items.size(), ""));
        for (int i = 0; i < saved.size(); i++) answer(i, saved.get(i));
    }

    String source() { return source; }
    List<Item> items() { return items; }
    List<String> answers() { return List.copyOf(answers); }
    String answer(int i) { return answers.get(i); }
    long filled() { return answers.stream().filter(a -> !a.isBlank()).count(); }
    long suggested() { return items.stream().filter(i -> i.suggestion.answer().isPresent()).count(); }

    boolean canApply(int i) {
        return answers.get(i).isBlank() && items.get(i).suggestion.answer().isPresent();
    }

    void answer(int i, String text) {
        var q = items.get(i).question();
        if (text.length() > 2000 || text.codePoints().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t')) {
            throw new IllegalArgumentException("答案过长或含有不支持的控制字符。");
        }
        if (!q.options().isEmpty() && !text.isEmpty()) {
            if (q.kind() != StudyQuiz.Kind.MULTIPLE && text.length() != 1) {
                throw new IllegalArgumentException("单选与判断只能保留一个选项。");
            }
            int previous = -1;
            for (int j = 0; j < text.length(); j++) {
                int index = text.charAt(j) - 'A';
                if (index <= previous || index >= q.options().size()) {
                    throw new IllegalArgumentException("选项顺序或编号已变化，请核对题目。");
                }
                previous = index;
            }
        }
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
