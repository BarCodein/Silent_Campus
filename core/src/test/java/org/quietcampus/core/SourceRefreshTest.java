package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.core.SyncScheduler.Result;
import org.quietcampus.core.SyncScheduler.Stop;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.CampusPlugin.Origin.DEMO;
import static org.quietcampus.core.SyncScheduler.Stop.*;

class SourceRefreshTest extends SyncFixture {
    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final AtomicInteger calls = new AtomicInteger();

    private static void reached(CountDownLatch latch) throws InterruptedException {
        assertTrue(latch.await(5, TimeUnit.SECONDS), "Missing synchronization point");
    }

    private static Throwable failure(CompletionStage<Result> stage) {
        return assertThrows(ExecutionException.class, () -> await(stage)).getCause();
    }

    @Test
    void concurrentSignalsShareOnePendingStageAndNewSignalsDuringHandoffGetTheNextRound() throws Exception {
        var second = new CountDownLatch(1);
        var finishSecond = new CountDownLatch(1);
        var service = service((key, cursor) -> {
            int call = calls.incrementAndGet();
            assertEquals(call == 1 ? Optional.empty() : Optional.of("p" + (call - 1)), cursor);
            if (call == 1) {
                entered.countDown();
                reached(release);
            } else if (call == 2) {
                second.countDown();
                reached(finishSecond);
            }
            return new PullInput.Page(List.of(item(key, call)), Optional.of("p" + call), false);
        });
        try (var scheduler = new SyncScheduler(service);
             var refresh = new SourceRefresh(scheduler, SOURCE, LIMITS);
             var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = refresh.request();
            reached(entered);
            var pending = refresh.request();
            assertNotSame(first, pending);
            var requests = new ArrayList<Future<CompletionStage<Result>>>();
            for (int i = 0; i < 100; i++) {
                requests.add(workers.submit(refresh::request));
            }
            for (var request : requests) {
                assertSame(pending, request.get(5, TimeUnit.SECONDS));
            }
            assertEquals(1, calls.get());
            assertTrue(pending.toCompletableFuture().cancel(false));
            assertFalse(pending.toCompletableFuture().isDone());
            release.countDown();
            reached(second);
            assertEquals(1, await(first).lastCommit().orElseThrow().generation());
            var third = refresh.request();
            assertNotSame(pending, third);
            assertSame(third, refresh.request());
            finishSecond.countDown();
            assertEquals(2, await(pending).lastCommit().orElseThrow().generation());
            assertEquals(3, await(third).lastCommit().orElseThrow().generation());
            assertEquals(3, calls.get());
            assertEquals(List.of(item(SOURCE, 3)), store.items(SOURCE));
        } finally {
            release.countDown();
            finishSecond.countDown();
        }
    }

    @ParameterizedTest
    @EnumSource(value = Stop.class, mode = EnumSource.Mode.EXCLUDE, names = "CURRENT")
    void everyNonCurrentOutcomeIsSharedWithoutStartingAnotherRound(Stop stop) throws Exception {
        var limits = new SyncScheduler.Limits(1, Duration.ofSeconds(30), 0,
                Duration.ofMillis(1), Duration.ofMillis(2));
        var service = service((key, cursor) -> {
            calls.incrementAndGet();
            entered.countDown();
            reached(release);
            return switch (stop) {
                case PAGE_LIMIT -> more("later", item(key, 1));
                case TIME_LIMIT -> {
                    clock.advance(limits.maxDuration());
                    yield done();
                }
                case LOGIN_REQUIRED -> throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
                case INVALID_DATA -> done(item(OTHER, 1));
                case RETRY_LIMIT -> throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
                default -> throw new AssertionError("Expected cancellation");
            };
        });
        try (var scheduler = new SyncScheduler(service);
             var refresh = new SourceRefresh(scheduler, SOURCE, limits)) {
            var first = refresh.request();
            reached(entered);
            var pending = refresh.request();
            assertSame(pending, refresh.request());
            if (stop == CANCELLED) {
                scheduler.cancel(SOURCE);
            } else {
                release.countDown();
            }
            var outcome = await(first);
            assertEquals(stop, outcome.stop());
            assertSame(outcome, await(pending));
            assertEquals(1, calls.get());
        } finally {
            release.countDown();
        }
    }

    @Test
    void writeFailureReachesBothStagesAndRequiresExplicitRestart() throws Exception {
        var unavailable = new IllegalStateException("Storage unavailable");
        var memory = new Memory() {
            @Override
            public void commit(SourceKey source, SourceState next, List<RawItem> items) {
                if (calls.get() == 1) {
                    throw unavailable;
                }
                super.commit(source, next, items);
            }
        };
        Reader reader = (key, cursor) -> {
            calls.incrementAndGet();
            entered.countDown();
            reached(release);
            return done();
        };
        var service = new SyncService(new PluginCatalog(List.of(reader)), memory, clock, DEMO);
        try (var scheduler = new SyncScheduler(service);
             var refresh = new SourceRefresh(scheduler, SOURCE, LIMITS)) {
            var first = refresh.request();
            reached(entered);
            var pending = refresh.request();
            release.countDown();
            assertSame(unavailable, failure(pending));
            assertSame(unavailable, failure(first));
            assertEquals(1, calls.get());
            assertEquals(SourceState.initial(), memory.state(SOURCE));
            assertEquals(CURRENT, await(refresh.request()).stop());
            assertEquals(2, calls.get());
        } finally {
            release.countDown();
        }
    }

    @Test
    void closeWithdrawsPendingSignalsAndOnlyCancelsItsOwnActivePull() throws Exception {
        var service = service((key, cursor) -> {
            if (calls.incrementAndGet() == 1) {
                entered.countDown();
                reached(release);
            }
            return done();
        });
        try (var scheduler = new SyncScheduler(service);
             var refresh = new SourceRefresh(scheduler, SOURCE, LIMITS)) {
            var first = refresh.request();
            reached(entered);
            var pending = refresh.request();
            refresh.close();
            refresh.close();
            assertEquals(new Result(CANCELLED, 0, 0, Optional.empty()), await(pending));
            assertEquals(CANCELLED, await(first).stop());
            assertInstanceOf(IllegalStateException.class, failure(refresh.request()));
            assertEquals(1, calls.get());
            assertEquals(SourceState.initial(), store.state(SOURCE));
            assertEquals(CURRENT, await(scheduler.start(SOURCE, LIMITS)).stop());
        } finally {
            release.countDown();
        }
    }

    @Test
    void externallyBusyAndFullSchedulerRejectWithoutCancellingTheOwnerOrLeakingSignals() throws Exception {
        var service = service((key, cursor) -> {
            calls.incrementAndGet();
            entered.countDown();
            reached(release);
            return done();
        });
        try (var scheduler = new SyncScheduler(service, 1);
             var same = new SourceRefresh(scheduler, SOURCE, LIMITS);
             var other = new SourceRefresh(scheduler, OTHER, LIMITS)) {
            var direct = scheduler.start(SOURCE, LIMITS);
            reached(entered);
            assertInstanceOf(IllegalStateException.class, failure(same.request()));
            assertInstanceOf(RejectedExecutionException.class, failure(other.request()));
            same.close();
            release.countDown();
            assertEquals(CURRENT, await(direct).stop());
            assertEquals(1, calls.get());
            assertEquals(CURRENT, await(other.request()).stop());
            assertEquals(2, calls.get());
        } finally {
            release.countDown();
        }
    }
}
