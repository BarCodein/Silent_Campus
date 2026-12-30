package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;

import java.time.Duration;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.InputFailure.Reason.UNAVAILABLE;
import static org.quietcampus.core.SyncScheduler.Stop.*;

class SyncSchedulerTest extends SyncFixture {
    private final List<Duration> delays = new ArrayList<>();

    private SyncScheduler.Result run(Reader input, SyncScheduler.Limits limits) throws Exception {
        try (var scheduler = new SyncScheduler(service(input), delay -> {
            delays.add(delay);
            clock.advance(delay);
        })) {
            return await(scheduler.start(SOURCE, limits));
        }
    }

    @Test
    void followsEmptyAndShortPagesAndStopsOnlyAtDeclaredEnd() throws Exception {
        var result = run((key, cursor) -> switch (cursor.orElse("")) {
            case "" -> more("a", item(key, 1));
            case "a" -> more("b");
            case "b" -> more("c", item(key, 2));
            case "c" -> new PullInput.Page(List.of(item(key, 1)), cursor, false);
            default -> throw new AssertionError();
        }, LIMITS);
        assertEquals(CURRENT, result.stop());
        assertEquals(4, result.pages());
        assertEquals(List.of(item(SOURCE, 2)), store.items(SOURCE));
        assertEquals(Optional.of("c"), result.lastCommit().orElseThrow().cursor());
        assertEquals(4, store.state(SOURCE).generation());
    }

    @Test
    void pageLimitPreservesProgressAndRestartRejectsCycleBackToInitialCheckpoint() throws Exception {
        var onePage = new SyncScheduler.Limits(1, Duration.ofMinutes(1), 0,
                Duration.ofSeconds(1), Duration.ofSeconds(1));
        var first = run((key, cursor) -> more("a", item(key, 1)), onePage);
        assertEquals(PAGE_LIMIT, first.stop());
        assertEquals(SourceState.Status.MORE, store.state(SOURCE).status());
        var next = run((key, cursor) -> {
            clock.advance(Duration.ofSeconds(1));
            return switch (cursor.orElseThrow()) {
                case "a" -> more("b");
                case "b" -> more("c", item(key, 2));
                case "c" -> more("a", item(key, 3));
                default -> throw new AssertionError();
            };
        }, LIMITS);
        assertEquals(INVALID_DATA, next.stop());
        assertEquals(2, next.pages());
        assertEquals(0, next.retries());
        assertEquals(List.of(item(SOURCE, 2)), store.items(SOURCE));
        assertEquals(new SourceState(4, Optional.of("c"), SourceState.Status.INVALID_DATA,
                Optional.of(Instant.EPOCH.plusSeconds(2))), store.state(SOURCE));
        assertEquals(CURRENT, run((key, cursor) -> {
            assertEquals(Optional.of("c"), cursor);
            return done();
        }, LIMITS).stop());
    }

    @Test
    void boundedExponentialBackoffStopsWithoutPretendingSuccess() throws Exception {
        var result = run((key, cursor) -> { throw new InputFailure(UNAVAILABLE); }, LIMITS);
        assertEquals(RETRY_LIMIT, result.stop());
        assertEquals(List.of(1L, 2L, 3L, 3L), delays.stream().map(Duration::toSeconds).toList());
        assertEquals(0, result.pages());
        assertEquals(4, result.retries());
        assertEquals(5, store.state(SOURCE).generation());
        assertEquals(SourceState.Status.UNAVAILABLE, store.state(SOURCE).status());
        assertTrue(store.state(SOURCE).lastSuccess().isEmpty());
    }

    @Test
    void retryBudgetIsSharedAndDelayResetsAfterProgress() throws Exception {
        var calls = new AtomicInteger();
        var result = run((key, cursor) -> {
            if (calls.incrementAndGet() == 3) {
                return more("a");
            }
            if (calls.get() > 3) {
                assertEquals(Optional.of("a"), cursor);
            }
            throw new InputFailure(UNAVAILABLE);
        }, LIMITS);
        assertEquals(RETRY_LIMIT, result.stop());
        assertEquals(1, result.pages());
        assertEquals(6, calls.get());
        assertEquals(List.of(1L, 2L, 1L, 2L), delays.stream().map(Duration::toSeconds).toList());
        assertEquals(Optional.of(Instant.EPOCH.plusSeconds(3)), store.state(SOURCE).lastSuccess());
    }

    @Test
    void unavailableRetriesSameCursorButLoginRequiresExplicitRestart() throws Exception {
        var calls = new AtomicInteger();
        var result = run((key, cursor) -> {
            if (calls.incrementAndGet() == 1) {
                return more("a");
            }
            assertEquals(Optional.of("a"), cursor);
            throw new InputFailure(calls.get() == 2 ? UNAVAILABLE : InputFailure.Reason.LOGIN_REQUIRED);
        }, LIMITS);
        assertEquals(SyncScheduler.Stop.LOGIN_REQUIRED, result.stop());
        assertEquals(3, calls.get());
        assertEquals(1, result.retries());
        assertEquals(1, result.pages());
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        assertEquals(Optional.of("a"), store.state(SOURCE).cursor());
        assertEquals(CURRENT, run((key, cursor) -> {
            assertEquals(Optional.of("a"), cursor);
            return done();
        }, LIMITS).stop());
    }

    @Test
    void totalBudgetIncludesBackoffAndPreventsLateRetry() throws Exception {
        var result = run((key, cursor) -> {
            clock.advance(Duration.ofMillis(59_750));
            throw new InputFailure(UNAVAILABLE);
        }, LIMITS);
        assertEquals(List.of(Duration.ofMillis(250)), delays);
        assertEquals(TIME_LIMIT, result.stop());
        assertEquals(0, result.retries());
        assertEquals(1, store.state(SOURCE).generation());
        assertEquals(SourceState.Status.UNAVAILABLE, store.state(SOURCE).status());
    }

    @Test
    void latePageCannotMoveCheckpointOrReplacePreviousSuccess() throws Exception {
        var result = run((key, cursor) -> {
            clock.advance(Duration.ofSeconds(30));
            return cursor.isEmpty() ? more("next", item(key, 1)) : done(item(key, 2));
        }, LIMITS);
        assertEquals(TIME_LIMIT, result.stop());
        assertEquals(1, result.pages());
        assertEquals(List.of(item(SOURCE, 1)), store.items(SOURCE));
        assertEquals(Optional.of("next"), store.state(SOURCE).cursor());
        assertEquals(Optional.of(store.state(SOURCE)), result.lastCommit());
    }

    @Test
    void interruptedPullAndInterruptedWaitPropagateAndAllowResume() throws Exception {
        var failure = assertThrows(ExecutionException.class, () -> run((key, cursor) -> {
            if (cursor.isEmpty()) {
                return more("first");
            }
            throw new InterruptedException();
        }, LIMITS));
        assertInstanceOf(InterruptedException.class, failure.getCause());
        assertEquals(1, store.state(SOURCE).generation());
        var calls = new AtomicInteger();
        var service = service((key, cursor) -> {
            assertEquals(Optional.of("first"), cursor);
            if (calls.incrementAndGet() == 1) {
                throw new InputFailure(UNAVAILABLE);
            }
            return done();
        });
        try (var scheduler = new SyncScheduler(service, delay -> { throw new InterruptedException(); })) {
            var interrupted = assertThrows(ExecutionException.class, () -> await(scheduler.start(SOURCE, LIMITS)));
            assertInstanceOf(InterruptedException.class, interrupted.getCause());
            assertEquals(SourceState.Status.UNAVAILABLE, store.state(SOURCE).status());
            assertEquals(CURRENT, await(scheduler.start(SOURCE, LIMITS)).stop());
        }
    }

    @Test
    void invalidDeadlineFailsBeforeLaunchWithoutLeakingCapacityOrLock() throws Exception {
        var calls = new AtomicInteger();
        var service = service((key, cursor) -> {
            calls.incrementAndGet();
            return done();
        });
        try (var scheduler = new SyncScheduler(service, 1)) {
            var jump = Duration.between(Instant.EPOCH, Instant.MAX);
            clock.advance(jump);
            assertThrows(DateTimeException.class, () -> scheduler.start(SOURCE, LIMITS));
            assertEquals(SourceState.initial(), store.state(SOURCE));
            assertEquals(0, calls.get());
            clock.advance(jump.negated());
            assertEquals(CURRENT, await(scheduler.start(OTHER, LIMITS)).stop());
            assertEquals(CURRENT, await(scheduler.start(SOURCE, LIMITS)).stop());
            assertEquals(2, calls.get());
        }
    }

    @Test
    void limitsRequireFiniteBudgetAndPositiveWait() {
        var second = Duration.ofSeconds(1);
        assertThrows(IllegalArgumentException.class, () -> new SyncScheduler.Limits(0, second, 0, second, second));
        assertThrows(IllegalArgumentException.class, () -> new SyncScheduler.Limits(1, second, -1, second, second));
        assertThrows(IllegalArgumentException.class,
                () -> new SyncScheduler.Limits(1, Duration.ZERO, 0, second, second));
        assertThrows(IllegalArgumentException.class,
                () -> new SyncScheduler.Limits(1, second, 0, Duration.ZERO, second));
        assertThrows(IllegalArgumentException.class,
                () -> new SyncScheduler.Limits(1, second, 0, second, Duration.ofMillis(1)));
        assertThrows(IllegalArgumentException.class,
                () -> new SyncScheduler.Limits(1, Duration.ofSeconds(Long.MAX_VALUE), 0, second, second));
    }
}
