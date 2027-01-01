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
import org.quietcampus.storage.PrivateActionJournal;
import org.quietcampus.storage.PrivateWorkspace;

import java.nio.charset.StandardCharsets;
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
    record Decision(Result result, boolean newReport, String receipt, boolean observedSubmission) {
        Decision(Result result, boolean newReport) { this(result, newReport, "", false); }
        Decision(Result result, boolean newReport, String receipt) { this(result, newReport, receipt, false); }
        @Override public String toString() { return "Decision[" + result + "]"; }
    }
    record Permit(ItemKey item, long revision, Instant until, boolean thirdWeekAttempt, boolean ownerClick,
                  int generation, String spoc, boolean lookup, boolean ownerConfirm) {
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
    private final PrivateActionJournal journal;
    private final Solver solver;
    private final BiConsumer<String,Integer> diagnostics;

    MoocDelegation(PrivateWorkspace db, Clock clock, Solver solver, BiConsumer<String,Integer> diagnostics) {
        this.db = db;
        this.clock = clock;
        this.journal = new PrivateActionJournal(db);
        this.solver = solver;
        this.diagnostics = diagnostics;
    }

    // Scope of the pilot. The adapter must independently verify owner, offering, item and no-score status.
    static boolean eligible(RawItem item) {
        return publicQuiz(item) && item.title().matches("第\\s*[二2２]\\s*周[\\s:：·、._-]*单元\\s*(?:测验|测试)");
    }

    static boolean paired(RawItem item) {
        return publicQuiz(item) && item.title().matches(
                "(?U)第\\s*(?:[五六七八九十]|十[一二三四五六七八九]|[5-9５-９]|1[0-9])\\s*周[\\s:：·、._-]*单元\\s*(?:测验|测试)");
    }

    static boolean thirdWeek(RawItem item) {
        return publicQuiz(item) && item.title().matches("(?U)第\\s*[三3３]\\s*周[\\s:：·、._-]*单元\\s*(?:测验|测试)");
    }

    private static boolean publicQuiz(RawItem item) {
        return item.kind() == RawItem.Kind.QUIZ && item.key().source().equals(CourseConnectorHost.Slot.PUBLIC.source)
                && item.revision() > 0 && item.dueAt().isPresent();
    }

    private static UUID id(String label, RawItem item) {
        return UUID.nameUUIDFromBytes(("live.mooc.v1/" + label + "/" + DelegationStore.key(item.key()))
                .getBytes(StandardCharsets.UTF_8));
    }

    private static ActionJournal.Entry entry(RawItem item) {
        return entry(item, 0);
    }

    private static ActionJournal.Entry entry(RawItem item, int generation) {
        String operation = generation == 0 ? "operation" : "operation/" + generation;
        return new ActionJournal.Entry(id(operation, item), id("effect", item),
                id(SUBMIT + "/" + item.revision(), item), PENDING);
    }

    private static ActionJournal.Entry ownerEntry(RawItem item) {
        return new ActionJournal.Entry(id("owner-operation", item), id("owner-effect", item),
                id(SUBMIT + "/owner/" + item.revision(), item), PENDING);
    }

    private ActionJournal.Entry latest(RawItem item) {
        if (paired(item) && journal.find(entry(item, 1).operationId()).isPresent()) return entry(item, 1);
        if (thirdWeek(item) && journal.find(ownerEntry(item).operationId()).isPresent()) return ownerEntry(item);
        return entry(item);
    }

    private boolean current(RawItem item) {
        var source = item.key().source();
        return !PersonalHost.paused(db, source) && db.inbox().state(source).status() == SourceState.Status.CURRENT
                && db.inbox().items(source).contains(item);
    }

    private void check(Permit permit, RawItem item, BooleanSupplier active) {
        if (!active.getAsBoolean() || Thread.currentThread().isInterrupted() || !clock.instant().isBefore(permit.until())
                || permit.spoc() != null && !permit.lookup() && !clock.instant().isBefore(item.dueAt().orElseThrow())
                || !permit.item().equals(item.key()) || permit.revision() != item.revision() || !current(item)) {
            throw new SecurityException("Exercise permission no longer valid");
        }
    }

    private static String stopKey(ActionJournal.Entry entry) {
        return "mooc.entry." + entry.operationId();
    }

    private Result outcome(ActionJournal.Entry saved, ActionJournal.Entry expected) {
        if (!saved.binding().equals(expected.binding()) || !saved.effectKey().equals(expected.effectKey())) {
            return Result.CHECK_PLATFORM;
        }
        return switch (saved.status()) {
            case PENDING, UNKNOWN -> Result.CHECK_PLATFORM;
            case REJECTED -> Result.MANUAL;
            case NOT_SENT -> switch (db.metadata(stopKey(saved)).orElse("")) {
                case "START_PAGE" -> Result.START_PAGE;
                case "PLEDGE" -> Result.PLEDGE;
                case "GRADE" -> Result.GRADE;
                case "PLEDGE_AND_GRADE" -> Result.PLEDGE_AND_GRADE;
                default -> Result.MANUAL;
            };
            case CONFIRMED -> Result.COMPLETED;
        };
    }

    Optional<Result> previous(RawItem item) {
        var expected = latest(item);
        return journal.find(expected.operationId()).map(saved -> outcome(saved, expected));
    }

    boolean unstarted(RawItem item) {
        return previous(item).isEmpty() && db.metadata(checkpointKey(item)).isEmpty();
    }

    Optional<Result> previous(RawItem item, int generation) {
        var expected = generation == 0 ? latest(item) : entry(item, generation);
        return journal.find(expected.operationId()).map(saved -> outcome(saved, expected));
    }

    // A new user grant can resume an introduction once. Keep the original journal entry.
    boolean canResume(RawItem item) {
        if (!paired(item) || db.metadata(checkpointKey(item)).isPresent()
                || journal.find(entry(item, 1).operationId()).isPresent()) return false;
        var original = entry(item);
        return journal.find(original.operationId()).filter(saved -> saved.status() == NOT_SENT)
                .map(saved -> switch (outcome(saved, original)) {
                    case PLEDGE, PLEDGE_AND_GRADE, START_PAGE, GRADE -> true;
                    default -> false;
                }).orElse(false);
    }

    private static String checkpointKey(RawItem item) {
        return "mooc.sent." + entry(item).operationId();
    }

    private static String addressTag(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)).toString();
    }

    // Written before the only submission click. Store no URL, question, answer or account label.
    BiConsumer<Instant,Integer> checkpoint(RawItem item, Permit permit, BooleanSupplier active) {
        return (sent, total) -> {
            check(permit, item, active);
            var pending = entry(item, permit.generation());
            if (journal.find(pending.operationId()).filter(pending::equals).isEmpty()
                    || db.metadata(checkpointKey(item)).isPresent()) throw new IllegalStateException();
            db.putMetadata(checkpointKey(item), sent + "|" + total + "|" + addressTag(permit.spoc()));
        };
    }

    Decision observeReceipt(RawItem item, Permit permit, org.quietcampus.mooc.SpocReceipt.Record record,
                            BooleanSupplier active) {
        check(permit, item, active);
        if (!permit.lookup() || !paired(item)) throw new IllegalArgumentException();
        if (ExerciseClosure.find(db, item).isPresent())
            return new Decision(Result.OWNER_CONFIRMED, false, record.display(), record.used() > 0);
        var expected = latest(item);
        var saved = journal.find(expected.operationId());
        var state = saved.map(value -> outcome(value, expected)).orElse(Result.MANUAL);
        boolean report = false;
        if (state == Result.CHECK_PLATFORM && saved.isPresent()
                && saved.get().binding().equals(expected.binding()) && saved.get().effectKey().equals(expected.effectKey())
                && (saved.get().status() == UNKNOWN || saved.get().status() == PENDING)) {
            var stamp = db.metadata(checkpointKey(item)).orElse("").split("[|]");
            if (stamp.length == 3 && stamp[2].equals(addressTag(permit.spoc()))
                    && record.confirms(Integer.parseInt(stamp[1]), Instant.parse(stamp[0]), clock.instant())) {
                state = outcome(journal.transition(saved.get(), CONFIRMED), expected);
                report = state == Result.COMPLETED;
            }
        }
        if (state != Result.COMPLETED && state != Result.CHECK_PLATFORM && record.used() > 0)
            state = Result.RECORDED;
        return new Decision(state, report, record.display(), record.used() > 0);
    }

    Decision ownerConfirm(RawItem item, Permit permit, org.quietcampus.mooc.SpocReceipt.Record record,
                          BooleanSupplier active) throws InputFailure {
        check(permit, item, active);
        if (!permit.ownerConfirm() || !permit.lookup() || !paired(item) || record == null
                || record.used() <= 0 || record.total() <= 0 || record.used() > record.total())
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        if (ExerciseClosure.find(db, item).isPresent())
            return new Decision(Result.OWNER_CONFIRMED, false, record.display(), true);
        var prior = previous(item);
        if (prior.isEmpty() || prior.get() != Result.CHECK_PLATFORM)
            return new Decision(prior.orElse(Result.MANUAL), false, record.display(), true);
        ExerciseClosure.confirm(db, clock, item, record.used(), record.total());
        return new Decision(Result.OWNER_CONFIRMED, false, record.display(), true);
    }

    Decision run(RawItem item, Permit permit, BooleanSupplier active, Open open) {
        var manual = new Decision(Result.MANUAL, false);
        if (permit == null || permit.lookup()) return manual;
        boolean graded = permit.spoc() != null;
        if (graded) {
            if (ExerciseClosure.find(db, item).isPresent())
                return new Decision(Result.OWNER_CONFIRMED, false);
            if (db.metadata(checkpointKey(item)).isPresent() && previous(item).isEmpty())
                return new Decision(Result.CHECK_PLATFORM, false);
            if (!paired(item) || permit.thirdWeekAttempt() || permit.ownerClick()
                    || !org.quietcampus.mooc.SpocReceipt.validAddress(permit.spoc())
                    || item.progress() == RawItem.Progress.DONE
                    || !clock.instant().isBefore(item.dueAt().orElseThrow())) return manual;
        } else if (!(permit.thirdWeekAttempt() ? thirdWeek(item) : eligible(item))
                || !clock.instant().isAfter(item.dueAt().orElseThrow())) return manual;
        if (graded && permit.generation() != 0) {
            if (permit.generation() != 1 || !canResume(item)) return new Decision(Result.CHECK_PLATFORM, false);
        } else if (permit.generation() < 0 || permit.generation() > 0
                && (!permit.thirdWeekAttempt() || permit.ownerClick())) return manual;
        if (permit.thirdWeekAttempt() && permit.generation() > 0) {
            for (int prior = 0; prior < permit.generation(); prior++) {
                var saved = journal.find(entry(item, prior).operationId());
                if (saved.isPresent() && saved.get().blocksDispatch())
                    return new Decision(Result.CHECK_PLATFORM, false);
            }
            var owner = journal.find(ownerEntry(item).operationId());
            if (owner.isPresent() && owner.get().blocksDispatch())
                return new Decision(Result.CHECK_PLATFORM, false);
        }
        if (permit.ownerClick()) {
            if (!permit.thirdWeekAttempt()) return manual;
            var original = entry(item);
            var prior = journal.find(original.operationId());
            if (prior.isEmpty() || prior.get().status() != NOT_SENT
                    || outcome(prior.get(), original) != Result.MANUAL) return manual;
        }
        var pending = permit.ownerClick() ? ownerEntry(item) : entry(item, permit.generation());
        var existing = journal.find(pending.operationId());
        if (existing.isPresent()) return new Decision(outcome(existing.get(), pending), false);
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
                if (!journal.reserve(pending)) return new Decision(Result.CHECK_PLATFORM, false);
                reserved = true;
                try {
                    session.begin(guard);
                } finally {
                    session.entryStop().ifPresent(reason -> db.putMetadata(stopKey(pending), reason.name()));
                }
                if (session.entryStop().isPresent()) throw new IllegalStateException("Not a question page");
                diagnostics.accept("ATTEMPT_STARTED", 1);
                guard.run();
                var target = QuizDiscovery.checked(session, item).orElseThrow();
                diagnostics.accept("TARGET_VERIFIED", 1);
                if (graded) {
                    session.solveAndStage(pending.operationId(), guard);
                } else {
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
                    session.stage(pending.operationId(), draft, guard);
                }
                guard.run();
                status = UNKNOWN;
                var acknowledgement = session.execute(request);
                if (acknowledgement == ActionOutput.Outcome.REJECTED) {
                    status = REJECTED;
                } else {
                    guard.run();
                    status = verified(session.receipt(request));
                    if (status == CONFIRMED) receipt = session.receiptText();
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return reserved ? new Decision(Result.CHECK_PLATFORM, false) : manual;
        } catch (StudyAssistant.Failure failure) {
            diagnostics.accept("MODEL_STOP_" + failure.reason().name(), 1);
        } catch (InputFailure failure) {
            if (failure.reason() == InputFailure.Reason.LOGIN_REQUIRED) {
                loginRequired = true;
                diagnostics.accept("LOGIN_REQUIRED_STOP", 1);
            }
            diagnostics.accept(reserved ? "EXERCISE_STOP" : "DETAIL_STOP", 1);
        } catch (RuntimeException | LinkageError failure) {
            diagnostics.accept(reserved ? "EXERCISE_STOP" : "DETAIL_STOP", 1);
        }
        if (!reserved) return loginRequired ? new Decision(Result.LOGIN_REQUIRED, false) : manual;
        var saved = journal.transition(pending, status);
        return new Decision(outcome(saved, pending), saved.status() == CONFIRMED, receipt);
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
        var expected = latest(item);
        var saved = journal.find(expected.operationId()).orElseThrow();
        if (!saved.binding().equals(expected.binding()) || !saved.effectKey().equals(expected.effectKey())
                || saved.status() != PENDING && saved.status() != UNKNOWN) {
            return new Decision(outcome(saved, expected), false);
        }
        try (var session = open.open()) {
            if (!session.id().equals("mooc") || session.origin() != CampusPlugin.Origin.LIVE) {
                throw new SecurityException("Wrong provider");
            }
            var status = verified(session.receipt(new ActionOutput.Request(saved.operationId(), item.key(),
                    SUBMIT, Map.of())));
            if (status == UNKNOWN) return new Decision(Result.CHECK_PLATFORM, false);
            var result = journal.transition(saved, status);
            return new Decision(outcome(result, expected), status == CONFIRMED);
        }
    }
}
