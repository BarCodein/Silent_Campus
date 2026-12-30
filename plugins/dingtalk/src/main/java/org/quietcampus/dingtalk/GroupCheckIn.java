package org.quietcampus.dingtalk;

import org.quietcampus.api.ActionOutput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Decision boundary for group check-ins. Chat text is only a hint. No coordinates, UI taps or network. */
public final class GroupCheckIn {
    private GroupCheckIn() {}

    public enum Reason {
        OUTSIDE_WINDOW, WRONG_SOURCE, WRONG_KIND, PRIOR_CARD, UNVERIFIED_ACTIVITY,
        AMBIGUOUS, CHANGED, EXPIRED, USER_REQUIRED, ALREADY_DONE, LOCATION_UNAVAILABLE, READY
    }

    /** The host must restore the same permit for the entire approved window, including restarts. */
    public record Permit(UUID id, SourceKey source, DwsBinding group, Instant from, Instant until) {
        public Permit {
            Objects.requireNonNull(id);
            if (!DingTalkInput.ID.equals(source.pluginId()) || group.kind() != DwsBinding.Kind.GROUP
                    || !from.isBefore(until)) throw new IllegalArgumentException("Invalid group permission");
        }

        public boolean active(Instant now) {
            return !now.isBefore(from) && now.isBefore(until);
        }

        @Override public String toString() { return "Permit[redacted]"; }
    }

    /** The activity alias has to come from an independent, owner-scoped platform surface.
     * It may not be derived from the day, a display name, a count, a deeplink or the chat message id. */
    public record Activity(DwsBinding owner, ItemKey card, long revision, UUID alias, Instant start, Instant end) {
        public Activity {
            Objects.requireNonNull(owner);
            Objects.requireNonNull(card);
            Objects.requireNonNull(alias);
            if (!start.isBefore(end)) throw new IllegalArgumentException("Invalid activity interval");
        }

        @Override public String toString() { return "Activity[redacted]"; }
    }

    public enum PageState { READY, SIGNED, UNKNOWN, VERIFICATION_REQUIRED }
    public enum Location { CURRENT_DEVICE, CACHED, UNAVAILABLE, MANUAL, SIMULATED }

    /** A typed fresh observation. The device retains any actual coordinates. */
    public record Page(Activity activity, PageState state, Instant observedAt, Location location,
                       Optional<Instant> measuredAt) {
        public Page {
            Objects.requireNonNull(activity);
            Objects.requireNonNull(state);
            Objects.requireNonNull(observedAt);
            Objects.requireNonNull(location);
            Objects.requireNonNull(measuredAt);
        }

        @Override public String toString() { return "Page[" + state + "]"; }
    }

    public record Observation(RawItem card, Instant createdAt, List<Page> candidates) {
        public Observation {
            Objects.requireNonNull(card);
            Objects.requireNonNull(createdAt);
            candidates = List.copyOf(candidates);
        }

        @Override public String toString() { return "Observation[candidates=" + candidates.size() + "]"; }
    }

    public static Reason evaluate(Permit permit, Observation observation, Instant now) {
        if (!permit.active(now)) return Reason.OUTSIDE_WINDOW;
        var item = observation.card();
        if (!item.key().source().equals(permit.source())) return Reason.WRONG_SOURCE;
        if (AttendanceCard.classify(item, permit.group().kind()) != AttendanceCard.GROUP_SUMMARY_CANDIDATE) {
            return Reason.WRONG_KIND;
        }
        if (!permit.active(observation.createdAt()) || observation.createdAt().isAfter(item.observedAt())
                || item.observedAt().isAfter(now)) return Reason.PRIOR_CARD;
        if (observation.candidates().isEmpty()) return Reason.UNVERIFIED_ACTIVITY;
        if (observation.candidates().size() != 1) return Reason.AMBIGUOUS;
        var page = observation.candidates().getFirst();
        var activity = page.activity();
        if (!activity.owner().equals(permit.group()) || !activity.card().equals(item.key())) return Reason.WRONG_SOURCE;
        if (activity.revision() != item.revision()) return Reason.CHANGED;
        if (!permit.active(activity.start()) || activity.start().isAfter(observation.createdAt())
                || !now.isBefore(activity.end())) return Reason.EXPIRED;
        if (page.state() == PageState.SIGNED) return Reason.ALREADY_DONE;
        if (page.state() != PageState.READY) return Reason.USER_REQUIRED;
        if (page.observedAt().isBefore(item.observedAt()) || page.observedAt().isAfter(now)
                || Duration.between(page.observedAt(), now).compareTo(Duration.ofSeconds(10)) > 0) return Reason.CHANGED;
        if (page.location() != Location.CURRENT_DEVICE || page.measuredAt().isEmpty()) {
            return Reason.LOCATION_UNAVAILABLE;
        }
        var fix = page.measuredAt().get();
        if (fix.isBefore(activity.start()) || fix.isAfter(page.observedAt())
                || Duration.between(fix, now).compareTo(Duration.ofSeconds(30)) > 0) return Reason.LOCATION_UNAVAILABLE;
        return Reason.READY;
    }

    /** A receipt must originate from a separate result lookup, not from the confirmation page closing. */
    public record Receipt(UUID operation, Activity activity, Instant recordedAt, ActionOutput.Outcome outcome) {
        public Receipt {
            Objects.requireNonNull(operation);
            Objects.requireNonNull(activity);
            Objects.requireNonNull(recordedAt);
            Objects.requireNonNull(outcome);
        }

        @Override public String toString() { return "Receipt[" + outcome + "]"; }
    }

    public record Attempt(UUID permit, UUID operation, Activity activity, Instant reservedAt) {
        public Attempt {
            Objects.requireNonNull(permit);
            Objects.requireNonNull(operation);
            Objects.requireNonNull(activity);
            Objects.requireNonNull(reservedAt);
        }

        public ActionOutput.Outcome verify(Permit scope, Optional<Receipt> result, Instant now) {
            if (result.isEmpty() || !scope.id().equals(permit) || !scope.active(reservedAt)
                    || !scope.group().equals(activity.owner()) || !scope.source().equals(activity.card().source())
                    || !scope.active(activity.start()) || reservedAt.isBefore(activity.start())
                    || !reservedAt.isBefore(activity.end())) return ActionOutput.Outcome.UNKNOWN;
            var receipt = result.get();
            if (!operation.equals(receipt.operation()) || !activity.equals(receipt.activity())
                    || receipt.recordedAt().isBefore(reservedAt) || receipt.recordedAt().isAfter(now)
                    || !receipt.recordedAt().isBefore(activity.end()) || !scope.active(receipt.recordedAt())) {
                return ActionOutput.Outcome.UNKNOWN;
            }
            return receipt.outcome();
        }

        @Override public String toString() { return "Attempt[redacted]"; }
    }
}
