package org.quietcampus.desktop;

import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/** List refresh and preview never authorize solving. Only a separate explicit enrollment can do so. */
public interface WorkspaceCourses {
    enum Exercise { UNAVAILABLE, ELIGIBLE, RUNNING, RECORDED, LOGIN_REQUIRED, MANUAL, CHECK_PLATFORM, OWNER_CONFIRMED, COMPLETED,
        START_PAGE, PLEDGE, GRADE, PLEDGE_AND_GRADE }

    enum ExerciseAction { LOOKUP, CONFIRM, RETAKE, RESUME, AUTOMATE }
    /** Cached independently of the inbox. One request can publish RUNNING and a terminal result. */
    record ExerciseUpdate(UUID request, RawItem item, ExerciseAction action, Exercise status, boolean receiptRead) {
        @Override public String toString() { return "ExerciseUpdate[" + action + ", " + status + "]"; }
    }
    default Optional<ExerciseUpdate> exerciseUpdate() { return Optional.empty(); }

    /** A cached view, safe on the FX thread. */
    default Exercise exercise(RawItem item) { return Exercise.UNAVAILABLE; }

    /** A one-item, one-attempt enrollment. Completion means queued, not submitted. */
    default CompletionStage<Boolean> enrollExercise(RawItem item) {
        return java.util.concurrent.CompletableFuture.completedStage(false);
    }
    default boolean canResumeSpoc(RawItem item) { return false; }
    default boolean canRetakeSpoc(RawItem item) { return false; }
    default CompletionStage<Boolean> retakeSpoc(RawItem item) {
        return java.util.concurrent.CompletableFuture.completedStage(false);
    }
    default boolean supportsSpoc(RawItem item) { return false; }
    /** An earlier no-score exercise may also have a read-only SPOC record. */
    default boolean supportsExpiredPractice(RawItem item) { return !supportsSpoc(item); }
    /** Cached course setting. A verified list is not an exercise permit. */
    default Optional<String> spocAddress(RawItem item) { return Optional.empty(); }
    default String receipt(RawItem item) { return ""; }
    default boolean stoppedBeforeDispatch(RawItem item) { return false; }
    /** A lookup must never invoke the solver or the writer. */
    default CompletionStage<Boolean> spocExercise(RawItem item, String listAddress, boolean lookup) {
        return java.util.concurrent.CompletableFuture.completedStage(false);
    }
    /** True only after a successful read-only lookup found a submission while the local result is unknown. */
    default boolean canConfirmSpoc(RawItem item) { return false; }
    /** Queues one final read-only check and a task-level owner closure. Never submits. */
    default CompletionStage<Boolean> confirmSpoc(RawItem item) {
        return java.util.concurrent.CompletableFuture.completedStage(false);
    }

    enum State { AVAILABLE, ENABLED, NO_DRIVER, INVALID_BINDING }
    record Option(String id, String label, State state) {}
    record Summary(int quizzes, int assignments, int reviews, int deadlines, int unknown, boolean refresh) {
        public static Summary count(List<RawItem> items, boolean refresh) {
            int quizzes = 0, assignments = 0, reviews = 0, deadlines = 0, unknown = 0;
            for (var item : items) {
                if (item.kind() == RawItem.Kind.QUIZ) quizzes++;
                else if (item.kind() == RawItem.Kind.ASSIGNMENT) {
                    if (item.body().equals("互评") && item.title().endsWith(" · 互评")) reviews++;
                    else assignments++;
                } else continue;
                if (item.dueAt().isPresent()) deadlines++;
                if (item.progress() == RawItem.Progress.UNKNOWN) unknown++;
            }
            return new Summary(quizzes, assignments, reviews, deadlines, unknown, refresh);
        }

        String counts() {
            return "测验 " + quizzes + " 项 · 作业 " + assignments + " 项"
                    + (reviews == 0 ? "" : " · 互评 " + reviews + " 项");
        }
    }
    record Candidate(UUID ticket, String course, String group, Optional<Summary> summary) {
        public Candidate(UUID ticket, String course, String group) {
            this(ticket, course, group, Optional.empty());
        }
        @Override public String toString() { return "Candidate[private]"; }
    }
    enum Problem {
        LOGIN_REQUIRED, UNAVAILABLE, MISMATCH, CANCELLED, NO_PREVIEW,
        HOME_REDIRECT, OWNER_UNVERIFIED, TERM_UNVERIFIED, IMPORT_FAILED, BUSY_OR_PAUSED
    }

    /** A lookup or preview returns either one value or a display-safe reason. */
    record Result<T>(Optional<T> value, Optional<Problem> problem) {
        public Result {
            if (value.isPresent() == problem.isPresent()) throw new IllegalArgumentException();
        }
        public static <T> Result<T> ok(T value) { return new Result<>(Optional.of(value), Optional.empty()); }
        public static <T> Result<T> failed(Problem reason) {
            return new Result<>(Optional.empty(), Optional.of(reason));
        }
        @Override public String toString() { return "Result[success=" + value.isPresent() + "]"; }
    }

    /** Nonblocking, immutable, no browser or file I/O. */
    List<Option> options();
    CompletionStage<Result<Candidate>> find(String id, UUID request);
    default boolean supportsOwnerArrival() { return false; }
    default boolean supportsOwnerList() { return false; }
    default CompletionStage<Result<Candidate>> readWithOwner(UUID request,
                                                             java.util.function.Predicate<String> confirm) {
        return java.util.concurrent.CompletableFuture.completedStage(Result.failed(Problem.UNAVAILABLE));
    }
    /** Only for an explicit public MOOC directory lookup. The connector prompts on a worker thread. */
    default CompletionStage<Result<Candidate>> findWithOwner(UUID request,
                                                             java.util.function.Predicate<String> confirm) {
        return java.util.concurrent.CompletableFuture.completedStage(Result.failed(Problem.UNAVAILABLE));
    }
    CompletionStage<Result<Boolean>> confirm(UUID ticket, String expectedAccount);
    boolean canPreview(RawItem selected);
    CompletionStage<Result<String>> preview(Task task, RawItem selected, UUID request);
    void cancel(UUID request);
}
