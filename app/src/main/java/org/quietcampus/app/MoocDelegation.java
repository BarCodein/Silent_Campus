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
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

import static org.quietcampus.core.ActionJournal.Status.*;

/** Single-item LIVE queue. Never registers a live writer in the demonstration dispatcher. */
final class MoocDelegation {
    static final String SUBMIT = "mooc.quiz.submit";
    static final long MAX_MICRO_YUAN = 1_000_000;

    enum Result { MANUAL, CHECK_PLATFORM, COMPLETED }
    record Decision(Result result, boolean newReport) {}
    record Permit(ItemKey item, long revision, Instant until, boolean thirdWeekAttempt) {
        Permit(ItemKey item, long revision, Instant until) {
            this(item, revision, until, false);
        }
        static Permit forThirdWeek(RawItem selected, Instant until) {
            if (!thirdWeek(selected)) throw new IllegalArgumentException("Wrong exercise");
            return new Permit(selected.key(), selected.revision(), until, true);
        }
        @Override public String toString() { return "Permit[private]"; }
    }
    interface Session extends QuizDiscovery, ActionOutput, AutoCloseable {
        void begin(Runnable guard) throws InputFailure, InterruptedException;
        void stage(UUID operation, QuizDraft draft, Runnable guard) throws InputFailure, InterruptedException;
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
        return new ActionJournal.Entry(id("operation", item), id("effect", item),
                id(SUBMIT + "/" + item.revision(), item), PENDING);
    }

    private boolean current(RawItem item) {
        var source = item.key().source();
        return !PersonalHost.paused(db, source) && db.inbox().state(source).status() == SourceState.Status.CURRENT
                && db.inbox().items(source).contains(item);
    }

    private void check(Permit permit, RawItem item, BooleanSupplier active) {
        if (!active.getAsBoolean() || Thread.currentThread().isInterrupted() || !clock.instant().isBefore(permit.until())
                || !permit.item().equals(item.key()) || permit.revision() != item.revision() || !current(item)) {
            throw new SecurityException("Exercise permission no longer valid");
        }
    }

    private static Result outcome(ActionJournal.Entry saved, ActionJournal.Entry expected) {
        if (!saved.binding().equals(expected.binding()) || !saved.effectKey().equals(expected.effectKey())) {
            return Result.CHECK_PLATFORM;
        }
        return switch (saved.status()) {
            case PENDING, UNKNOWN -> Result.CHECK_PLATFORM;
            case REJECTED, NOT_SENT -> Result.MANUAL;
            case CONFIRMED -> Result.COMPLETED;
        };
    }

    java.util.Optional<Result> previous(RawItem item) {
        var expected = entry(item);
        return journal.find(expected.operationId()).map(saved -> outcome(saved, expected));
    }

    Decision run(RawItem item, Permit permit, BooleanSupplier active, Open open) {
        var manual = new Decision(Result.MANUAL, false);
        if (permit == null || !(permit.thirdWeekAttempt() ? thirdWeek(item) : eligible(item))
                || !clock.instant().isAfter(item.dueAt().orElseThrow())) return manual;
        var pending = entry(item);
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
        var status = NOT_SENT;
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
                session.begin(guard);
                diagnostics.accept("ATTEMPT_STARTED", 1);
                guard.run();
                var target = QuizDiscovery.checked(session, item).orElseThrow();
                diagnostics.accept("TARGET_VERIFIED", 1);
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
                guard.run();
                status = UNKNOWN;
                var acknowledgement = session.execute(request);
                if (acknowledgement == ActionOutput.Outcome.REJECTED) {
                    status = REJECTED;
                } else {
                    guard.run();
                    status = verified(session.receipt(request));
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return reserved ? new Decision(Result.CHECK_PLATFORM, false) : manual;
        } catch (StudyAssistant.Failure failure) {
            diagnostics.accept("MODEL_STOP_" + failure.reason().name(), 1);
        } catch (InputFailure | RuntimeException | LinkageError failure) {
            diagnostics.accept(reserved ? "EXERCISE_STOP" : "DETAIL_STOP", 1);
        }
        if (!reserved) return manual;
        var saved = journal.transition(pending, status);
        return new Decision(outcome(saved, pending), saved.status() == CONFIRMED);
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
        var expected = entry(item);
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
