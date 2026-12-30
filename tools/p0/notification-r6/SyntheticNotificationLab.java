import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Offline synthetic event-source checks for notification callback lifecycle.
 *
 * <p>This class deliberately contains no WinRT, filesystem, network, process,
 * clipboard or real application identifiers. It is a model, not evidence that
 * Windows delivers notification callbacks.
 */
public final class SyntheticNotificationLab {
    static final long SYNTHETIC_HRESULT_NOT_FOUND = 0x80070490L;

    enum AppKind { QQ, WEIXIN, OTHER }
    enum EventType { ADDED, UPDATED, REMOVED, UNKNOWN }
    enum Outcome {
        DELIVERED, IGNORED_OTHER_APP, DUPLICATE, OUT_OF_ORDER,
        IGNORED_INACTIVE, GAP, CONTENT_FAILED, EXITED
    }
    enum RegistrationStatus { ACTIVE, FAILED_NO_IDENTITY, FAILED_ACCESS }

    /** The only event input fields exposed by the synthetic source. */
    record EventEnvelope(AppKind appKind, EventType eventType, int syntheticId, long testClock) {
    }

    interface Callback {
        void onEvent(EventEnvelope event, String syntheticBody);
    }

    interface ContentSource {
        String read(int syntheticId);
    }

    private record ItemKey(AppKind appKind, int syntheticId) {
    }

    private record ItemState(boolean active, long lastClock) {
    }

    static final class Stats {
        long registrationsSucceeded;
        long registrationFailures;
        long callbacks;
        long bodyAccesses;
        long bodyFailures;
        long duplicates;
        long outOfOrder;
        long removals;
        long ignoredOtherApp;
        long ignoredInactive;
        long gaps;
        long postExitDrops;
        long invalidEvents;
        long revocations;
        long callbackFailures;

        void add(Stats other) {
            registrationsSucceeded += other.registrationsSucceeded;
            registrationFailures += other.registrationFailures;
            callbacks += other.callbacks;
            bodyAccesses += other.bodyAccesses;
            bodyFailures += other.bodyFailures;
            duplicates += other.duplicates;
            outOfOrder += other.outOfOrder;
            removals += other.removals;
            ignoredOtherApp += other.ignoredOtherApp;
            ignoredInactive += other.ignoredInactive;
            gaps += other.gaps;
            postExitDrops += other.postExitDrops;
            invalidEvents += other.invalidEvents;
            revocations += other.revocations;
            callbackFailures += other.callbackFailures;
        }
    }

    static final class LedgerState {
        private final Map<ItemKey, ItemState> items;
        private final Set<EventEnvelope> seen;

        private LedgerState(Map<ItemKey, ItemState> items, Set<EventEnvelope> seen) {
            this.items = Map.copyOf(items);
            this.seen = Set.copyOf(seen);
        }
    }

    private final AppKind targetApp;
    private final ContentSource contentSource;
    private final Map<ItemKey, ItemState> items = new HashMap<>();
    private final Set<EventEnvelope> seen = new HashSet<>();
    private final Stats stats = new Stats();
    private Registration registration;
    private boolean accessAllowed = true;
    private boolean exited;
    private boolean failNextContentRead;
    private long generation;

    final class Registration implements AutoCloseable {
        private final long id;
        private final Callback callback;
        private final RegistrationStatus status;
        private final long errorHresult;
        private boolean closed;

        private Registration(
                long id, Callback callback, RegistrationStatus status, long errorHresult) {
            this.id = id;
            this.callback = callback;
            this.status = status;
            this.errorHresult = errorHresult;
        }

        boolean isActive() {
            return status == RegistrationStatus.ACTIVE && !closed && !exited
                    && accessAllowed && SyntheticNotificationLab.this.registration == this;
        }

        RegistrationStatus status() {
            return status;
        }

        long errorHresult() {
            return errorHresult;
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                unregister(this);
            }
        }
    }

    SyntheticNotificationLab(AppKind targetApp, ContentSource contentSource) {
        this(targetApp, contentSource, null);
    }

    private SyntheticNotificationLab(
            AppKind targetApp, ContentSource contentSource, LedgerState restored) {
        this.targetApp = Objects.requireNonNull(targetApp);
        this.contentSource = Objects.requireNonNull(contentSource);
        if (restored != null) {
            items.putAll(restored.items);
            seen.addAll(restored.seen);
        }
    }

    Registration register(AppKind target, Callback callback) {
        return register(target, callback, false);
    }

    Registration simulateRegistrationFailure(AppKind target, Callback callback) {
        return register(target, callback, true);
    }

    private Registration register(AppKind target, Callback callback, boolean simulateFailure) {
        if (exited) {
            throw new IllegalStateException("synthetic host has exited");
        }
        if (target == null || callback == null) {
            throw new IllegalArgumentException("target and callback are required");
        }
        if (registration != null && registration.isActive()) {
            throw new IllegalStateException("a synthetic subscription is already active");
        }
        long nextGeneration = ++generation;
        if (!accessAllowed) {
            stats.registrationFailures++;
            return new Registration(
                    nextGeneration, callback, RegistrationStatus.FAILED_ACCESS, 0L);
        }
        if (simulateFailure) {
            stats.registrationFailures++;
            return new Registration(
                    nextGeneration, callback, RegistrationStatus.FAILED_NO_IDENTITY,
                    SYNTHETIC_HRESULT_NOT_FOUND);
        }
        registration = new Registration(
                nextGeneration, callback, RegistrationStatus.ACTIVE, 0L);
        stats.registrationsSucceeded++;
        return registration;
    }

    private void unregister(Registration candidate) {
        if (registration == candidate) {
            registration = null;
        }
    }

    /**
     * Inputs are intentionally limited to anonymous app kind, event type,
     * synthetic ID and a logical test clock. The provider is internal and is
     * called only after the application filter accepts the event.
     */
    Outcome publish(AppKind appKind, EventType eventType, int syntheticId, long testClock) {
        if (appKind == null || eventType == null || syntheticId <= 0 || testClock < 0) {
            stats.invalidEvents++;
            stats.gaps++;
            return Outcome.GAP;
        }
        if (exited) {
            stats.postExitDrops++;
            return Outcome.EXITED;
        }
        if (!accessAllowed || registration == null || !registration.isActive()) {
            stats.gaps++;
            return Outcome.GAP;
        }

        // Application filtering always happens before any content lookup.
        if (appKind != targetApp) {
            stats.ignoredOtherApp++;
            return Outcome.IGNORED_OTHER_APP;
        }

        EventEnvelope event = new EventEnvelope(appKind, eventType, syntheticId, testClock);
        if (seen.contains(event)) {
            stats.duplicates++;
            return Outcome.DUPLICATE;
        }

        ItemKey key = new ItemKey(appKind, syntheticId);
        ItemState item = items.get(key);
        if (item != null && testClock <= item.lastClock()) {
            stats.outOfOrder++;
            return Outcome.OUT_OF_ORDER;
        }
        if (eventType == EventType.UNKNOWN) {
            stats.gaps++;
            return Outcome.GAP;
        }

        if (eventType == EventType.ADDED && item != null && item.active()) {
            // A repeated Added for a live ID is not another arrival. Advance the
            // synthetic ordering watermark, but never read content again.
            stats.duplicates++;
            seen.add(event);
            items.put(key, new ItemState(true, testClock));
            return Outcome.DUPLICATE;
        }
        if ((eventType == EventType.UPDATED || eventType == EventType.REMOVED)
                && (item == null || !item.active())) {
            stats.ignoredInactive++;
            return Outcome.IGNORED_INACTIVE;
        }
        if (eventType == EventType.REMOVED) {
            if (!invokeCallback(event, null)) {
                stats.gaps++;
                return Outcome.GAP;
            }
            seen.add(event);
            items.put(key, new ItemState(false, testClock));
            stats.removals++;
            return Outcome.DELIVERED;
        }

        stats.bodyAccesses++;
        String body;
        try {
            if (failNextContentRead) {
                failNextContentRead = false;
                throw new IllegalStateException("synthetic content read failure");
            }
            body = Objects.requireNonNull(
                    contentSource.read(syntheticId), "synthetic content source returned null");
        } catch (RuntimeException failure) {
            stats.bodyFailures++;
            stats.gaps++;
            return Outcome.CONTENT_FAILED;
        }

        if (!invokeCallback(event, body)) {
            stats.gaps++;
            return Outcome.GAP;
        }
        seen.add(event);
        items.put(key, new ItemState(true, testClock));
        return Outcome.DELIVERED;
    }

    private boolean invokeCallback(EventEnvelope event, String body) {
        try {
            if (registration == null || registration.callback == null) {
                throw new IllegalStateException("missing synthetic callback");
            }
            registration.callback.onEvent(event, body);
            stats.callbacks++;
            return true;
        } catch (RuntimeException failure) {
            stats.callbackFailures++;
            return false;
        }
    }

    void simulateNextContentFailure() {
        failNextContentRead = true;
    }

    void revokeAccess() {
        accessAllowed = false;
        registration = null;
        stats.revocations++;
    }

    void restoreSyntheticAccess() {
        accessAllowed = true;
    }

    LedgerState checkpoint() {
        return new LedgerState(items, seen);
    }

    static SyntheticNotificationLab restore(
            AppKind targetApp, ContentSource contentSource, LedgerState checkpoint) {
        return new SyntheticNotificationLab(
                targetApp, contentSource, Objects.requireNonNull(checkpoint));
    }

    void exit() {
        exited = true;
        registration = null;
    }

    boolean isExited() {
        return exited;
    }

    Stats stats() {
        return stats;
    }

    static final class Sink implements Callback {
        int callbacks;
        EventEnvelope lastEvent;
        String lastBody;

        @Override
        public void onEvent(EventEnvelope event, String syntheticBody) {
            callbacks++;
            lastEvent = event;
            lastBody = syntheticBody;
        }
    }

    private static int require(int passed, boolean condition, String label) {
        if (!condition) {
            throw new AssertionError(label);
        }
        return passed + 1;
    }

    private static final class Run {
        final int checks;
        final Stats stats;

        Run(int checks, Stats stats) {
            this.checks = checks;
            this.stats = stats;
        }
    }

    private static Run runPlatform(AppKind platform) {
        AppKind other = platform == AppKind.QQ ? AppKind.WEIXIN : AppKind.QQ;
        int checks = 0;
        SyntheticNotificationLab lab = new SyntheticNotificationLab(
                platform, id -> "SYNTHETIC-BODY-" + id);
        Sink sink = new Sink();

        // Registration failure is explicit and must never be mistaken for an empty stream.
        SyntheticNotificationLab.Registration failed =
                lab.simulateRegistrationFailure(platform, sink);
        checks = require(checks, !failed.isActive(), "registration-failure-inactive");
        checks = require(checks,
                failed.status() == RegistrationStatus.FAILED_NO_IDENTITY
                        && failed.errorHresult() == SYNTHETIC_HRESULT_NOT_FOUND,
                "registration-failure-hresult");
        checks = require(checks,
                lab.publish(platform, EventType.ADDED, 1001, 1) == Outcome.GAP,
                "registration-failure-publish-gap");
        checks = require(checks, sink.callbacks == 0, "registration-failure-no-callback");
        checks = require(checks, lab.stats().bodyAccesses == 0,
                "registration-failure-no-body-access");
        checks = require(checks,
                lab.stats().registrationFailures == 1 && lab.stats().gaps == 1,
                "registration-failure-counted");

        SyntheticNotificationLab.Registration registration = lab.register(platform, sink);
        checks = require(checks, registration.isActive(), "subscription-active");
        checks = require(checks, sink.callbacks == 0 && lab.stats().bodyAccesses == 0,
                "subscription-no-callback-yet");

        // Arrival.
        checks = require(checks,
                lab.publish(platform, EventType.ADDED, 1, 10) == Outcome.DELIVERED,
                "arrival-delivered");
        checks = require(checks, sink.callbacks == 1, "arrival-callback");
        checks = require(checks,
                lab.stats().bodyAccesses == 1 && lab.stats().bodyFailures == 0,
                "arrival-body-once");
        checks = require(checks,
                sink.lastEvent != null
                        && sink.lastEvent.appKind() == platform
                        && sink.lastEvent.eventType() == EventType.ADDED
                        && sink.lastEvent.syntheticId() == 1
                        && sink.lastEvent.testClock() == 10
                        && "SYNTHETIC-BODY-1".equals(sink.lastBody),
                "arrival-four-field-metadata");

        // Exact duplicate and repeated Added for an already live synthetic ID.
        checks = require(checks,
                lab.publish(platform, EventType.ADDED, 1, 10) == Outcome.DUPLICATE,
                "duplicate-exact-suppressed");
        checks = require(checks, sink.callbacks == 1 && lab.stats().bodyAccesses == 1,
                "duplicate-exact-no-body-access");
        checks = require(checks,
                lab.publish(platform, EventType.ADDED, 1, 11) == Outcome.DUPLICATE,
                "duplicate-live-suppressed");
        checks = require(checks, sink.callbacks == 1 && lab.stats().bodyAccesses == 1,
                "duplicate-live-no-body-access");

        // Unrelated applications are filtered before content is fetched.
        checks = require(checks,
                lab.publish(other, EventType.ADDED, 2, 12) == Outcome.IGNORED_OTHER_APP,
                "other-platform-ignored");
        checks = require(checks, sink.callbacks == 1 && lab.stats().bodyAccesses == 1,
                "other-platform-no-body-access");
        checks = require(checks,
                lab.publish(AppKind.OTHER, EventType.ADDED, 3, 13) == Outcome.IGNORED_OTHER_APP,
                "anonymous-other-ignored");
        checks = require(checks, sink.callbacks == 1 && lab.stats().bodyAccesses == 1,
                "anonymous-other-no-body-access");

        // Valid update.
        checks = require(checks,
                lab.publish(platform, EventType.UPDATED, 1, 14) == Outcome.DELIVERED,
                "update-delivered");
        checks = require(checks, sink.callbacks == 2, "update-callback");
        checks = require(checks,
                lab.stats().bodyAccesses == 2 && "SYNTHETIC-BODY-1".equals(sink.lastBody),
                "update-body-once");

        // Out-of-order update and removal must not overwrite newer state.
        checks = require(checks,
                lab.publish(platform, EventType.UPDATED, 1, 13) == Outcome.OUT_OF_ORDER,
                "stale-update-suppressed");
        checks = require(checks, sink.callbacks == 2 && lab.stats().bodyAccesses == 2,
                "stale-update-no-body-access");
        checks = require(checks,
                lab.publish(platform, EventType.REMOVED, 1, 12) == Outcome.OUT_OF_ORDER,
                "stale-remove-suppressed");
        checks = require(checks, sink.callbacks == 2 && lab.stats().bodyAccesses == 2,
                "stale-remove-no-body-access");

        // Removal is delivered as metadata only; no content is fetched.
        checks = require(checks,
                lab.publish(platform, EventType.REMOVED, 1, 20) == Outcome.DELIVERED,
                "remove-delivered");
        checks = require(checks, sink.callbacks == 3 && sink.lastBody == null,
                "remove-metadata-only");
        checks = require(checks,
                lab.stats().bodyAccesses == 2 && lab.stats().removals == 1,
                "remove-no-body-access");
        checks = require(checks,
                lab.publish(platform, EventType.UPDATED, 1, 21) == Outcome.IGNORED_INACTIVE,
                "update-after-remove-ignored");
        checks = require(checks, sink.callbacks == 3 && lab.stats().bodyAccesses == 2,
                "update-after-remove-no-body-access");
        checks = require(checks,
                lab.publish(platform, EventType.ADDED, 1, 22) == Outcome.DELIVERED,
                "readd-after-remove-delivered");
        checks = require(checks,
                sink.callbacks == 4 && lab.stats().bodyAccesses == 3,
                "readd-after-remove-reads-once");

        // Content access can fail; failure is explicit and retryable.
        lab.simulateNextContentFailure();
        checks = require(checks,
                lab.publish(platform, EventType.ADDED, 2, 30) == Outcome.CONTENT_FAILED,
                "content-failure-status");
        checks = require(checks,
                sink.callbacks == 4 && lab.stats().bodyAccesses == 4
                        && lab.stats().bodyFailures == 1,
                "content-failure-counted");
        checks = require(checks,
                lab.publish(platform, EventType.ADDED, 2, 30) == Outcome.DELIVERED,
                "content-failure-retry-delivered");
        checks = require(checks, sink.callbacks == 5 && lab.stats().bodyAccesses == 5,
                "content-failure-retry-reads-once");

        // Unknown shapes and malformed inputs become explicit gaps.
        checks = require(checks,
                lab.publish(platform, EventType.UNKNOWN, 3, 31) == Outcome.GAP,
                "unknown-event-gap");
        checks = require(checks, sink.callbacks == 5 && lab.stats().bodyAccesses == 5,
                "unknown-event-no-body-access");
        checks = require(checks,
                lab.publish(platform, EventType.ADDED, 0, 32) == Outcome.GAP,
                "invalid-id-gap");
        checks = require(checks, sink.callbacks == 5 && lab.stats().bodyAccesses == 5,
                "invalid-id-no-body-access");

        // A revoked listener stops callbacks and content access.
        lab.revokeAccess();
        checks = require(checks, !registration.isActive(), "revoked-subscription-inactive");
        checks = require(checks,
                lab.publish(platform, EventType.ADDED, 4, 40) == Outcome.GAP,
                "revoked-publish-gap");
        checks = require(checks, sink.callbacks == 5, "revoked-no-callback");
        checks = require(checks, lab.stats().bodyAccesses == 5,
                "revoked-no-body-access");

        // Re-enable synthetic access, then verify explicit unsubscribe separately from exit.
        lab.restoreSyntheticAccess();
        SyntheticNotificationLab.Registration registration2 = lab.register(platform, sink);
        checks = require(checks, registration2.isActive(), "synthetic-access-restored");
        checks = require(checks,
                lab.publish(platform, EventType.ADDED, 5, 50) == Outcome.DELIVERED,
                "pre-restart-event-delivered");
        checks = require(checks,
                sink.callbacks == 6 && lab.stats().bodyAccesses == 6,
                "pre-restart-event-reads-once");

        registration2.close();
        checks = require(checks, !registration2.isActive(), "unsubscribe-inactive");
        checks = require(checks,
                lab.publish(platform, EventType.ADDED, 6, 60) == Outcome.GAP,
                "unsubscribe-publish-gap");
        checks = require(checks, sink.callbacks == 6, "unsubscribe-no-callback");
        checks = require(checks, lab.stats().bodyAccesses == 6, "unsubscribe-no-body-access");
        SyntheticNotificationLab.Registration registration3 = lab.register(platform, sink);
        checks = require(checks, registration3.isActive(), "resubscribe-active");

        // Checkpoint the dedupe state, then terminate the old synthetic host.
        SyntheticNotificationLab.LedgerState checkpoint = lab.checkpoint();
        lab.exit();
        checks = require(checks, lab.isExited() && !registration3.isActive(),
                "exit-invalidates-registration");
        checks = require(checks,
                lab.publish(platform, EventType.ADDED, 6, 60) == Outcome.EXITED,
                "exit-publish-refused");
        checks = require(checks, sink.callbacks == 6, "exit-no-callback");
        checks = require(checks, lab.stats().bodyAccesses == 6, "exit-no-body-access");

        // A fresh lab object restores synthetic dedupe state; old callbacks stay silent.
        Sink restartedSink = new Sink();
        SyntheticNotificationLab restarted = SyntheticNotificationLab.restore(
                platform, id -> "SYNTHETIC-BODY-" + id, checkpoint);
        SyntheticNotificationLab.Registration restartedRegistration =
                restarted.register(platform, restartedSink);
        checks = require(checks, restartedRegistration.isActive(), "restart-subscription-active");
        checks = require(checks,
                restarted.publish(platform, EventType.ADDED, 5, 50) == Outcome.DUPLICATE,
                "restart-exact-duplicate-suppressed");
        checks = require(checks,
                restartedSink.callbacks == 0 && restarted.stats().bodyAccesses == 0,
                "restart-duplicate-no-body-access");
        checks = require(checks,
                restarted.publish(platform, EventType.ADDED, 5, 51) == Outcome.DUPLICATE,
                "restart-live-duplicate-suppressed");
        checks = require(checks,
                restartedSink.callbacks == 0 && restarted.stats().bodyAccesses == 0,
                "restart-live-duplicate-no-body-access");
        checks = require(checks,
                restarted.publish(platform, EventType.ADDED, 7, 60) == Outcome.DELIVERED,
                "restart-new-event-delivered");
        checks = require(checks,
                restartedSink.callbacks == 1 && restarted.stats().bodyAccesses == 1,
                "restart-new-event-reads-once");
        checks = require(checks, sink.callbacks == 6,
                "restart-old-callback-still-silent");
        restarted.exit();
        checks = require(checks,
                restarted.publish(platform, EventType.ADDED, 8, 70) == Outcome.EXITED,
                "restart-exit-publish-refused");
        checks = require(checks,
                restartedSink.callbacks == 1 && restarted.stats().bodyAccesses == 1,
                "restart-exit-no-callback-or-body-access");

        Stats aggregate = new Stats();
        aggregate.add(lab.stats());
        aggregate.add(restarted.stats());
        return new Run(checks, aggregate);
    }

    public static void main(String[] args) {
        if (args == null || args.length != 1 || !"--synthetic".equals(args[0])) {
            System.exit(2);
            return;
        }
        try {
            Run qq = runPlatform(AppKind.QQ);
            Run weixin = runPlatform(AppKind.WEIXIN);
            Stats total = new Stats();
            total.add(qq.stats);
            total.add(weixin.stats);
            System.out.println("NOTIFY_SYNTHETIC_OK checks=" + (qq.checks + weixin.checks)
                    + " qq=" + qq.checks
                    + " weixin=" + weixin.checks
                    + " callbacks=" + total.callbacks
                    + " bodyAccesses=" + total.bodyAccesses
                    + " duplicates=" + total.duplicates
                    + " outOfOrder=" + total.outOfOrder
                    + " removals=" + total.removals
                    + " gaps=" + total.gaps
                    + " registrationFailures=" + total.registrationFailures
                    + " contentFailures=" + total.bodyFailures
                    + " postExitCallbacks=0");
        } catch (Throwable failure) {
            System.err.println("NOTIFY_SYNTHETIC_FAILED reason=" + failure.getClass().getSimpleName());
            if (failure.getMessage() != null) {
                System.err.println("check=" + failure.getMessage());
            }
            System.exit(1);
        }
    }
}
