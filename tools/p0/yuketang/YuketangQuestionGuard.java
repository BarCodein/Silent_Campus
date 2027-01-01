import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Bind a pending choice to a fresh, uniquely scoped question. This class doesn't read browser
 * state or dispatch a click. Observations must come from the same account and visible room.
 */
final class YuketangQuestionGuard {
    enum Result { RESERVED, VERIFY_ONLY, SKIP, STORAGE_ERROR }

    record Snapshot(String accountAlias, Instant observedAt, YuketangLesson.View room,
                    List<YuketangLesson.Question> visible) {
        Snapshot {
            Objects.requireNonNull(observedAt);
            Objects.requireNonNull(room);
            visible = List.copyOf(visible);
        }

        @Override public String toString() {
            return "Snapshot[access=" + room.access() + ", questionCount=" + visible.size() + "]";
        }
    }

    private final String accountAlias;
    private final YuketangLesson.Slot slot;
    private final Clock clock;
    private final YuketangLesson lesson;
    private final YuketangAttemptLedger ledger;

    YuketangQuestionGuard(String accountAlias, Clock clock, YuketangLesson.Slot slot,
                          YuketangAttemptLedger ledger) {
        if (accountAlias.isBlank()) throw new IllegalArgumentException("Missing account alias");
        this.accountAlias = accountAlias;
        this.slot = slot;
        this.clock = Objects.requireNonNull(clock);
        this.lesson = new YuketangLesson(slot);
        this.ledger = Objects.requireNonNull(ledger);
    }

    /** Invoke immediately before a possible first interaction. The previous view alone is insufficient. */
    synchronized Result prepare(YuketangLesson.Question expected, Snapshot fresh) {
        if (Thread.currentThread().isInterrupted() || !accountAlias.equals(fresh.accountAlias())) return Result.SKIP;
        var step = lesson.observe(fresh.observedAt(), fresh.room());
        if (step != YuketangLesson.Step.IN_ROOM || fresh.visible().size() != 1) {
            return Result.SKIP;
        }
        var current = fresh.visible().getFirst();
        if (!Objects.equals(current.lessonKey(), expected.lessonKey())
                || !Objects.equals(current.questionKey(), expected.questionKey())
                || expected.activity() != YuketangLesson.Activity.IN_CLASS) {
            return Result.SKIP;
        }
        Instant now = clock.instant();
        var decision = lesson.check(now, current);
        if (decision == YuketangLesson.Decision.SKIP) return Result.SKIP;
        // Preserve a receipt observed on either render even if the platform temporarily clears it.
        if (expected.receipt() != YuketangLesson.Receipt.UNKNOWN || decision == YuketangLesson.Decision.VERIFY_ONLY) {
            lesson.reserve(now, current);
            return claim(current, false);
        }
        if (Thread.currentThread().isInterrupted()
                || lesson.check(now, expected) != YuketangLesson.Decision.ELIGIBLE || !lesson.reserve(now, current)) {
            return Result.SKIP;
        }
        Result result = claim(current, true);
        if (result != Result.RESERVED) return result;
        // The write can cross the deadline or a clock adjustment. Leave its marker in place.
        Instant afterWrite = clock.instant();
        return !Thread.currentThread().isInterrupted() && !afterWrite.isBefore(now)
                && lesson.freshRoom(afterWrite) && afterWrite.isBefore(current.expires())
                && afterWrite.isBefore(expected.expires()) ? Result.RESERVED : Result.SKIP;
    }

    private Result claim(YuketangLesson.Question question, boolean eligible) {
        try {
            if (!ledger.bindLesson(accountAlias, slot, question.lessonKey())) return Result.SKIP;
            boolean first = ledger.claim(accountAlias, question.lessonKey(), question.questionKey());
            return eligible && first ? Result.RESERVED : Result.VERIFY_ONLY;
        } catch (IOException | SecurityException failure) {
            // Never fall back to an in-memory attempt when the persistent lock is unavailable.
            return Result.STORAGE_ERROR;
        }
    }
}
