package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.CampusPlugin.Origin.DEMO;
import static org.quietcampus.core.SyncScheduler.Stop.*;

class SyncConcurrencyTest extends SyncFixture {
    private static void reached(CountDownLatch latch) throws InterruptedException {
        assertTrue(latch.await(5, TimeUnit.SECONDS), "Expected synchronization point");
    }

    @Test
    void oneOwnerAcrossSchedulersAndSinglePageButOtherAccountsAndScopesAdvance() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        Reader reader = (key, cursor) -> {
            if (key.equals(SOURCE)) {
                entered.countDown();
                reached(release);
            }
            return done(item(key, 1));
        };
        var catalog = new PluginCatalog(List.of(reader));
        var service = new SyncService(catalog, store, clock, DEMO);
        var second = new SyncService(catalog, store, clock, DEMO);
        try (var scheduler = new SyncScheduler(service); var other = new SyncScheduler(second)) {
            var work = scheduler.start(SOURCE, LIMITS);
            reached(entered);
            assertThrows(IllegalStateException.class, () -> scheduler.start(SOURCE, LIMITS));
            assertThrows(IllegalStateException.class, () -> other.start(SOURCE, LIMITS));
            assertThrows(IllegalStateException.class, () -> second.pullOnce(SOURCE));
            assertEquals(CURRENT, await(scheduler.start(OTHER, LIMITS)).stop());
            var account = new SourceKey(SOURCE.pluginId(), "second", SOURCE.scope());
            assertEquals(CURRENT, await(other.start(account, LIMITS)).stop());
            assertEquals(List.of(item(OTHER, 1)), store.items(OTHER));
            assertEquals(List.of(item(account, 1)), store.items(account));
            assertEquals(SourceState.initial(), store.state(SOURCE));
            other.cancel(SOURCE);
            release.countDown();
            assertEquals(CURRENT, await(work).stop());
            assertEquals(CURRENT, await(other.start(SOURCE, LIMITS)).stop());
        } finally {
            release.countDown();
        }
    }

    @Test
    void simultaneousStartFromIndependentSchedulersAdmitsOnlyOneOwner() throws Exception {
        var start = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var service = service((key, cursor) -> {
            calls.incrementAndGet();
            reached(release);
            return done();
        });
        try (var first = new SyncScheduler(service);
             var second = new SyncScheduler(service);
             var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var attempts = new ArrayList<Future<Optional<CompletionStage<SyncScheduler.Result>>>>();
            for (int i = 0; i < 12; i++) {
                var scheduler = i % 2 == 0 ? first : second;
                attempts.add(workers.submit(() -> {
                    reached(start);
                    try {
                        return Optional.of(scheduler.start(SOURCE, LIMITS));
                    } catch (IllegalStateException busy) {
                        return Optional.empty();
                    }
                }));
            }
            start.countDown();
            var owners = new ArrayList<CompletionStage<SyncScheduler.Result>>();
            for (var attempt : attempts) {
                attempt.get(5, TimeUnit.SECONDS).ifPresent(owners::add);
            }
            release.countDown();
            assertEquals(1, owners.size());
            assertEquals(CURRENT, await(owners.getFirst()).stop());
            assertEquals(1, calls.get());
            assertEquals(1, store.state(SOURCE).generation());
        } finally {
            release.countDown();
        }
    }

    @Test
    void activeSourceLimitRejectsExcessWithoutQueueingAndFreesCapacityAfterCancellation() throws Exception {
        var entered = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var service = service((key, cursor) -> {
            calls.incrementAndGet();
            if (key.equals(SOURCE)) {
                entered.countDown();
                new CountDownLatch(1).await();
            }
            return done();
        });
        assertThrows(IllegalArgumentException.class, () -> new SyncScheduler(service, 0));
        try (var scheduler = new SyncScheduler(service, 1)) {
            var first = scheduler.start(SOURCE, LIMITS);
            reached(entered);
            assertThrows(IllegalStateException.class, () -> scheduler.start(SOURCE, LIMITS));
            assertThrows(RejectedExecutionException.class, () -> scheduler.start(OTHER, LIMITS));
            assertEquals(1, calls.get());
            scheduler.cancel(SOURCE);
            assertEquals(CANCELLED, await(first).stop());
            assertEquals(SourceState.initial(), store.state(OTHER));
            assertEquals(CURRENT, await(scheduler.start(OTHER, LIMITS)).stop());
            assertEquals(2, calls.get());
        }
    }

    @Test
    void cancelInterruptsBackoffAndNextRunReadsLastSuccess() throws Exception {
        var waiting = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var service = service((key, cursor) -> {
            if (calls.incrementAndGet() == 1) {
                return more("a");
            }
            assertEquals(Optional.of("a"), cursor);
            if (calls.get() == 2) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            return done();
        });
        try (var scheduler = new SyncScheduler(service, delay -> {
            waiting.countDown();
            new CountDownLatch(1).await();
        })) {
            var work = scheduler.start(SOURCE, LIMITS);
            reached(waiting);
            assertThrows(IllegalStateException.class, () -> service.pullOnce(SOURCE));
            scheduler.cancel(SOURCE);
            scheduler.cancel(SOURCE);
            var result = await(work);
            assertEquals(CANCELLED, result.stop());
            assertEquals(1, result.pages());
            assertEquals(0, result.retries());
            assertEquals(SourceState.Status.UNAVAILABLE, store.state(SOURCE).status());
            assertEquals(2, calls.get());
            assertEquals(CURRENT, await(scheduler.start(SOURCE, LIMITS)).stop());
        }
    }

    @Test
    void cancellingDuringRetryCheckpointReadDoesNotCountAnUnsentRequest() throws Exception {
        var reading = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var memory = new Memory() {
            @Override
            public SourceState state(SourceKey key) {
                var state = super.state(key);
                if (state.status() == SourceState.Status.UNAVAILABLE) {
                    reading.countDown();
                    try {
                        reached(finish);
                    } catch (InterruptedException interrupted) {
                        throw new AssertionError("Interrupted checkpoint read");
                    }
                }
                return state;
            }
        };
        var calls = new AtomicInteger();
        Reader reader = (key, cursor) -> {
            calls.incrementAndGet();
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        };
        var service = new SyncService(new PluginCatalog(List.of(reader)), memory, clock, DEMO);
        try (var scheduler = new SyncScheduler(service, clock::advance)) {
            var work = scheduler.start(SOURCE, LIMITS);
            reached(reading);
            scheduler.cancel(SOURCE);
            finish.countDown();
            var result = await(work);
            assertEquals(CANCELLED, result.stop());
            assertEquals(1, calls.get());
            assertEquals(0, result.retries());
        } finally {
            finish.countDown();
        }
    }

    @Test
    void disableAndReenableCannotReviveStoppedRequestEvenIfPluginSwallowsInterrupt() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        Reader reader = (key, cursor) -> {
            if (calls.incrementAndGet() == 1) {
                entered.countDown();
                try {
                    new CountDownLatch(1).await();
                } catch (InterruptedException ignored) {
                    reached(release);
                    return more("stale", item(key, 1));
                }
            }
            return done();
        };
        try (var catalog = new PluginCatalog(List.of(reader));
             var scheduler = new SyncScheduler(new SyncService(catalog, store, clock, DEMO))) {
            var work = scheduler.start(SOURCE, LIMITS);
            reached(entered);
            catalog.disable(reader.id());
            assertThrows(IllegalStateException.class, () -> scheduler.start(SOURCE, LIMITS));
            catalog.enable(reader.id());
            assertThrows(IllegalStateException.class, () -> scheduler.start(SOURCE, LIMITS));
            release.countDown();
            assertEquals(CANCELLED, await(work).stop());
            assertEquals(SourceState.initial(), store.state(SOURCE));
            assertEquals(1, calls.get());
            assertEquals(CURRENT, await(scheduler.start(SOURCE, LIMITS)).stop());
        } finally {
            release.countDown();
        }
    }

    @Test
    void closeCancelsActiveSourcesAndRejectsNewWorkWithoutClosingService() throws Exception {
        var entered = new CountDownLatch(2);
        var service = service((key, cursor) -> {
            if (entered.getCount() > 0) {
                entered.countDown();
                new CountDownLatch(1).await();
            }
            return done();
        });
        try (var scheduler = new SyncScheduler(service)) {
            var first = scheduler.start(SOURCE, LIMITS);
            var next = scheduler.start(OTHER, LIMITS);
            reached(entered);
            scheduler.close();
            scheduler.close();
            assertEquals(CANCELLED, await(first).stop());
            assertEquals(CANCELLED, await(next).stop());
            assertThrows(IllegalStateException.class, () -> scheduler.start(SOURCE, LIMITS));
            assertEquals(SourceState.initial(), store.state(OTHER));
            assertEquals(SourceState.Status.CURRENT, service.pullOnce(SOURCE).status());
        }
    }

    @Test
    void cancellationLetsTransactionFinishAndPublishesOnlyCommittedPage() throws Exception {
        var writing = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var memory = new Memory() {
            @Override
            public void commit(SourceKey source, SourceState next, List<RawItem> items) {
                writing.countDown();
                try {
                    reached(finish);
                } catch (InterruptedException interrupted) {
                    throw new AssertionError("Interrupted transaction");
                }
                super.commit(source, next, items);
            }
        };
        Reader reader = (key, cursor) -> more("a");
        var service = new SyncService(new PluginCatalog(List.of(reader)), memory, clock, DEMO);
        var signals = new AtomicInteger();
        service.subscribe(event -> signals.incrementAndGet());
        try (var scheduler = new SyncScheduler(service)) {
            var work = scheduler.start(SOURCE, LIMITS);
            reached(writing);
            scheduler.cancel(SOURCE);
            assertEquals(0, signals.get());
            finish.countDown();
            var result = await(work);
            assertEquals(CANCELLED, result.stop());
            assertEquals(1, result.pages());
            assertEquals(2, signals.get());
            assertEquals(Optional.of("a"), memory.state(SOURCE).cursor());
        } finally {
            finish.countDown();
        }
    }

    @Test
    void realTimerStopsBlockingInputEvenWithFrozenBusinessClock() throws Exception {
        var limits = new SyncScheduler.Limits(2, Duration.ofMillis(250), 0,
                Duration.ofSeconds(1), Duration.ofSeconds(1));
        var service = service((key, cursor) -> {
            new CountDownLatch(1).await();
            throw new AssertionError();
        });
        try (var scheduler = new SyncScheduler(service)) {
            var result = await(scheduler.start(SOURCE, limits));
            assertEquals(TIME_LIMIT, result.stop());
            assertTrue(result.lastCommit().isEmpty());
            assertEquals(SourceState.initial(), store.state(SOURCE));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void ignoringInterruptCannotDelayDeadlineReuseSourceOrCommitLateData(boolean close) throws Exception {
        var waiting = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        Reader reader = (key, cursor) -> {
            switch (calls.incrementAndGet()) {
                case 1 -> { return more("a", item(key, 1)); }
                case 2 -> throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
                case 3 -> {
                    waiting.countDown();
                    // 模拟无法立即退出的外部调用，直至测试显式释放才返回迟到数据。
                    try {
                        reached(release);
                    } catch (InterruptedException ignored) {
                        reached(release);
                    }
                    return done(item(key, 2));
                }
                default -> {
                    assertEquals(Optional.of("a"), cursor);
                    return done(item(key, 3));
                }
            }
        };
        var catalog = new PluginCatalog(List.of(reader));
        var service = new SyncService(catalog, store, clock, DEMO);
        var limit = new SyncScheduler.Limits(4, Duration.ofSeconds(1), 1,
                Duration.ofMillis(1), Duration.ofMillis(1));
        try (var scheduler = new SyncScheduler(service, 1)) {
            var work = scheduler.start(SOURCE, limit);
            reached(waiting);
            if (close) {
                scheduler.close();
            }
            var result = await(work);
            assertEquals(close ? CANCELLED : TIME_LIMIT, result.stop());
            assertEquals(1, result.pages());
            assertEquals(1, result.retries());
            assertEquals(Optional.of(store.state(SOURCE)), result.lastCommit());
            assertEquals(SourceState.Status.UNAVAILABLE, store.state(SOURCE).status());
            assertThrows(IllegalStateException.class, () -> service.pullOnce(SOURCE));
            var released = catalog.whenReleased(SOURCE).toCompletableFuture();
            assertFalse(released.isDone());
            assertTrue(catalog.whenReleased(OTHER).toCompletableFuture().isDone());
            if (!close) {
                assertThrows(RejectedExecutionException.class, () -> scheduler.start(OTHER, limit));
            }
            release.countDown();
            released.get(5, TimeUnit.SECONDS);
            assertTrue(catalog.whenReleased(SOURCE).toCompletableFuture().isDone());
            assertEquals(List.of(item(SOURCE, 1)), store.items(SOURCE));
            assertEquals(2, store.state(SOURCE).generation());
            assertEquals(SourceState.Status.CURRENT, service.pullOnce(SOURCE).status());
            assertEquals(List.of(item(SOURCE, 3)), store.items(SOURCE));
        } finally {
            release.countDown();
        }
    }
}
