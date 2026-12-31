package org.quietcampus.mooc;

import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Test-only isolated platform. It is deliberately separate from the browser copy:
 * the copy supplies actual control values, while this store alone owns accepted
 * records and answers receipt queries. No network, task state or authority lives here.
 * <p>
 * The shared instance is reused when a caller is rebuilt after its response was lost.
 * Tests must call {@link #reset()} between scenarios; production code never loads this class.
 */
final class OfflineReceiptFixture {
    /** One complete request built from the browser controls, never from a local checkbox mirror. */
    record Submission(UUID operation, QuizInput.Target target, UUID requestId,
                      QuizDraft readback, Map<MoocRehearsal.Field, String> controls) {
        Submission {
            Objects.requireNonNull(operation);
            Objects.requireNonNull(target);
            Objects.requireNonNull(requestId);
            Objects.requireNonNull(readback);
            Objects.requireNonNull(controls);
            if (!target.equals(readback.source().target()) || !requestId.equals(readback.requestId())
                    || controls.values().stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException("Inconsistent simulated submission");
            }
            controls = Map.copyOf(controls);
        }

        @Override public String toString() { return "Submission[controls=" + controls.size() + "]"; }
    }

    /** Platform-owned receipt, including the complete readback it accepted. */
    record Stored(Submission submission, ActionOutput.Outcome outcome) {
        Stored {
            Objects.requireNonNull(submission);
            Objects.requireNonNull(outcome);
        }

        @Override public String toString() { return "Stored[outcome=" + outcome + "]"; }
    }

    record Delivery(ActionOutput.Outcome outcome, boolean lostResponse) {
        Delivery {
            Objects.requireNonNull(outcome);
        }

        @Override public String toString() {
            return "Delivery[outcome=" + outcome + ",lostResponse=" + lostResponse + "]";
        }
    }

    // A test fixture, not application storage. The caller and browser context can be rebuilt
    // while this single platform keeps its records.
    private static final OfflineReceiptFixture SHARED = new OfflineReceiptFixture();

    private final Map<UUID, Stored> records = new LinkedHashMap<>();
    private final Map<UUID, ActionOutput.Outcome> plannedOutcomes = new HashMap<>();
    private final Set<UUID> loseNextResponse = new HashSet<>();
    private int received;
    private int lookups;

    private OfflineReceiptFixture() {}

    static OfflineReceiptFixture shared() {
        return SHARED;
    }

    /** Clears only the test platform. A caller or browser is never touched here. */
    static void reset() {
        SHARED.clear();
    }

    private synchronized void clear() {
        records.clear();
        plannedOutcomes.clear();
        loseNextResponse.clear();
        received = 0;
        lookups = 0;
    }

    /**
     * Test control for the simulated response. Must be set before the first dispatch.
     * The default is a confirmed receipt.
     */
    synchronized void plan(UUID operation, ActionOutput.Outcome outcome) {
        Objects.requireNonNull(operation);
        Objects.requireNonNull(outcome);
        if (records.containsKey(operation) || plannedOutcomes.containsKey(operation)) {
            throw new IllegalStateException("Outcome already set");
        }
        plannedOutcomes.put(operation, outcome);
    }

    /** Records an outcome on the next new submission but drops its response once. */
    synchronized void loseResponse(UUID operation) {
        Objects.requireNonNull(operation);
        if (records.containsKey(operation) || loseNextResponse.contains(operation)) {
            throw new IllegalStateException("Response already handled");
        }
        loseNextResponse.add(operation);
    }

    /**
     * Accepts one operation ID exactly once. A retry of the identical request returns the
     * original result without adding a record. Reusing the ID with different content is
     * rejected and leaves the original record untouched.
     */
    synchronized Delivery receive(Submission submission) {
        Objects.requireNonNull(submission);
        received++;
        UUID operation = submission.operation();
        Stored previous = records.get(operation);
        if (previous != null) {
            if (!previous.submission().equals(submission)) {
                throw new IllegalStateException("Conflicting simulated submission");
            }
            return new Delivery(previous.outcome(), false);
        }
        ActionOutput.Outcome outcome = plannedOutcomes.remove(operation);
        if (outcome == null) outcome = ActionOutput.Outcome.CONFIRMED;
        records.put(operation, new Stored(submission, outcome));
        return new Delivery(outcome, loseNextResponse.remove(operation));
    }

    /** Independent read used by the caller-facing lookup; only this call is counted as a query. */
    synchronized Optional<Stored> lookup(UUID operation) {
        Objects.requireNonNull(operation);
        lookups++;
        return Optional.ofNullable(records.get(operation));
    }

    /** Test inspection that never changes the independent query count. */
    synchronized Optional<Stored> find(UUID operation) {
        return Optional.ofNullable(records.get(Objects.requireNonNull(operation)));
    }

    synchronized int received() {
        return received;
    }

    synchronized int records() {
        return records.size();
    }

    synchronized int lookups() {
        return lookups;
    }
}
