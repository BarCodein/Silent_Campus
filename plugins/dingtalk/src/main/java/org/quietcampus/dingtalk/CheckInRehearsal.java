package org.quietcampus.dingtalk;

import org.quietcampus.api.ActionOutput;
import org.quietcampus.dingtalk.GroupCheckIn.Attempt;
import org.quietcampus.dingtalk.GroupCheckIn.Observation;
import org.quietcampus.dingtalk.GroupCheckIn.Permit;
import org.quietcampus.dingtalk.GroupCheckIn.Reason;

import java.time.Clock;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Explicit DEMO output only. No device transport, credentials, platform URLs or ServiceLoader entry.
 * The host owns an independent, immutable one-shot reservation across all activities in the window.
 */
public final class CheckInRehearsal implements ActionOutput {
    public static final String ACTION = "offline.group-checkin";

    public interface Ledger {
        /** Must atomically persist a new permit claim before returning true. Never clear on failure. */
        boolean reserve(Attempt attempt);
    }

    @FunctionalInterface
    public interface Simulation {
        Outcome submit(Attempt attempt) throws InterruptedException;
    }

    private final Clock clock;
    private final Permit permit;
    private final Supplier<Observation> screen;
    private final Ledger ledger;
    private final Simulation simulation;

    public CheckInRehearsal(Clock clock, Permit permit, Supplier<Observation> screen,
                            Ledger ledger, Simulation simulation) {
        this.clock = Objects.requireNonNull(clock);
        this.permit = Objects.requireNonNull(permit);
        this.screen = Objects.requireNonNull(screen);
        this.ledger = Objects.requireNonNull(ledger);
        this.simulation = Objects.requireNonNull(simulation);
    }

    @Override public String id() { return DingTalkInput.ID; }
    @Override public int apiMajor() { return API_MAJOR; }
    @Override public Origin origin() { return Origin.DEMO; }
    @Override public Set<String> supportedActions() { return Set.of(ACTION); }

    @Override public Outcome execute(Request request) throws InterruptedException {
        interrupted();
        if (!ACTION.equals(request.action()) || !request.parameters().isEmpty()
                || !permit.source().equals(request.target().source()) || !permit.active(clock.instant())) {
            return Outcome.REJECTED;
        }
        var seen = screen.get();
        var now = clock.instant();
        if (!request.target().equals(seen.card().key())
                || GroupCheckIn.evaluate(permit, seen, now) != Reason.READY) return Outcome.REJECTED;
        var activity = seen.candidates().getFirst().activity();
        var attempt = new Attempt(permit.id(), request.operationId(), activity, now);
        interrupted();
        if (!ledger.reserve(attempt)) return Outcome.UNKNOWN;
        interrupted();
        var fresh = screen.get();
        if (GroupCheckIn.evaluate(permit, fresh, clock.instant()) != Reason.READY
                || !fresh.card().equals(seen.card()) || !fresh.createdAt().equals(seen.createdAt())
                || fresh.candidates().getFirst().observedAt().isBefore(attempt.reservedAt())
                || !fresh.candidates().getFirst().activity().equals(activity)) return Outcome.REJECTED;
        interrupted();
        // Only the independent receipt lookup may confirm the operation, even after a successful return.
        simulation.submit(attempt);
        return Outcome.UNKNOWN;
    }

    private static void interrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }
}
