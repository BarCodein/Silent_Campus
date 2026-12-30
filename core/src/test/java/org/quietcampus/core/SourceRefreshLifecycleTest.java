package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.core.SyncScheduler.Result;

import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.CampusPlugin.Origin.DEMO;
import static org.quietcampus.core.SyncEvent.Kind.PAGE_COMMITTED;
import static org.quietcampus.core.SyncScheduler.Stop.*;

class SourceRefreshLifecycleTest extends SyncFixture {
    private final AtomicInteger calls = new AtomicInteger();
    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);

    private static void reached(CountDownLatch latch) throws InterruptedException {
        assertTrue(latch.await(5, TimeUnit.SECONDS), "Missing synchronization point");
    }

    @Test
    void requestingFromCommitCallbacksMergesWithPendingAndCompletesBeforeDependentCallbackReturns()
            throws Exception {
        var service = service((source, cursor) -> {
            if (calls.incrementAndGet() == 1) {
                entered.countDown();
                reached(release);
            }
            return done();
        });
        var observed = new AtomicReference<CompletionStage<Result>>();
        try (var scheduler = new SyncScheduler(service);
             var refresh = new SourceRefresh(scheduler, SOURCE, LIMITS);
             var events = service.subscribe(event -> {
                 if (event.kind() == PAGE_COMMITTED && event.generation() == 1) {
                     observed.set(refresh.request());
                 }
             })) {
            var first = refresh.request();
            reached(entered);
            var pending = refresh.request();
            var dependsOnNext = first.thenApply(result -> pending.toCompletableFuture().join());
            release.countDown();
            assertEquals(2, await(dependsOnNext).lastCommit().orElseThrow().generation());
            assertSame(pending, observed.get());
            assertEquals(2, calls.get());
        } finally {
            release.countDown();
        }
    }

    @Test
    void completionCallbackCanRequestAgainAndCloseWithoutLeavingAThirdRound() throws Exception {
        var service = service((source, cursor) -> {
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
            var reentrant = first.thenCompose(result -> refresh.request()).thenApply(result -> {
                refresh.close();
                return result;
            });
            release.countDown();
            assertEquals(2, await(reentrant).lastCommit().orElseThrow().generation());
            assertEquals(2, calls.get());
            var rejected = assertThrows(ExecutionException.class, () -> await(refresh.request()));
            assertInstanceOf(IllegalStateException.class, rejected.getCause());
        } finally {
            release.countDown();
        }
    }

    @Test
    void closeFromCommitListenerKeepsCommittedPageAndWithdrawsWaitingSignals() throws Exception {
        var service = service((source, cursor) -> {
            calls.incrementAndGet();
            entered.countDown();
            reached(release);
            return more("a", item(source, 1));
        });
        try (var scheduler = new SyncScheduler(service);
             var refresh = new SourceRefresh(scheduler, SOURCE, LIMITS);
             var events = service.subscribe(event -> refresh.close())) {
            var first = refresh.request();
            reached(entered);
            var pending = refresh.request();
            var observesFirst = pending.thenApply(ignored -> first.toCompletableFuture().join());
            release.countDown();
            var actual = await(observesFirst);
            assertEquals(CANCELLED, actual.stop());
            assertEquals(1, actual.pages());
            assertEquals(CANCELLED, await(pending).stop());
            assertEquals(0, await(pending).pages());
            assertEquals(1, calls.get());
            assertEquals(List.of(item(SOURCE, 1)), store.items(SOURCE));
        } finally {
            release.countDown();
        }
    }

    @Test
    void disablingAtCommitRejectsHandoffWithoutChangingSuccessfulResultOrRetrying() throws Exception {
        Reader reader = (source, cursor) -> {
            calls.incrementAndGet();
            entered.countDown();
            reached(release);
            return done();
        };
        try (var catalog = new PluginCatalog(List.of(reader))) {
            var service = new SyncService(catalog, store, clock, DEMO);
            try (var scheduler = new SyncScheduler(service);
                 var refresh = new SourceRefresh(scheduler, SOURCE, LIMITS);
                 var events = service.subscribe(event -> {
                     if (event.generation() == 1) {
                         catalog.disable(reader.id());
                     }
                 })) {
                var first = refresh.request();
                reached(entered);
                var pending = refresh.request();
                var handled = pending.handle((result, error) -> first.toCompletableFuture().join());
                release.countDown();
                assertEquals(CURRENT, await(handled).stop());
                var rejected = assertThrows(ExecutionException.class, () -> await(pending));
                assertInstanceOf(IllegalStateException.class, rejected.getCause());
                assertEquals(1, calls.get());
                catalog.enable(reader.id());
                assertEquals(CURRENT, await(refresh.request()).stop());
                assertEquals(2, calls.get());
            }
        } finally {
            release.countDown();
        }
    }

    @Test
    void staleCancelHandleCannotInterruptNewOwnerOfSameSource() throws Exception {
        var service = service((source, cursor) -> {
            if (calls.incrementAndGet() == 2) {
                entered.countDown();
                reached(release);
            }
            return done();
        });
        try (var scheduler = new SyncScheduler(service)) {
            var old = scheduler.startOwned(SOURCE, LIMITS);
            assertEquals(CURRENT, await(old.result()).stop());
            var replacement = scheduler.start(SOURCE, LIMITS);
            reached(entered);
            old.cancel().run();
            release.countDown();
            assertEquals(CURRENT, await(replacement).stop());
            assertEquals(2, calls.get());
        } finally {
            release.countDown();
        }
    }

    @Test
    void closingOneSourceDoesNotCancelOtherSourcesSharingScheduler() throws Exception {
        var bothEntered = new CountDownLatch(2);
        var service = service((source, cursor) -> {
            bothEntered.countDown();
            reached(release);
            return done(item(source, 1));
        });
        try (var scheduler = new SyncScheduler(service);
             var first = new SourceRefresh(scheduler, SOURCE, LIMITS);
             var second = new SourceRefresh(scheduler, OTHER, LIMITS)) {
            var cancelled = first.request();
            var continuing = second.request();
            reached(bothEntered);
            first.close();
            assertEquals(CANCELLED, await(cancelled).stop());
            release.countDown();
            assertEquals(CURRENT, await(continuing).stop());
            assertEquals(SourceState.initial(), store.state(SOURCE));
            assertEquals(1, store.state(OTHER).generation());
        } finally {
            release.countDown();
        }
    }
}
