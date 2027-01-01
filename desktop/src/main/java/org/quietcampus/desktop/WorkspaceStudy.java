package org.quietcampus.desktop;

import org.quietcampus.core.QuizReview;
import org.quietcampus.core.StudyQuiz;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/** A scratch notebook and independent per-task drafts. Never a platform completion receipt. */
public interface WorkspaceStudy {
    enum Paper {
        RULED("横线纸"), PLAIN("白纸"), GRID("方格纸");

        private final String caption;
        Paper(String caption) { this.caption = caption; }
        @Override public String toString() { return caption; }
    }

    record Draft(String title, String body, Paper paper, boolean handwriting, String questions, List<String> answers,
                 String requirements, List<String> reviewed, Optional<String> quizFingerprint) {
        public Draft(String title, String body, Paper paper, boolean handwriting, String questions, List<String> answers) {
            this(title, body, paper, handwriting, questions, answers, "", List.of(), Optional.empty());
        }

        public Draft(String title, String body, Paper paper, boolean handwriting, String questions, List<String> answers,
                     String requirements, List<String> reviewed) {
            this(title, body, paper, handwriting, questions, answers, requirements, reviewed, Optional.empty());
        }

        public Draft {
            Objects.requireNonNull(paper);
            answers = List.copyOf(answers);
            reviewed = List.copyOf(reviewed);
            if (!valid(title, 120) || title.codePoints().anyMatch(Character::isISOControl)
                    || !valid(body, 20000) || !valid(questions, 20000)
                    || !valid(requirements, 4000) || requirements.isBlank() && !reviewed.isEmpty()
                    || quizFingerprint.filter(value -> !value.matches("[0-9a-f]{64}") || questions.isBlank()).isPresent()
                    || reviewed.size() > 16 || reviewed.stream().distinct().count() != reviewed.size()
                    || reviewed.stream().anyMatch(r -> !valid(r, 128) || r.isBlank())
                    || answers.size() > 40 || questions.isBlank() && !answers.isEmpty()
                    || answers.stream().anyMatch(a -> !valid(a, 2000))) {
                throw new IllegalArgumentException("Invalid notebook contents");
            }
        }

        private static boolean valid(String text, int max) {
            return text.length() <= max && StandardCharsets.UTF_8.newEncoder().canEncode(text)
                    && text.codePoints().noneMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t');
        }

        @Override public String toString() { return "Draft[private]"; }
    }

    record Snapshot(long version, Optional<Draft> draft) {
        public Snapshot {
            if (version < 0 || draft.isEmpty() != (version == 0)) {
                throw new IllegalArgumentException("Invalid draft state");
            }
        }

        public static Snapshot empty() { return new Snapshot(0, Optional.empty()); }
    }

    CompletionStage<Snapshot> load(Optional<UUID> task);

    CompletionStage<Snapshot> save(Optional<UUID> task, long expectedVersion, Draft draft);

    @FunctionalInterface
    interface PracticeQuiz {
        CompletionStage<QuizReview> read();
    }

    /** Explicit sample selection only. The host, never the text editor, determines the authorized target. */
    default Optional<PracticeQuiz> sampleQuiz() { return Optional.empty(); }

    /** Only available in offline workspaces with explicitly offered extra examples. */
    default boolean offersCourses() { return false; }
    /** Optional isolated platform examples, never a list of live accounts. */
    default Map<String, String> platformExamples() { return Map.of(); }
    default CompletionStage<Boolean> enablePlatformExample(String id) {
        return java.util.concurrent.CompletableFuture.failedStage(new UnsupportedOperationException());
    }
    default CompletionStage<Boolean> enableCourses() {
        return java.util.concurrent.CompletableFuture.failedStage(new UnsupportedOperationException());
    }

    record Readback(int filled, int untouched, boolean example) {}

    interface CourseQuiz extends PracticeQuiz {
        boolean canRehearse();
        boolean hasExample();
        CompletionStage<Readback> rehearse(String fingerprint, List<StudyQuiz.Question> questions,
                                          List<String> answers, boolean example);
    }

    /** The UI may ask for this capability without triggering discovery, disk access or a read. */
    default Optional<CourseQuiz> courseQuiz(Task task, RawItem evidence) { return Optional.empty(); }

    final class NoPreview extends IllegalStateException {
        public enum Reason { NO_ENTRY, INACTIVE, LOGIN_REQUIRED, INVALID_DATA, UNAVAILABLE }
        private final Reason reason;

        public NoPreview() { this(Reason.NO_ENTRY); }

        public NoPreview(Reason reason) {
            super(switch (reason) {
                case NO_ENTRY -> "此任务没有安全的只读预览。";
                case INACTIVE -> "来源状态已改变，请返回任务页重新打开。";
                case LOGIN_REQUIRED -> "课程登录已失效，请先核对来源状态。";
                case INVALID_DATA -> "题面不完整或与当前任务不符。";
                case UNAVAILABLE -> "暂时无法读取课程题面，请稍后重试。";
            } + "原草稿已保留。");
            this.reason = reason;
        }

        public Reason reason() { return reason; }
    }

    /** No model is contacted until a specific prepared request is approved in the study window. */
    default Optional<StudyAssistant> assistant() { return Optional.empty(); }

    /** Optional deployment-configured handwriting export. No discovery or process starts on this call. */
    default Optional<StudyHandwriting> handwriting() { return Optional.empty(); }
}
