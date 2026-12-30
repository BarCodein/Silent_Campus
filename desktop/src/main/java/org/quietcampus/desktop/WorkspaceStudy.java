package org.quietcampus.desktop;

import org.quietcampus.core.QuizReview;

import java.nio.charset.StandardCharsets;
import java.util.List;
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

    /** No model is contacted until a specific prepared request is approved in the study window. */
    default Optional<StudyAssistant> assistant() { return Optional.empty(); }
}
