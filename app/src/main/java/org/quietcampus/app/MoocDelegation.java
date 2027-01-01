package org.quietcampus.app;

import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.core.ActionJournal;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.QuizExchange;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.StudyQuiz;
import org.quietcampus.desktop.StudyAssistant;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.mooc.SpocReceipt;
import org.quietcampus.storage.PrivateWorkspace;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

import static org.quietcampus.core.ActionJournal.Status.*;

/** Single-item LIVE queue. Never registers a live writer in the demonstration dispatcher. */
final class MoocDelegation {
    static final String SUBMIT = "mooc.quiz.submit";
    static final long MAX_MICRO_YUAN = 1_000_000;

    enum Result { MANUAL, LOGIN_REQUIRED, RECORDED, CHECK_PLATFORM, OWNER_CONFIRMED, COMPLETED, START_PAGE, PLEDGE, GRADE, PLEDGE_AND_GRADE }
    static final int RETAKE = -1;
    static final int RETAKE_RENEWAL = -2;
    record Decision(Result result, boolean newReport, String receipt, boolean observedSubmission, boolean retakeAvailable) {
        Decision(Result result, boolean newReport, String receipt, boolean observedSubmission) {
            this(result, newReport, receipt, observedSubmission, false);
        }
        Decision(Result result, boolean newReport) { this(result, newReport, "", false); }
        Decision(Result result, boolean newReport, String receipt) { this(result, newReport, receipt, false); }
        @Override public String toString() { return "Decision[" + result + "]"; }
    }
    record Permit(ItemKey item, long revision, Instant until, boolean thirdWeekAttempt, boolean ownerClick,
                  int generation, String spoc, boolean lookup, boolean ownerConfirm, boolean resumeDraft) {
        Permit(ItemKey item, long revision, Instant until, boolean thirdWeekAttempt, boolean ownerClick,
               int generation, String spoc, boolean lookup, boolean ownerConfirm) {
            this(item, revision, until, thirdWeekAttempt, ownerClick, generation, spoc, lookup, ownerConfirm, false);
        }
        Permit(ItemKey item, long revision, Instant until, boolean thirdWeekAttempt, boolean ownerClick,
               int generation, String spoc, boolean lookup) {
            this(item, revision, until, thirdWeekAttempt, ownerClick, generation, spoc, lookup, false);
        }
        Permit(ItemKey item, long revision, Instant until, boolean thirdWeekAttempt, boolean ownerClick, int generation) {
            this(item, revision, until, thirdWeekAttempt, ownerClick, generation, null, false, false);
        }
        static Permit spoc(RawItem selected, Instant until, String address, boolean lookup) {
            if (!paired(selected) || !org.quietcampus.mooc.SpocReceipt.validAddress(address))
                throw new IllegalArgumentException("Invalid linked list");
            return new Permit(selected.key(), selected.revision(), until, false, false, 0, address, lookup, false);
        }
        static Permit spocConfirm(RawItem selected, Instant until, String address) {
            if (!paired(selected) || !org.quietcampus.mooc.SpocReceipt.validAddress(address))
                throw new IllegalArgumentException("Invalid linked list");
            return new Permit(selected.key(), selected.revision(), until, false, false, 0, address, true, true);
        }
        Permit retake() {
            if (spoc == null || lookup || generation != 0) throw new IllegalStateException();
            return new Permit(item, revision, until, false, false, RETAKE, spoc, false);
        }
        boolean isRetake() { return spoc != null && generation <= RETAKE; }
        Permit supervised() {
            if (spoc == null || lookup || generation != 0) throw new IllegalStateException();
            return new Permit(item, revision, until, false, false, 1, spoc, false, false);
        }
        Permit(ItemKey item, long revision, Instant until) {
            this(item, revision, until, false, false, 0);
        }
        Permit(ItemKey item, long revision, Instant until, boolean thirdWeekAttempt, boolean ownerClick) {
            this(item, revision, until, thirdWeekAttempt, ownerClick, 0);
        }
        static Permit forThirdWeek(RawItem selected, Instant until) {
            if (!thirdWeek(selected)) throw new IllegalArgumentException("Wrong exercise");
            return new Permit(selected.key(), selected.revision(), until, true, false, 0);
        }
        /** Only after a fresh explicit authorization and when every prior record is NOT_SENT. */
        static Permit forThirdWeekRenewal(RawItem selected, Instant until, int generation) {
            if (!thirdWeek(selected) || generation <= 0) throw new IllegalArgumentException("Wrong exercise");
            return new Permit(selected.key(), selected.revision(), until, true, false, generation);
        }
        static Permit forOwnerClick(RawItem selected, Instant until) {
            if (!thirdWeek(selected)) throw new IllegalArgumentException("Wrong exercise");
            return new Permit(selected.key(), selected.revision(), until, true, true, 0);
        }
        @Override public String toString() { return "Permit[private]"; }
    }
    interface Session extends QuizDiscovery, ActionOutput, AutoCloseable {
        default Optional<Result> entryStop() { return Optional.empty(); }
        void begin(Runnable guard) throws InputFailure, InterruptedException;
        void stage(UUID operation, QuizDraft draft, Runnable guard) throws InputFailure, InterruptedException;
        default void solveAndStage(UUID operation, Runnable guard)
                throws InputFailure, InterruptedException, StudyAssistant.Failure {
            throw new IllegalStateException("Illustrated exercises unavailable");
        }
        default String receiptText() { return ""; }
        Outcome receipt(Request request) throws InterruptedException;
        @Override void close();
    }
    interface Open {
        Session open() throws InputFailure, InterruptedException;
    }
    interface Solver {
        String solve(QuizExchange exchange, long limit, Runnable guard)
                throws StudyAssistant.Failure, InterruptedException;
    }

    private final PrivateWorkspace db;
    private final Clock clock;
    private final ExerciseHostJournal history;
    private final Solver solver;
    private final BiConsumer<String,Integer> diagnostics;

    MoocDelegation(PrivateWorkspace db, Clock clock, Solver solver, BiConsumer<String,Integer> diagnostics) {
        this.db = db;
        this.clock = clock;
        this.history = new ExerciseHostJournal(db, clock, diagnostics);
        this.solver = solver;
        this.diagnostics = diagnostics;
    }

    // Existing no-score tools retain their original narrow scope and operation IDs.
    static boolean eligible(RawItem item) {
        return publicQuiz(item) && item.title().matches("第\\s*[二2２]\\s*周[\\s:：·、._-]*单元\\s*(?:测验|测试)");
    }

    static boolean paired(RawItem item) {
        return publicQuiz(item) && org.quietcampus.mooc.SpocReceipt.supportsTitle(item.title());
    }

    static boolean thirdWeek(RawItem item) {
        return publicQuiz(item) && item.title().matches("(?U)第\\s*[三3３]\\s*周[\\s:：·、._-]*单元\\s*(?:测验|测试)");
    }

    private static boolean publicQuiz(RawItem item) {
        return item.kind() == RawItem.Kind.QUIZ && item.key().source().equals(CourseConnectorHost.Slot.PUBLIC.source)
                && item.revision() > 0 && item.dueAt().isPresent();
    }

    private boolean current(RawItem item) {
        var source = item.key().source();
        return !PersonalHost.paused(db, source) && db.inbox().state(source).status() == SourceState.Status.CURRENT
                && db.inbox().items(source).contains(item);
    }

    private void check(Permit permit, RawItem item, BooleanSupplier active) {
        String stop = !active.getAsBoolean() ? "INACTIVE" : Thread.currentThread().isInterrupted() ? "INTERRUPTED"
                : !clock.instant().isBefore(permit.until()) ? "EXPIRED"
                : permit.spoc() != null && !permit.lookup() && !clock.instant().isBefore(item.dueAt().orElseThrow()) ? "DUE"
                : !permit.item().equals(item.key()) || permit.revision() != item.revision() ? "REVISION"
                : !current(item) ? "STALE" : null;
        if (stop != null) {
            diagnostics.accept("GUARD_" + stop, 1);
            throw new SecurityException("Exercise permission no longer valid");
        }
    }

    Optional<Result> previous(RawItem item) { return history.previous(item); }
    Optional<Result> previous(RawItem item, int generation) { return history.previous(item, generation); }
    boolean unstarted(RawItem item) { return history.unstarted(item); }
    boolean stoppedBeforeDispatch(RawItem item) { return history.stoppedBeforeDispatch(item); }
    String recoveryHint(RawItem item) { return history.recoveryHint(item); }
    boolean canResume(RawItem item) { return history.canResume(item); }
    Permit retakePermit(RawItem item, Permit grant) { return history.retakePermit(item, grant); }

    BiConsumer<Instant,Integer> checkpoint(RawItem item, Permit permit, BooleanSupplier active) {
        return (sent, total) -> {
            diagnostics.accept("CHECKPOINT_BEGIN", 1);
            check(permit, item, active);
            history.checkpoint(item, permit, sent, total);
            diagnostics.accept("CHECKPOINT_SAVED", 1);
        };
    }

    Decision observeReceipt(RawItem item, Permit permit, SpocReceipt.Record record, BooleanSupplier active) {
        check(permit, item, active);
        return history.observeReceipt(item, permit, record);
    }

    Decision ownerConfirm(RawItem item, Permit permit, SpocReceipt.Record record, BooleanSupplier active)
            throws InputFailure {
        check(permit, item, active);
        return history.ownerConfirm(item, permit, record);
    }

    Decision run(RawItem item, Permit permit, BooleanSupplier active, Open open) {
        var manual = new Decision(Result.MANUAL, false);
        if (permit == null || permit.lookup()) return manual;
        boolean graded = permit.spoc() != null;
        if (graded) {
            if (ExerciseClosure.find(db, item).isPresent())
                return new Decision(Result.OWNER_CONFIRMED, false);
            if (permit.generation() == 0) {
                var prior = previous(item);
                if (prior.isPresent()) return new Decision(prior.get(), false);
            }
            if (!paired(item) || permit.thirdWeekAttempt() || permit.ownerClick()
                    || !SpocReceipt.validAddress(permit.spoc())
                    || !permit.isRetake() && item.progress() == RawItem.Progress.DONE
                    || !clock.instant().isBefore(item.dueAt().orElseThrow())) return manual;
        } else if (!(permit.thirdWeekAttempt() ? thirdWeek(item) : eligible(item))
                || !clock.instant().isAfter(item.dueAt().orElseThrow())) return manual;
        var pending = history.operation(item, permit);
        var blocked = history.blocked(item, permit, pending);
        if (blocked.isPresent()) return new Decision(blocked.get(), false);
        Runnable guard = () -> check(permit, item, active);
        try {
            guard.run();
        } catch (SecurityException stale) {
            return manual;
        }
        var request = new ActionOutput.Request(pending.operationId(), item.key(), SUBMIT, Map.of());
        boolean reserved = false;
        boolean loginRequired = false;
        var status = NOT_SENT;
        String receipt = "";
        try (var session = open.open()) {
            if (!"mooc".equals(session.id()) || session.origin() != CampusPlugin.Origin.LIVE) {
                throw new SecurityException("Unexpected exercise provider");
            }
            // Opening list details is read-only. A status reader must never use up an attempt.
            if (!session.supportedActions().contains(SUBMIT)) {
                diagnostics.accept("DETAILS_ONLY", 1);
                return manual;
            }
            try (var catalog = new PluginCatalog(List.of(session))) {
                catalog.enable("mooc");
                guard.run();
                // Reserve once, before begin can click through, including after a delayed open.
                if (!history.reserve(item, permit, pending)) return new Decision(Result.CHECK_PLATFORM, false);
                reserved = true;
                diagnostics.accept("RESERVED", 1);
                history.mark(pending, permit, ExerciseHostJournal.Step.OPENING);
                try {
                    session.begin(guard);
                } finally {
                    session.entryStop().ifPresent(reason -> history.stopped(pending, permit, reason));
                }
                if (session.entryStop().isPresent()) throw new IllegalStateException("Not a question page");
                diagnostics.accept("ATTEMPT_STARTED", 1);
                guard.run();
                var target = QuizDiscovery.checked(session, item).orElseThrow();
                diagnostics.accept("TARGET_VERIFIED", 1);
                if (graded) {
                    history.mark(pending, permit, ExerciseHostJournal.Step.PAPER);
                    session.solveAndStage(pending.operationId(), guard);
                } else {
                    stageText(item, session, catalog, target, pending.operationId(), guard);
                }
                guard.run();
                history.mark(pending, permit, ExerciseHostJournal.Step.FILLING);
                diagnostics.accept("EXECUTE_BEGIN", 1);
                status = UNKNOWN;
                var acknowledgement = session.execute(request);
                diagnostics.accept("EXECUTE_" + acknowledgement.name(), 1);
                if (acknowledgement == ActionOutput.Outcome.REJECTED) {
                    status = REJECTED;
                } else {
                    guard.run();
                    diagnostics.accept("RECEIPT_BEGIN", 1);
                    status = verified(session.receipt(request));
                    diagnostics.accept("RECEIPT_" + status.name(), 1);
                    if (status == CONFIRMED) receipt = session.receiptText();
                }
            }
        } catch (InterruptedException interrupted) {
            diagnostics.accept("INTERRUPTED", 1);
            // Finish the interrupted retake before shutdown closes the encrypted workspace.
            // Never convert a pending operation discovered on restart into a reusable claim.
            Thread.interrupted();
            try {
                if (reserved && permit.isRetake() && !permit.resumeDraft()) {
                    // Before execute no selection has been attempted. Once execute starts,
                    // only a later independent receipt may resolve an unknown dispatch.
                    history.finish(item, permit, pending, status, "");
                }
                return reserved ? new Decision(Result.CHECK_PLATFORM, false) : manual;
            } finally {
                Thread.currentThread().interrupt();
            }
        } catch (StudyAssistant.Failure failure) {
            diagnostics.accept("MODEL_STOP_" + failure.reason().name(), 1);
        } catch (InputFailure failure) {
            diagnostics.accept("INPUT_" + failure.reason().name(), 1);
            if (failure.reason() == InputFailure.Reason.LOGIN_REQUIRED) {
                loginRequired = true;
                diagnostics.accept("LOGIN_REQUIRED_STOP", 1);
            }
            diagnostics.accept(reserved ? "EXERCISE_STOP" : "DETAIL_STOP", 1);
        } catch (RuntimeException | LinkageError failure) {
            diagnostics.accept(failure instanceof SecurityException ? "SECURITY_STOP" : "RUNTIME_STOP", 1);
            diagnostics.accept(reserved ? "EXERCISE_STOP" : "DETAIL_STOP", 1);
        }
        if (!reserved) return loginRequired ? new Decision(Result.LOGIN_REQUIRED, false) : manual;
        return history.finish(item, permit, pending, status, receipt);
    }

    private void stageText(RawItem item, Session session, PluginCatalog catalog, QuizDiscovery.Target target,
                           UUID operation, Runnable guard)
            throws InputFailure, InterruptedException, StudyAssistant.Failure {
        var original = catalog.readQuiz(target, CampusPlugin.Origin.LIVE);
        diagnostics.accept("QUESTIONS", original.questions().size());
        for (var q : original.questions()) {
            if (q.kind() == StudyQuiz.Kind.FILL || q.kind() == StudyQuiz.Kind.OPEN
                    || !plain(q.prompt()) || !q.options().stream().allMatch(MoocDelegation::plain)) {
                throw new IllegalStateException("Unsupported question");
            }
        }
        if (original.questions().isEmpty()) throw new IllegalStateException("Empty sheet");
        diagnostics.accept("PLAIN_QUESTIONS", original.questions().size());
        var exchange = new QuizExchange(original, UUID.randomUUID());
        guard.run();
        var answer = solver.solve(exchange, MAX_MICRO_YUAN, guard);
        diagnostics.accept("MODEL_RETURNED", 1);
        guard.run();
        if (!target.equals(QuizDiscovery.checked(session, item).orElseThrow())) {
            throw new IllegalStateException("Attempt changed");
        }
        var draft = exchange.draft(answer, catalog.readQuiz(target, CampusPlugin.Origin.LIVE));
        if (draft.values().size() != original.questions().size()
                || draft.values().stream().anyMatch(v -> !(v instanceof QuizDraft.Select))
                || !session.supportedActions().contains(SUBMIT)) {
            throw new IllegalStateException("Cannot submit a partial or unsupported sheet");
        }
        diagnostics.accept("VALIDATED", draft.values().size());
        guard.run();
        session.stage(operation, draft, guard);
    }

    private static boolean plain(String text) {
        return !text.matches("(?is).*(?:<\\s*[/a-z!]|!\\[|\\[(?:图片|插图|公式缺失)|图片缺失|见下图|如图所示|"
                + "(?:https?|data|file)://|\\bwww\\.|[0-9]{10,}).*");
    }

    private static ActionJournal.Status verified(ActionOutput.Outcome receipt) {
        if (receipt == ActionOutput.Outcome.CONFIRMED) return CONFIRMED;
        if (receipt == ActionOutput.Outcome.REJECTED) return REJECTED;
        return UNKNOWN;
    }

    // Separate read-only route. Never re-enters begin, solver, stage or execute.
    Decision reconcile(RawItem item, Open open) throws InputFailure, InterruptedException {
        if ((!eligible(item) && !thirdWeek(item)) || !current(item)) return new Decision(Result.MANUAL, false);
        var candidate = history.pendingReceipt(item);
        if (!candidate.pending()) {
            return new Decision(history.previous(item).orElseThrow(), false);
        }
        try (var session = open.open()) {
            if (!session.id().equals("mooc") || session.origin() != CampusPlugin.Origin.LIVE) {
                throw new SecurityException("Wrong provider");
            }
            var status = verified(session.receipt(new ActionOutput.Request(candidate.saved().operationId(), item.key(),
                    SUBMIT, Map.of())));
            return history.recordReceipt(candidate, status);
        }
    }
}
