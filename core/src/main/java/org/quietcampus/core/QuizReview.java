package org.quietcampus.core;

import org.quietcampus.api.QuizInput;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * A read-only snapshot for review. Presentation letters are meaningful only in this exact,
 * ordered sheet. No method can send an answer, open a URL, or change task completion.
 */
public final class QuizReview {
    /**
     * Selected IDs refer to one question. An empty list and absent text mean unanswered.
     * This value is for local inspection only, never an action or an authorization.
     */
    public record Answer(String questionId, List<String> selectedIds, Optional<String> text) {
        public Answer {
            selectedIds = List.copyOf(selectedIds);
            if (questionId.isBlank() || text.filter(String::isBlank).isPresent()
                    || !selectedIds.isEmpty() && text.isPresent()
                    || selectedIds.stream().distinct().count() != selectedIds.size()) {
                throw new IllegalArgumentException("Invalid local answer");
            }
        }

        public boolean filled() { return !selectedIds.isEmpty() || text.isPresent(); }
        @Override public String toString() { return "Answer[filled=" + filled() + "]"; }
    }

    private final QuizInput.Sheet sheet;
    private final List<StudyQuiz.Question> questions;

    QuizReview(QuizInput.Sheet sheet) {
        this.sheet = sheet;
        questions = sheet.questions().stream().map(q -> new StudyQuiz.Question(switch (q.kind()) {
            case SINGLE -> StudyQuiz.Kind.SINGLE;
            case MULTIPLE -> StudyQuiz.Kind.MULTIPLE;
            case TRUE_FALSE -> StudyQuiz.Kind.TRUE_FALSE;
            case FILL -> StudyQuiz.Kind.FILL;
            case OPEN -> StudyQuiz.Kind.OPEN;
        }, q.prompt(), q.choices().stream().map(QuizInput.Choice::text).toList())).toList();
    }

    public QuizInput.Target target() { return sheet.target(); }
    QuizInput.Sheet sheet() { return sheet; }
    public List<StudyQuiz.Question> questions() { return questions; }

    /** Only ordinal labels and the actual problem. All platform bindings stay in this instance. */
    public String markdown() { return StudyQuiz.markdown(questions); }

    /**
     * Opaque local comparison key for an encrypted notebook. It is not a credential or a grant.
     * Lengths and counts distinguish boundaries even when arbitrary source labels contain separators.
     */
    public String fingerprint() {
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("Missing standard digest");
        }
        var item = target().item();
        var source = item.source();
        fields(digest, "qc.quiz.v1", source.pluginId(), source.account(), source.scope(), item.localId(),
                Long.toString(target().revision()), target().attemptId(), Integer.toString(sheet.questions().size()));
        for (var q : sheet.questions()) {
            fields(digest, q.id(), q.kind().name(), q.prompt(), Integer.toString(q.choices().size()));
            for (var option : q.choices()) fields(digest, option.id(), option.text());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void fields(MessageDigest digest, String... values) {
        for (String value : values) {
            var bytes = value.getBytes(StandardCharsets.UTF_8);
            digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
            digest.update(bytes);
        }
    }

    /** Compare the full sheet, including attempt, IDs, revision, labels and order. No fuzzy remapping. */
    public boolean matches(QuizReview current) { return current != null && sheet.equals(current.sheet); }

    /** Use an independently read current sheet. Only explicit user selections are mapped. */
    public List<Answer> reviewAgainst(QuizReview current, List<String> selections) {
        if (!matches(current)) throw new ConcurrentModificationException("Quiz has changed");
        return map(selections);
    }

    /** Re-check a saved notebook against a freshly read, independently authorized snapshot. */
    public List<Answer> reviewSaved(String fingerprint, List<StudyQuiz.Question> saved, List<String> selections) {
        if (!questions.equals(saved) || !fingerprint().equals(fingerprint)) {
            throw new ConcurrentModificationException("Saved quiz no longer matches");
        }
        return map(selections);
    }

    private List<Answer> map(List<String> selections) {
        var answers = List.copyOf(selections);
        if (answers.size() != questions.size()) throw new IllegalArgumentException("Inconsistent answer count");
        var result = new ArrayList<Answer>();
        for (int i = 0; i < answers.size(); i++) {
            var q = sheet.questions().get(i);
            var value = answers.get(i);
            validate(questions.get(i), value);
            var ids = new ArrayList<String>();
            Optional<String> text = Optional.empty();
            if (q.choices().isEmpty()) {
                if (!value.isBlank()) text = Optional.of(value);
            } else {
                for (int j = 0; j < value.length(); j++) {
                    ids.add(q.choices().get(value.charAt(j) - 'A').id());
                }
            }
            result.add(new Answer(q.id(), ids, text));
        }
        return List.copyOf(result);
    }

    /** Shared between manual practice and structured inputs. Never coerce unknown choices. */
    public static void validate(StudyQuiz.Question question, String text) {
        if (text.length() > 2000 || !StandardCharsets.UTF_8.newEncoder().canEncode(text)
                || text.codePoints().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t')) {
            throw new IllegalArgumentException("答案过长或含有不支持的控制字符。");
        }
        if (question.options().isEmpty() || text.isEmpty()) return;
        if (question.kind() != StudyQuiz.Kind.MULTIPLE && text.length() != 1) {
            throw new IllegalArgumentException("单选与判断只能保留一个选项。");
        }
        int previous = -1;
        for (int i = 0; i < text.length(); i++) {
            int index = text.charAt(i) - 'A';
            if (index <= previous || index >= question.options().size()) {
                throw new IllegalArgumentException("选项顺序或编号已变化，请核对题目。");
            }
            previous = index;
        }
    }

    @Override public String toString() { return "QuizReview[questions=" + questions.size() + "]"; }
}
