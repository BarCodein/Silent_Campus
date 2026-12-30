package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.CampusPlugin.Origin.DEMO;
import static org.quietcampus.core.SourceState.Status.*;
import static org.quietcampus.core.SyncEvent.Kind.*;

class SyncEventTest extends SyncFixture {
    private final List<SyncEvent> events = new ArrayList<>();

    @Test
    void observesOnlyCommittedDataAndChangesAcrossSuccessFailureAndRecovery() throws Exception {
        var calls = new AtomicInteger();
        var service = service((key, cursor) -> switch (calls.incrementAndGet()) {
            case 1 -> more("first-marker", item(key, 1));
            case 2 -> more("second-marker", item(key, 1));
            case 3, 4 -> throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            default -> done();
        });
        service.subscribe(event -> {
            assertEquals(event.generation(), store.state(event.source()).generation());
            assertEquals(event.status(), store.state(event.source()).status());
            assertEquals(List.of(item(event.source(), 1)), store.items(event.source()));
            assertFalse(event.toString().contains(SOURCE.account()));
            assertFalse(event.toString().contains(SOURCE.scope()));
            assertFalse(event.toString().contains("marker"));
            assertFalse(event.toString().contains("样本"));
            events.add(event);
        });
        try (var scheduler = new SyncScheduler(service)) {
            assertEquals(SyncScheduler.Stop.LOGIN_REQUIRED, await(scheduler.start(SOURCE, LIMITS)).stop());
            assertEquals(LOGIN_REQUIRED, service.pullOnce(SOURCE).status());
            assertEquals(SyncScheduler.Stop.CURRENT, await(scheduler.start(SOURCE, LIMITS)).stop());
        }
        assertEquals(List.of(
                new SyncEvent(PAGE_COMMITTED, SOURCE, 1, NEVER, MORE),
                new SyncEvent(STATUS_CHANGED, SOURCE, 1, NEVER, MORE),
                new SyncEvent(PAGE_COMMITTED, SOURCE, 2, MORE, MORE),
                new SyncEvent(STATUS_CHANGED, SOURCE, 3, MORE, LOGIN_REQUIRED),
                new SyncEvent(PAGE_COMMITTED, SOURCE, 5, LOGIN_REQUIRED, CURRENT),
                new SyncEvent(STATUS_CHANGED, SOURCE, 5, LOGIN_REQUIRED, CURRENT)
        ), events);
    }

    @Test
    void observerExceptionDoesNotInvalidateCommitOrBlockOtherObserversAndHandlesAreIndependent()
            throws Exception {
        var service = service((key, cursor) -> done(item(key, 1)));
        var broken = service.subscribe(event -> { throw new IllegalStateException("sample"); });
        Consumer<SyncEvent> sink = events::add;
        var first = service.subscribe(sink);
        var second = service.subscribe(sink);
        assertEquals(CURRENT, service.pullOnce(SOURCE).status());
        assertEquals(List.of(item(SOURCE, 1)), store.items(SOURCE));
        assertEquals(4, events.size());
        broken.close();
        first.close();
        first.close();
        service.pullOnce(SOURCE);
        assertEquals(5, events.size());
        second.close();
        service.pullOnce(SOURCE);
        assertEquals(5, events.size());
        assertEquals(3, store.state(SOURCE).generation());
    }

    @Test
    void disablingFromCommitCallbackKeepsBothSignalsAndRequiresExplicitResume() throws Exception {
        var calls = new AtomicInteger();
        Reader reader = (key, cursor) -> {
            if (calls.incrementAndGet() == 1) {
                return more("resume", item(key, 1));
            }
            assertEquals(Optional.of("resume"), cursor);
            return done(item(key, 2));
        };
        try (var catalog = new PluginCatalog(List.of(reader))) {
            var service = new SyncService(catalog, store, clock, DEMO);
            service.subscribe(event -> {
                if (event.kind() == PAGE_COMMITTED && event.status() == MORE) {
                    catalog.disable(reader.id());
                    catalog.enable(reader.id());
                }
            });
            service.subscribe(events::add);
            try (var scheduler = new SyncScheduler(service)) {
                var cancelled = await(scheduler.start(SOURCE, LIMITS));
                assertEquals(SyncScheduler.Stop.CANCELLED, cancelled.stop());
                assertEquals(1, cancelled.pages());
                assertEquals(1, calls.get());
                assertEquals(List.of(item(SOURCE, 1)), store.items(SOURCE));
                assertEquals(List.of(new SyncEvent(PAGE_COMMITTED, SOURCE, 1, NEVER, MORE),
                        new SyncEvent(STATUS_CHANGED, SOURCE, 1, NEVER, MORE)), events);
                assertEquals(SyncScheduler.Stop.CURRENT, await(scheduler.start(SOURCE, LIMITS)).stop());
                assertEquals(2, calls.get());
                assertEquals(List.of(item(SOURCE, 2)), store.items(SOURCE));
            }
        }
    }

    @Test
    void closingRegistrationWhilePublishingSkipsPendingDeliveryButAllowsResubscribe() throws Exception {
        var service = service((key, cursor) -> done());
        var previous = new AtomicReference<SyncService.Registration>();
        try (var first = service.subscribe(event -> previous.get().close())) {
            previous.set(service.subscribe(events::add));
            service.pullOnce(SOURCE);
            assertTrue(events.isEmpty());
        }
        try (var second = service.subscribe(events::add)) {
            service.pullOnce(SOURCE);
            assertEquals(List.of(new SyncEvent(PAGE_COMMITTED, SOURCE, 2, CURRENT, CURRENT)), events);
        }
    }

    @Test
    void rejectedSuccessAndFailureWritesSendNoSignalAndDoNotRetryStorage() throws Exception {
        var attempts = new AtomicInteger();
        var memory = new Memory() {
            @Override
            public void commit(SourceKey source, SourceState next, List<RawItem> items) {
                if (attempts.incrementAndGet() <= 2) {
                    throw new ConcurrentModificationException();
                }
                super.commit(source, next, items);
            }
        };
        Reader reader = (key, cursor) -> {
            if (attempts.get() == 1) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            return done();
        };
        var service = new SyncService(new PluginCatalog(List.of(reader)), memory, clock, DEMO);
        service.subscribe(events::add);
        try (var scheduler = new SyncScheduler(service)) {
            for (int i = 0; i < 2; i++) {
                var rejected = assertThrows(ExecutionException.class, () -> await(scheduler.start(SOURCE, LIMITS)));
                assertInstanceOf(ConcurrentModificationException.class, rejected.getCause());
                assertTrue(events.isEmpty());
                assertEquals(SourceState.initial(), memory.state(SOURCE));
            }
            assertEquals(SyncScheduler.Stop.CURRENT, await(scheduler.start(SOURCE, LIMITS)).stop());
            assertEquals(2, events.size());
        }
    }

    @Test
    void invalidOrInterruptedPageCannotEmitSuccess() throws Exception {
        var calls = new AtomicInteger();
        var service = service((key, cursor) -> switch (calls.incrementAndGet()) {
            case 1 -> done(item(OTHER, 1));
            case 2 -> throw new InterruptedException();
            default -> throw new IllegalArgumentException("malformed");
        });
        service.subscribe(events::add);
        assertEquals(INVALID_DATA, service.pullOnce(SOURCE).status());
        assertThrows(InterruptedException.class, () -> service.pullOnce(SOURCE));
        assertEquals(INVALID_DATA, service.pullOnce(SOURCE).status());
        assertEquals(List.of(new SyncEvent(STATUS_CHANGED, SOURCE, 1, NEVER, INVALID_DATA)), events);
    }
}
