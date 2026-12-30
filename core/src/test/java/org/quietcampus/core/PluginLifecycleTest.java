package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.PushInput;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.CampusPlugin.Origin.DEMO;
import static org.quietcampus.api.CampusPlugin.Origin.LIVE;
import static org.quietcampus.api.InputFailure.Reason.INVALID_DATA;
import static org.quietcampus.api.InputFailure.Reason.UNAVAILABLE;

class PluginLifecycleTest extends SyncFixture {
    private static final class Channel implements PullInput, PushInput, ActionOutput {
        private final String id;
        int pulls;
        int opens;
        int closes;
        Consumer<RawItem> sink;
        Consumer<InputFailure> failure;
        Runnable duringSetup = () -> {};
        boolean rejectSetup;
        boolean missingHandle;
        boolean rejectClose;

        Channel(String id) { this.id = id; }
        public String id() { return id; }
        public Origin origin() { return LIVE; }
        public int apiMajor() { return API_MAJOR; }
        public Set<String> supportedActions() { throw new AssertionError("Output queried"); }
        public Outcome execute(Request request) { throw new AssertionError("Output executed"); }

        public Page pull(SourceKey source, Optional<String> cursor) {
            pulls++;
            return done();
        }

        public Subscription subscribe(SourceKey source, Consumer<RawItem> onItem,
                                      Consumer<InputFailure> onFailure) throws InputFailure {
            opens++;
            sink = onItem;
            failure = onFailure;
            duringSetup.run();
            if (rejectSetup) {
                throw new InputFailure(UNAVAILABLE);
            }
            if (missingHandle) {
                return null;
            }
            return () -> {
                closes++;
                if (rejectClose) {
                    throw new IllegalStateException();
                }
            };
        }
    }

    private final Channel channel = new Channel(SOURCE.pluginId());
    private final PluginCatalog catalog = new PluginCatalog(List.of(channel,
            new PluginCatalogTest.Reader("demo", 1), new PluginCatalogTest.Writer(), new PluginCatalogTest.Stream()));
    private final SyncService live = new SyncService(catalog, store, clock, LIVE);
    private final String id = channel.id();
    private final List<RawItem> items = new ArrayList<>();
    private final List<InputFailure.Reason> failures = new ArrayList<>();

    private PushInput.Subscription open() throws Exception {
        return catalog.subscribe(SOURCE, LIVE, items::add, error -> failures.add(error.reason()));
    }

    @Test
    void snapshotIsReadOnlyAndDoesNotActivateLiveInputsOrOutputs() throws Exception {
        var snapshot = catalog.capabilities();
        assertEquals(new PluginCatalog.Capabilities(LIVE, true, true, true, false), snapshot.get(id));
        assertEquals(new PluginCatalog.Capabilities(DEMO, true, false, false, true), snapshot.get("demo"));
        assertEquals(new PluginCatalog.Capabilities(LIVE, false, false, true, false), snapshot.get("writer"));
        assertEquals(new PluginCatalog.Capabilities(LIVE, false, true, true, false), snapshot.get("stream"));
        assertThrows(UnsupportedOperationException.class, snapshot::clear);
        assertThrows(IllegalStateException.class, this::open);
        assertThrows(IllegalStateException.class, () -> live.pullOnce(SOURCE));
        assertEquals(0, channel.opens);
        assertEquals(0, channel.pulls);
        catalog.enable(id);
        catalog.enable(id);
        assertFalse(snapshot.get(id).enabled());
        assertTrue(catalog.capabilities().get(id).enabled());
        assertThrows(IllegalArgumentException.class, () -> catalog.subscribe(SOURCE, DEMO, items::add, e -> {}));
        assertThrows(IllegalArgumentException.class, () -> catalog.requirePull(id, DEMO));
        assertEquals(SourceState.Status.CURRENT, live.pullOnce(SOURCE).status());
        catalog.disable(id);
        assertThrows(IllegalStateException.class, () -> live.pullOnce(SOURCE));
        assertEquals(1, channel.pulls);
        assertTrue(catalog.capabilities().get("demo").enabled());
    }

    @Test
    void disablingDuringSinglePageCheckpointReadStopsPluginBeforeInvocation() throws Exception {
        catalog.enable(id);
        var memory = new Memory() {
            @Override
            public SourceState state(SourceKey source) {
                catalog.disable(id);
                return super.state(source);
            }
        };
        var singlePage = new SyncService(catalog, memory, clock, LIVE);
        assertThrows(InterruptedException.class, () -> singlePage.pullOnce(SOURCE));
        assertEquals(0, channel.pulls);
        assertTrue(catalog.whenReleased(SOURCE).toCompletableFuture().isDone());
        catalog.enable(id);
        assertEquals(SourceState.Status.CURRENT, live.pullOnce(SOURCE).status());
        assertEquals(1, channel.pulls);
    }

    @Test
    void rejectsForeignItemsAndSilencesBothCallbacksAcrossReenable() throws Exception {
        catalog.enable(id);
        var first = open();
        var oldSink = channel.sink;
        var oldFailure = channel.failure;
        oldSink.accept(item(SOURCE, 1));
        oldSink.accept(item(OTHER, 2));
        oldSink.accept(null);
        oldFailure.accept(null);
        oldFailure.accept(new InputFailure(UNAVAILABLE));
        catalog.disable(id);
        catalog.disable(id);
        first.close();
        assertEquals(1, channel.closes);
        catalog.enable(id);
        var second = open();
        oldSink.accept(item(SOURCE, 3));
        oldFailure.accept(new InputFailure(UNAVAILABLE));
        channel.sink.accept(item(SOURCE, 4));
        second.close();
        second.close();
        channel.sink.accept(item(SOURCE, 5));
        assertEquals(List.of(item(SOURCE, 1), item(SOURCE, 4)), items);
        assertEquals(List.of(INVALID_DATA, INVALID_DATA, INVALID_DATA, UNAVAILABLE), failures);
        assertEquals(2, channel.closes);
    }

    @Test
    void failedOrRevokedSetupDoesNotLeaveCallbacksOrHandles() throws Exception {
        catalog.enable(id);
        channel.rejectSetup = true;
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, this::open).reason());
        channel.sink.accept(item(SOURCE, 1));
        channel.rejectSetup = false;
        channel.duringSetup = () -> {
            catalog.disable(id);
            catalog.enable(id);
        };
        assertThrows(InterruptedException.class, this::open);
        channel.sink.accept(item(SOURCE, 2));
        channel.duringSetup = () -> {};
        open();
        catalog.close();
        assertEquals(2, channel.closes);
        assertTrue(items.isEmpty());
        assertThrows(IllegalStateException.class, () -> catalog.enable(id));
        assertThrows(IllegalStateException.class, this::open);
    }

    @Test
    void missingHandleIsInvalidDataAndCannotKeepDelivering() {
        catalog.enable(id);
        channel.missingHandle = true;
        assertEquals(INVALID_DATA, assertThrows(InputFailure.class, this::open).reason());
        channel.sink.accept(item(SOURCE, 1));
        channel.failure.accept(new InputFailure(UNAVAILABLE));
        assertTrue(items.isEmpty());
        assertTrue(failures.isEmpty());
        catalog.disable(id);
        assertEquals(0, channel.closes);
    }

    @Test
    void interruptedSetupClosesLateHandleAndPreservesCleanupFailure() throws Exception {
        catalog.enable(id);
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var before = workers.submit(() -> {
                Thread.currentThread().interrupt();
                return open();
            });
            var first = assertThrows(ExecutionException.class, () -> before.get(5, TimeUnit.SECONDS));
            assertInstanceOf(InterruptedException.class, first.getCause());
            assertEquals(0, channel.opens);
            channel.duringSetup = () -> Thread.currentThread().interrupt();
            channel.rejectClose = true;
            var late = workers.submit(this::open);
            var second = assertThrows(ExecutionException.class, () -> late.get(5, TimeUnit.SECONDS));
            assertInstanceOf(InterruptedException.class, second.getCause());
            assertEquals(1, second.getCause().getSuppressed().length);
            assertEquals(1, channel.opens);
            assertEquals(1, channel.closes);
            channel.sink.accept(item(SOURCE, 1));
            assertTrue(items.isEmpty());
        }
        catalog.close();
        assertEquals(1, channel.closes);
    }

    @Test
    void disableWhileOpeningAnotherHandleClosesBothButKeepsOtherPluginAlive() throws Exception {
        var other = new Channel("independent");
        var otherKey = new SourceKey(other.id(), SOURCE.account(), SOURCE.scope());
        var started = new CompletableFuture<Void>();
        var finish = new CompletableFuture<Void>();
        try (var plugins = new PluginCatalog(List.of(channel, other));
             var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            plugins.enable(id);
            plugins.enable(other.id());
            plugins.subscribe(SOURCE, LIVE, items::add, e -> fail());
            var oldSink = channel.sink;
            plugins.subscribe(otherKey, LIVE, items::add, e -> fail());
            channel.duringSetup = () -> {
                started.complete(null);
                finish.orTimeout(5, TimeUnit.SECONDS).join();
            };
            var late = workers.submit(() -> plugins.subscribe(OTHER, LIVE, items::add, e -> fail()));
            try {
                started.get(5, TimeUnit.SECONDS);
                plugins.disable(id);
                assertEquals(1, channel.closes);
                plugins.enable(id);
                oldSink.accept(item(SOURCE, 1));
                channel.sink.accept(item(OTHER, 2));
                other.sink.accept(item(otherKey, 3));
                assertEquals(List.of(item(otherKey, 3)), items);
                assertEquals(0, other.closes);
            } finally {
                finish.complete(null);
            }
            var stopped = assertThrows(ExecutionException.class, () -> late.get(5, TimeUnit.SECONDS));
            assertInstanceOf(InterruptedException.class, stopped.getCause());
            assertEquals(2, channel.closes);
        }
        assertEquals(1, other.closes);
        assertEquals(2, channel.closes);
    }

    @Test
    void closesAllHandlesEvenWhenOneThrows() throws Exception {
        catalog.enable(id);
        var first = open();
        open();
        channel.rejectClose = true;
        assertEquals(2, assertThrows(IllegalStateException.class, catalog::close).getSuppressed().length);
        first.close();
        catalog.close();
        assertEquals(2, channel.closes);
        assertTrue(catalog.capabilities().values().stream().noneMatch(PluginCatalog.Capabilities::enabled));
    }
}
