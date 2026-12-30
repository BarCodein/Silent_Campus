package org.quietcampus.desktop;

import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/** Personal courses have no access to the study notebook, model or export capabilities. */
public interface WorkspaceCourses {
    enum State { AVAILABLE, ENABLED, NO_DRIVER, INVALID_BINDING }
    record Option(String id, String label, State state) {}
    record Candidate(UUID ticket, String course, String group) {
        @Override public String toString() { return "Candidate[private]"; }
    }
    enum Problem { LOGIN_REQUIRED, UNAVAILABLE, MISMATCH, CANCELLED, NO_PREVIEW }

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
    CompletionStage<Result<Boolean>> confirm(UUID ticket, String expectedAccount);
    boolean canPreview(RawItem selected);
    CompletionStage<Result<String>> preview(Task task, RawItem selected, UUID request);
    void cancel(UUID request);
}
