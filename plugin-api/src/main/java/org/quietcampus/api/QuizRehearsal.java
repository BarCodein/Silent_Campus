package org.quietcampus.api;

import java.util.Objects;

/**
 * Local, isolated exercise only. Never register as a CampusPlugin or ActionOutput.
 * The adapter owns a disconnected, empty form and its item-to-control mapping.
 * Check the full sheet and form before changing any field. Leave Review untouched.
 * Return a new draft reconstructed from the actual form using the same request ID.
 * Any side effect, ambiguity, stale sheet or interruption stops the exercise.
 */
@FunctionalInterface
public interface QuizRehearsal {
    QuizDraft replay(QuizDraft proposed) throws InputFailure, InterruptedException;

    /** Counts for a local readback only. These are neither a grade nor a platform receipt. */
    record Counts(int filled, int untouched) {
        public Counts {
            if (filled < 0 || untouched < 0 || filled > 40 || untouched > 40
                    || filled + untouched < 1 || filled + untouched > 40) {
                throw new IllegalArgumentException("Invalid rehearsal counts");
            }
        }
    }

    /** Require an independent result and exact identity, order, values and untouched fields. */
    static Counts checked(QuizRehearsal adapter, QuizDraft proposed)
            throws InputFailure, InterruptedException {
        Objects.requireNonNull(adapter);
        Objects.requireNonNull(proposed);
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        QuizDraft observed;
        try {
            observed = adapter.replay(proposed);
        } catch (RuntimeException invalid) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        if (observed == proposed || !proposed.equals(observed)) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
        int reviewed = (int) observed.values().stream().filter(QuizDraft.Review.class::isInstance).count();
        return new Counts(observed.values().size() - reviewed, reviewed);
    }
}
