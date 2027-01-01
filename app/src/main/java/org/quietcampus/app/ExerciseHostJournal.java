package org.quietcampus.app;

import org.quietcampus.api.InputFailure;
import org.quietcampus.core.ActionJournal;
import org.quietcampus.domain.RawItem;
import org.quietcampus.mooc.SpocReceipt;
import org.quietcampus.storage.PrivateActionJournal;
import org.quietcampus.storage.PrivateWorkspace;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

import static org.quietcampus.app.MoocDelegation.*;
import static org.quietcampus.core.ActionJournal.Status.*;

/** Durable identity, reservation and receipt transitions. No browser, model or UI calls. */
final class ExerciseHostJournal {
    private final PrivateWorkspace db;
    private final Clock clock;
    private final PrivateActionJournal journal;
    private final BiConsumer<String,Integer> diagnostics;

    ExerciseHostJournal(PrivateWorkspace db, Clock clock, BiConsumer<String,Integer> diagnostics) {
        this.db = db;
        this.clock = clock;
        this.journal = new PrivateActionJournal(db);
        this.diagnostics = diagnostics;
    }

    private static UUID id(String label, RawItem item) {
        return UUID.nameUUIDFromBytes(("live.mooc.v1/" + label + "/" + DelegationStore.key(item.key()))
                .getBytes(StandardCharsets.UTF_8));
    }

    private static ActionJournal.Entry entry(RawItem item) {
        return entry(item, 0);
    }

    private static ActionJournal.Entry entry(RawItem item, int generation) {
        if (generation <= RETAKE) {
            String name = switch (generation) {
                case RETAKE -> "operation/retake/2";
                case RETAKE_RENEWAL -> "operation/retake/2/renew";
                default -> "operation/retake/2/renew/" + generation;
            };
            return new ActionJournal.Entry(id(name, item),
                    id("effect/retake/2", item),
                    id(SUBMIT + "/retake/2/" + item.revision(), item), PENDING);
        }
        String operation = generation == 0 ? "operation" : "operation/" + generation;
        return new ActionJournal.Entry(id(operation, item), id("effect", item),
                id(SUBMIT + "/" + item.revision(), item), PENDING);
    }

    private static ActionJournal.Entry ownerEntry(RawItem item) {
        return new ActionJournal.Entry(id("owner-operation", item), id("owner-effect", item),
                id(SUBMIT + "/owner/" + item.revision(), item), PENDING);
    }

    // Each explicit authorization gets a new operation. All share one submission effect.
    private int nextRetake(RawItem item) {
        int next = RETAKE;
        while (journal.find(entry(item, next).operationId()).isPresent()) next = Math.decrementExact(next);
        return next;
    }

    private ActionJournal.Entry latest(RawItem item) {
        if (paired(item)) {
            int next = nextRetake(item);
            if (next < RETAKE) return entry(item, next + 1);
        }
        if (thirdWeek(item) && journal.find(ownerEntry(item).operationId()).isPresent()) return ownerEntry(item);
        if (paired(item) && journal.find(entry(item, 1).operationId()).isPresent()) return entry(item, 1);
        return entry(item);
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
        var result = journal.find(expected.operationId()).map(saved -> outcome(saved, expected));
        if (result.isEmpty() && (db.metadata(checkpointKey(item)).isPresent()
                || db.metadata(checkpointKey(item, true)).isPresent())) return Optional.of(Result.CHECK_PLATFORM);
        return result;
    }

    boolean unstarted(RawItem item) {
        return previous(item).isEmpty();
    }

    boolean stoppedBeforeDispatch(RawItem item) {
        var operation = latest(item);
        return db.metadata(stopKey(operation)).filter("FILLING"::equals).isPresent()
                && db.metadata(checkpointKey(item, isRetakeEntry(item, operation))).isEmpty();
    }

    // These are local milestones only. Neither a selected answer nor a click proves acceptance.
    String recoveryHint(RawItem item) {
        var operation = latest(item);
        if (db.metadata(checkpointKey(item, isRetakeEntry(item, operation))).isPresent())
            return "已到交卷前的检查点，是否受理待查。请核对 SPOC 逐次成绩。";
        return switch (db.metadata(stopKey(operation)).orElse("")) {
            case "OPENING" -> "已登记本次操作，尚未确认到达题面。请在官网核对尝试次数。";
            case "PAPER" -> "已到达题面，未进入回填。请在官网核对测验进度。";
            case "FILLING" -> "请在官网核对自动保存的草稿，程序不会重填。";
            default -> "";
        };
    }

    Optional<Result> previous(RawItem item, int generation) {
        var expected = generation == 0 ? latest(item) : entry(item, generation);
        return journal.find(expected.operationId()).map(saved -> outcome(saved, expected));
    }

    // A new user grant can resume an introduction once. Keep the original journal entry.
    boolean canResume(RawItem item) {
        if (journal.find(entry(item, RETAKE).operationId()).isPresent()) return false;
        if (!paired(item) || db.metadata(checkpointKey(item)).isPresent()
                || thirdWeek(item) && journal.find(ownerEntry(item).operationId()).isPresent()
                || journal.find(entry(item, 1).operationId()).isPresent()) return false;
        var original = entry(item);
        return journal.find(original.operationId()).filter(saved -> saved.status() == NOT_SENT)
                .map(saved -> switch (outcome(saved, original)) {
                    case PLEDGE, PLEDGE_AND_GRADE, START_PAGE, GRADE -> true;
                    default -> false;
                }).orElse(false);
    }

    private static boolean isRetakeEntry(RawItem item, ActionJournal.Entry value) {
        return value.effectKey().equals(entry(item, RETAKE).effectKey());
    }

    // A verified first platform submission can follow an intro which this host never dispatched.
    // The caller still needs a fresh second-attempt permit and a live 1/2 check.
    private boolean initialRetakeAllowed(RawItem item) {
        return unstarted(item) || canResume(item) && db.metadata(checkpointKey(item, true)).isEmpty();
    }

    // A fresh user grant after a verified stop before filling retains the original operation.
    private boolean renewableRetake(RawItem item) {
        var original = latest(item);
        if (!isRetakeEntry(item, original) || db.metadata(checkpointKey(item, true)).isPresent()) return false;
        return journal.find(original.operationId()).filter(saved -> saved.status() == NOT_SENT
                && original.binding().equals(saved.binding()) && original.effectKey().equals(saved.effectKey()))
                .filter(saved -> switch (db.metadata(stopKey(saved)).orElse("")) {
                    case "PAPER", "PLEDGE", "PLEDGE_AND_GRADE", "START_PAGE" -> true;
                    default -> false;
                }).isPresent();
    }

    // A draft may have been autosaved, but the dispatch checkpoint must never have been reached.
    // Keep the same operation and effect. A separate one-use claim survives crashes and restarts.
    private static String resumeKey(ActionJournal.Entry original) {
        return "mooc.continue." + original.operationId();
    }

    private boolean resumableDraft(RawItem item, ActionJournal.Entry original) {
        return isRetakeEntry(item, original) && original.equals(latest(item))
                && journal.find(original.operationId()).filter(original.transition(UNKNOWN)::equals).isPresent()
                && stoppedBeforeDispatch(item) && db.metadata(resumeKey(original)).isEmpty();
    }

    Permit retakePermit(RawItem item, Permit grant) {
        var first = grant.retake();
        if (resumableDraft(item, latest(item)))
            return new Permit(first.item(), first.revision(), first.until(), false, false, nextRetake(item) + 1,
                    first.spoc(), false, false, true);
        return renewableRetake(item)
                ? new Permit(first.item(), first.revision(), first.until(), false, false, nextRetake(item), first.spoc(), false)
                : first;
    }

    private static String checkpointKey(RawItem item) {
        return checkpointKey(item, false);
    }

    private static String checkpointKey(RawItem item, boolean retake) {
        return "mooc.sent." + entry(item, retake ? RETAKE : 0).operationId();
    }

    private static String addressTag(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)).toString();
    }

    ActionJournal.Entry operation(RawItem item, Permit permit) {
        return permit.ownerClick() ? ownerEntry(item) : entry(item, permit.generation());
    }

    Optional<Result> existing(ActionJournal.Entry expected) {
        return journal.find(expected.operationId()).map(value -> outcome(value, expected));
    }

    // Eligibility is read-only. Reservation still happens after the page identity check.
    Optional<Result> blocked(RawItem item, Permit permit, ActionJournal.Entry operation) {
        if (permit.resumeDraft()) {
            return permit.isRetake() && resumableDraft(item, operation)
                    ? Optional.empty() : Optional.of(Result.CHECK_PLATFORM);
        }
        if (permit.isRetake()) {
            var previous = previous(item);
            if (permit.generation() <= RETAKE_RENEWAL) {
                if (!renewableRetake(item) || permit.generation() != nextRetake(item))
                    return previous.or(() -> Optional.of(Result.MANUAL));
            } else if (previous.isPresent() && !initialRetakeAllowed(item)) return previous;
        } else if (permit.spoc() != null && permit.generation() != 0) {
            if (permit.generation() != 1 || !canResume(item)) return Optional.of(Result.CHECK_PLATFORM);
        } else if (permit.generation() < 0 || permit.generation() > 0
                && (!permit.thirdWeekAttempt() || permit.ownerClick())) return Optional.of(Result.MANUAL);
        if (permit.thirdWeekAttempt() && permit.generation() > 0) {
            for (int prior = 0; prior < permit.generation(); prior++) {
                if (journal.find(entry(item, prior).operationId()).filter(ActionJournal.Entry::blocksDispatch).isPresent())
                    return Optional.of(Result.CHECK_PLATFORM);
            }
            if (journal.find(ownerEntry(item).operationId()).filter(ActionJournal.Entry::blocksDispatch).isPresent())
                return Optional.of(Result.CHECK_PLATFORM);
        }
        if (permit.ownerClick()) {
            var original = entry(item);
            if (!permit.thirdWeekAttempt() || journal.find(original.operationId()).filter(saved ->
                    saved.status() == NOT_SENT && outcome(saved, original) == Result.MANUAL).isEmpty())
                return Optional.of(Result.MANUAL);
        }
        return existing(operation);
    }

    boolean reserve(RawItem item, Permit permit, ActionJournal.Entry pending) {
        if (!permit.resumeDraft()) return journal.reserve(pending);
        var key = resumeKey(pending);
        var snapshot = db.metadataBatch(Set.of(key));
        if (snapshot.values().containsKey(key) || !resumableDraft(item, pending)) return false;
        db.updateMetadata(snapshot.version(), Map.of(key, "CLAIMED"), Set.of());
        diagnostics.accept("DRAFT_CLAIMED", 1);
        return true;
    }

    enum Step { OPENING, PAPER, FILLING }

    void mark(ActionJournal.Entry pending, Permit permit, Step step) {
        if (permit.spoc() != null && !permit.resumeDraft()) db.putMetadata(stopKey(pending), step.name());
    }

    void stopped(ActionJournal.Entry pending, Permit permit, Result reason) {
        if (!permit.resumeDraft()) db.putMetadata(stopKey(pending), reason.name());
    }

    // Only the timestamp, attempt limit and address tag are persisted.
    void checkpoint(RawItem item, Permit permit, Instant sent, int total) {
        var pending = entry(item, permit.generation());
        var expected = permit.resumeDraft() ? pending.transition(UNKNOWN) : pending;
        if (permit.resumeDraft() && db.metadata(resumeKey(pending)).isEmpty()
                || journal.find(pending.operationId()).filter(expected::equals).isEmpty()
                || db.metadata(checkpointKey(item, permit.isRetake())).isPresent()) throw new IllegalStateException();
        db.putMetadata(checkpointKey(item, permit.isRetake()), sent + "|" + total + "|" + addressTag(permit.spoc()));
    }

    Decision finish(RawItem item, Permit permit, ActionJournal.Entry pending, ActionJournal.Status status,
                    String receipt) {
        if (permit.resumeDraft() && (status != CONFIRMED || db.metadata(checkpointKey(item, true)).isEmpty()))
            return new Decision(Result.CHECK_PLATFORM, false);
        diagnostics.accept("JOURNAL_BEGIN", 1);
        var saved = journal.transition(permit.resumeDraft() ? pending.transition(UNKNOWN) : pending, status);
        diagnostics.accept("JOURNAL_" + saved.status().name(), 1);
        return new Decision(outcome(saved, pending), saved.status() == CONFIRMED, receipt);
    }

    Decision observeReceipt(RawItem item, Permit permit, SpocReceipt.Record record) {
        if (!permit.lookup() || !paired(item)) throw new IllegalArgumentException();
        if (ExerciseClosure.find(db, item).isPresent())
            return new Decision(Result.OWNER_CONFIRMED, false, record.display(), record.used() > 0);
        var expected = latest(item);
        var saved = journal.find(expected.operationId());
        var state = saved.map(value -> outcome(value, expected)).orElse(Result.MANUAL);
        boolean report = false;
        if (state == Result.CHECK_PLATFORM && saved.isPresent()
                && awaitingReceipt(expected, saved.get())) {
            boolean retake = isRetakeEntry(item, expected);
            var stamp = db.metadata(checkpointKey(item, retake)).orElse("").split("[|]");
            if (stamp.length == 3 && stamp[2].equals(addressTag(permit.spoc()))
                    && record.confirms(retake ? 1 : 0, Integer.parseInt(stamp[1]), Instant.parse(stamp[0]), clock.instant())) {
                state = outcome(journal.transition(saved.get(), CONFIRMED), expected);
                report = state == Result.COMPLETED;
            }
        }
        if (state != Result.COMPLETED && state != Result.CHECK_PLATFORM && record.used() > 0)
            state = Result.RECORDED;
        // Only import a first attempt verified on the platform. Never turn a pending dispatch into a retake.
        boolean available = (state == Result.RECORDED && (initialRetakeAllowed(item) || renewableRetake(item))
                || state == Result.CHECK_PLATFORM && resumableDraft(item, expected))
                && record.used() == 1 && record.total() == 2 && item.progress() != RawItem.Progress.DONE
                && item.dueAt().filter(clock.instant()::isBefore).isPresent();
        boolean observed = record.used() > 0 && (!isRetakeEntry(item, expected) || record.used() >= 2);
        return new Decision(state, report, record.display(), observed, available);
    }

    Decision ownerConfirm(RawItem item, Permit permit, SpocReceipt.Record record) throws InputFailure {
        if (!permit.ownerConfirm() || !permit.lookup() || !paired(item) || record == null
                || record.used() <= 0 || record.total() <= 0 || record.used() > record.total())
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        if (ExerciseClosure.find(db, item).isPresent())
            return new Decision(Result.OWNER_CONFIRMED, false, record.display(), true);
        var prior = previous(item);
        if (prior.isEmpty() || prior.get() != Result.CHECK_PLATFORM)
            return new Decision(prior.orElse(Result.MANUAL), false, record.display(), true);
        if (isRetakeEntry(item, latest(item)) && record.used() < 2)
            return new Decision(Result.CHECK_PLATFORM, false, record.display(), false);
        ExerciseClosure.confirm(db, clock, item, record.used(), record.total());
        return new Decision(Result.OWNER_CONFIRMED, false, record.display(), true);
    }

    record ReceiptCandidate(ActionJournal.Entry expected, ActionJournal.Entry saved) {
        boolean pending() { return awaitingReceipt(expected, saved); }
    }

    ReceiptCandidate pendingReceipt(RawItem item) {
        var expected = latest(item);
        return new ReceiptCandidate(expected, journal.find(expected.operationId()).orElseThrow());
    }

    private static boolean awaitingReceipt(ActionJournal.Entry expected, ActionJournal.Entry saved) {
        return expected.operationId().equals(saved.operationId()) && expected.binding().equals(saved.binding())
                && expected.effectKey().equals(saved.effectKey()) && (saved.status() == PENDING || saved.status() == UNKNOWN);
    }

    Decision recordReceipt(ReceiptCandidate candidate, ActionJournal.Status status) {
        if (status == UNKNOWN) return new Decision(Result.CHECK_PLATFORM, false);
        var result = journal.transition(candidate.saved(), status);
        return new Decision(outcome(result, candidate.expected()), status == CONFIRMED);
    }
}
