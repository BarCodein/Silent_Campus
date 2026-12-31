package org.quietcampus.mooc;

import com.microsoft.playwright.Browser;
import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static org.quietcampus.api.InputFailure.Reason.INVALID_DATA;

/**
 * Test-only offline submission fixture for a quiz. It owns one disconnected browser copy
 * of {@code fresh}, uses the existing rehearsal to fill and verify actual controls, then
 * offers the observed values to the separate simulated platform.
 *
 * <p>It never opens a network page, performs a real submit, stores authority, or decides
 * whether work may be dispatched. The application's grant, journal and recovery logic
 * stay outside this class. In particular, a lookup reads only the platform's stored record:
 * it never reconstructs a receipt from the local controls or the last submit return value.
 */
final class OfflineSubmission implements AutoCloseable {
    record Receipt(UUID operation, QuizInput.Target target, UUID requestId,
                   ActionOutput.Outcome outcome) {
        Receipt {
            Objects.requireNonNull(operation);
            Objects.requireNonNull(target);
            Objects.requireNonNull(requestId);
            Objects.requireNonNull(outcome);
        }

        @Override public String toString() { return "Receipt[outcome=" + outcome + "]"; }
    }

    private final QuizInput.Sheet fresh;
    private final OfflineForm copy;
    private final OfflineReceiptFixture platform;
    private int submissions;
    private int networkRequests;
    private boolean closed;

    OfflineSubmission(Browser browser, QuizInput.Sheet fresh) {
        this.fresh = Objects.requireNonNull(fresh);
        this.platform = OfflineReceiptFixture.shared();
        this.copy = new OfflineForm(Objects.requireNonNull(browser), fresh);
        copy.observeActions();
    }

    /**
     * Fills the verified offline copy, reads the controls again and sends that observed
     * submission to the isolated platform. A dropped response is UNKNOWN, never CONFIRMED.
     * This fixture never retries itself; callers must use {@link #lookup(UUID)} to reconcile.
     */
    ActionOutput.Outcome submit(UUID operation, QuizDraft draft)
            throws InputFailure, InterruptedException {
        Objects.requireNonNull(operation);
        Objects.requireNonNull(draft);
        ensureOpen();
        interrupted();
        if (!fresh.equals(draft.source())
                || draft.values().stream().anyMatch(QuizDraft.Review.class::isInstance)) {
            throw invalid();
        }

        QuizDraft observed;
        Map<MoocRehearsal.Field, String> controls;
        try {
            verifyNoEffects();
            var rehearsal = new MoocRehearsal(draft.requestId(), copy);
            var replayed = rehearsal.replay(draft);
            if (!draft.equals(replayed)) throw invalid();
            var state = copy.scan();
            if (!fresh.equals(state.sheet())) throw invalid();
            controls = state.values();
            observed = observed(draft.requestId(), fresh, controls);
            if (!draft.equals(observed)) throw invalid();
            verifyNoEffects();
        } catch (InputFailure | InterruptedException stopped) {
            throw stopped;
        } catch (RuntimeException malformed) {
            throw invalid();
        }

        interrupted();
        submissions++;
        var delivery = platform.receive(new OfflineReceiptFixture.Submission(
                operation, fresh.target(), draft.requestId(), observed, controls));
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        return delivery.lostResponse() ? ActionOutput.Outcome.UNKNOWN : delivery.outcome();
    }

    /**
     * Reads the platform's own record. The returned identity fields are not prefiltered:
     * the caller must match operation, complete target and request ID before mapping the
     * outcome into the application's journal and task action.
     */
    Optional<Receipt> lookup(UUID operation) {
        ensureOpen();
        Objects.requireNonNull(operation);
        return platform.lookup(operation).map(stored -> {
            var saved = stored.submission();
            return new Receipt(saved.operation(), saved.target(), saved.requestId(), stored.outcome());
        });
    }

    /** Attempts sent to the isolated platform by this caller, including dropped responses. */
    int submissions() {
        return submissions;
    }

    /** Browser document/network requests observed in this offline copy. */
    int requests() {
        if (!closed) networkRequests = copy.effects().requests();
        return networkRequests;
    }

    /** Package-private observation for the fixture tests; not part of a platform protocol. */
    int writes() {
        return copy.writes;
    }

    /** Package-private independent read of the actual controls, not a cached answer map. */
    Map<MoocRehearsal.Field, String> readback() throws InputFailure {
        ensureOpen();
        return copy.scan().values();
    }

    @Override public void close() {
        if (closed) return;
        try {
            networkRequests = copy.effects().requests();
        } finally {
            try {
                copy.close();
            } finally {
                closed = true;
            }
        }
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Closed");
    }

    private void verifyNoEffects() throws InputFailure {
        var effects = copy.effects();
        if (effects.requests() != 0 || effects.saves() != 0 || effects.submits() != 0) throw invalid();
    }

    private static QuizDraft observed(UUID request, QuizInput.Sheet sheet,
                                      Map<MoocRehearsal.Field, String> values) throws InputFailure {
        var fields = new LinkedHashSet<MoocRehearsal.Field>();
        for (var question : sheet.questions()) {
            if (question.choices().isEmpty()) {
                fields.add(new MoocRehearsal.Field(question.id(), ""));
            } else {
                for (var choice : question.choices()) {
                    fields.add(new MoocRehearsal.Field(question.id(), choice.id()));
                }
            }
        }
        if (!fields.equals(values.keySet())) throw invalid();

        var answers = new ArrayList<QuizDraft.Value>();
        for (var question : sheet.questions()) {
            if (question.choices().isEmpty()) {
                var text = values.get(new MoocRehearsal.Field(question.id(), ""));
                if (text == null) throw invalid();
                if (!text.isEmpty()) answers.add(new QuizDraft.Write(question.id(), text));
                else answers.add(new QuizDraft.Review(question.id()));
            } else {
                var selected = new ArrayList<String>();
                for (var choice : question.choices()) {
                    var value = values.get(new MoocRehearsal.Field(question.id(), choice.id()));
                    if (!"1".equals(value) && !"".equals(value)) throw invalid();
                    if ("1".equals(value)) selected.add(choice.id());
                }
                if (selected.isEmpty()) answers.add(new QuizDraft.Review(question.id()));
                else answers.add(new QuizDraft.Select(question.id(), selected));
            }
        }
        return new QuizDraft(request, sheet, answers);
    }

    private static void interrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    private static InputFailure invalid() {
        return new InputFailure(INVALID_DATA);
    }
}
