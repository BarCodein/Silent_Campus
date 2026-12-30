package org.quietcampus.dingtalk;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.quietcampus.domain.SourceKey;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class DwsEventsLifecycleTest {
    private static final SourceKey A = new SourceKey("dingtalk", "local", "a");
    private static final SourceKey B = new SourceKey("dingtalk", "local", "b");
    private static final SourceKey C = new SourceKey("dingtalk", "local", "c");
    private static final DwsBinding GROUP = new DwsBinding("campus", "test", DwsBinding.Kind.GROUP, "a", "a");
    private static final DwsBinding OTHER = new DwsBinding("campus", "test", DwsBinding.Kind.GROUP, "b", "b");
    private static final DwsBinding DIRECT = new DwsBinding("campus", "test", DwsBinding.Kind.DIRECT, "peer", "c");

    public static void main(String[] args) throws IOException {
        if (!args[0].equals("no-ready")) {
            System.err.println("[event] ready event_key=" + args[2] + " subscribe_id=temporary");
        }
        System.out.println("{\"conversation_id\":\"" + args[1]
                + "\",\"sender_open_dingtalk_id\":\"peer\",\"event_id\":\"e\",\"message_id\":\"m\"}");
        System.out.flush();
        if (args[0].equals("stay")) System.in.read();
    }

    private static Process child(DwsBinding binding, String mode) throws IOException {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
        String executable = (Files.isRegularFile(java) ? java : java.resolveSibling("java")).toString();
        String classes = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        return new ProcessBuilder(executable, "-cp", classes, DwsEventsLifecycleTest.class.getName(),
                mode, binding.conversationId(), DwsEvents.arguments(binding).get(2)).start();
    }

    private static void awaitState(DwsEvents events, SourceKey source, DwsEvents.State expected) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (events.state(source) != expected && System.nanoTime() < end) Thread.sleep(10);
        assertEquals(expected, events.state(source));
    }

    private static final class Control implements DwsEventLease.Control {
        private final AtomicBoolean active = new AtomicBoolean();
        private final List<List<String>> calls = new CopyOnWriteArrayList<>();
        private final CountDownLatch preview = new CountDownLatch(1);
        private final CountDownLatch proceed = new CountDownLatch(1);
        private final AtomicInteger stopped = new AtomicInteger();
        private volatile Process consumer;
        private volatile boolean blocked;

        @Override public DwsHistoryReader.Reply run(List<String> args) throws InterruptedException {
            calls.add(args);
            if (args.get(1).equals("status")) {
                var own = active.get()
                        ? ",{\"event_key\":\"user_im_message_receive_group\",\"subscribe_id\":\"temporary\"}" : "";
                return new DwsHistoryReader.Reply(0, """
                        {"identity":{"corp_id":"campus","user_id":"test"},"subscriptions":[
                        {"event_key":"other","subscribe_id":"untouched"}%s]}
                        """.formatted(own));
            }
            if (args.contains("--dry-run")) {
                preview.countDown();
                if (blocked && !proceed.await(10, TimeUnit.SECONDS)) throw new InterruptedException();
                return new DwsHistoryReader.Reply(0, "{\"subscribe_id\":\"temporary\"}");
            }
            active.set(false);
            stopped.incrementAndGet();
            return new DwsHistoryReader.Reply(0, "ok");
        }

        DwsEvents watcher(String mode) {
            return new DwsEvents(Map.of(A, GROUP), binding -> {
                consumer = child(binding, mode);
                active.set(true);
                return consumer;
            }, binding -> new DwsEventLease(binding, this));
        }

        void verifyReleased() {
            assertFalse(active.get());
            assertEquals(1, stopped.get());
            assertEquals(6, calls.size());
            assertTrue(calls.stream().noneMatch(c -> c.contains("--all") || c.contains("untouched")));
            assertTrue(calls.stream().filter(c -> c.contains("stop")).allMatch(c -> c.get(2).equals("temporary")));
            assertEquals(0, consumer.exitValue());
        }
    }

    @Test void exitedConsumerStillReleasesItsOwnServerLeaseBeforeBackoff() throws Exception {
        var control = new Control();
        var signals = new LinkedBlockingQueue<SourceKey>();
        try (var events = control.watcher("exit")) {
            events.start(A, signals::add);
            assertEquals(A, signals.poll(8, TimeUnit.SECONDS));
            awaitState(events, A, DwsEvents.State.RETRYING);
            assertTrue(control.preview.await(5, TimeUnit.SECONDS));
        }
        control.verifyReleased();
    }

    @Test void stopAndConcurrentCloseNeitherInterruptCleanupNorWaitUnderTheRegistryLock() throws Exception {
        var control = new Control();
        control.blocked = true;
        var signals = new LinkedBlockingQueue<SourceKey>();
        try (var events = control.watcher("stay")) {
            events.start(A, signals::add);
            assertEquals(A, signals.poll(8, TimeUnit.SECONDS));
            var stop = Thread.startVirtualThread(() -> events.stop(A));
            assertTrue(control.preview.await(5, TimeUnit.SECONDS));
            var preserved = new AtomicBoolean();
            var close = Thread.startVirtualThread(() -> {
                Thread.currentThread().interrupt();
                events.close();
                preserved.set(Thread.currentThread().isInterrupted());
            });
            try {
                assertEquals(DwsEvents.State.STOPPED, events.state(A));
                assertFalse(stop.join(java.time.Duration.ofMillis(100)));
                assertFalse(close.join(java.time.Duration.ofMillis(100)));
            } finally {
                control.proceed.countDown();
            }
            assertTrue(stop.join(java.time.Duration.ofSeconds(5)));
            assertTrue(close.join(java.time.Duration.ofSeconds(5)));
            assertTrue(preserved.get());
            assertThrows(IllegalStateException.class, () -> events.start(A, signals::add));
        }
        control.verifyReleased();
    }

    @Test void sameAccountGroupsQueueAcrossOwnersButPrivateChatAndHistoryProceed() throws Exception {
        var signals = new LinkedBlockingQueue<SourceKey>();
        var opened = new CopyOnWriteArrayList<DwsBinding>();
        DwsEvents.Transport open = binding -> {
            opened.add(binding);
            return child(binding, "stay");
        };
        try (var first = new DwsEvents(Map.of(A, GROUP), open);
             var second = new DwsEvents(Map.of(B, OTHER, C, DIRECT), open)) {
            first.start(A, signals::add);
            assertEquals(A, signals.poll(8, TimeUnit.SECONDS));
            second.start(B, signals::add);
            awaitState(second, B, DwsEvents.State.RETRYING);
            second.start(C, signals::add);
            assertEquals(C, signals.poll(8, TimeUnit.SECONDS));
            assertEquals(List.of(GROUP, DIRECT), opened);
            var poll = new DingTalkInput(q -> new HistoryReader.Batch(B, List.of(),
                    HistoryReader.Coverage.COMPLETE, Optional.empty()), Set.of(B),
                    Clock.fixed(Instant.parse("2026-11-04T00:00:00Z"), ZoneOffset.UTC),
                    org.quietcampus.api.CampusPlugin.Origin.DEMO);
            assertTrue(poll.pull(B, Optional.empty()).nextCursor().isPresent());
            first.stop(A);
            assertEquals(B, signals.poll(8, TimeUnit.SECONDS));
            assertEquals(List.of(GROUP, DIRECT, OTHER), opened);
        }
    }

    @Test void preexistingSubscriptionOfTheSameTypePreventsConsumeAndStop() throws Exception {
        var control = new Control();
        control.active.set(true);
        try (var events = control.watcher("stay")) {
            events.start(A, key -> fail());
            awaitState(events, A, DwsEvents.State.RETRYING);
        }
        assertTrue(control.active.get());
        assertNull(control.consumer);
        assertEquals(1, control.calls.size());
        assertEquals("status", control.calls.getFirst().get(1));
    }

    @Test void cancelledWaiterCannotStartAfterOwnerStops() throws Exception {
        var opened = new AtomicInteger();
        var signals = new LinkedBlockingQueue<SourceKey>();
        try (var events = new DwsEvents(Map.of(A, GROUP, B, OTHER), binding -> {
            opened.incrementAndGet();
            return child(binding, "stay");
        })) {
            events.start(A, signals::add);
            assertEquals(A, signals.poll(8, TimeUnit.SECONDS));
            events.start(B, signals::add);
            awaitState(events, B, DwsEvents.State.RETRYING);
            events.stop(B);
            events.stop(A);
            assertEquals(1, opened.get());
            assertTrue(signals.isEmpty());
        }
    }

    @Test void reentrantCloseReturnsWithoutJoiningItsOwnFrameReader() throws Exception {
        var control = new Control();
        var done = new CountDownLatch(1);
        try (var events = control.watcher("stay")) {
            events.start(A, key -> {
                events.close();
                done.countDown();
            });
            assertTrue(done.await(8, TimeUnit.SECONDS));
            assertEquals(DwsEvents.State.STOPPED, events.state(A));
        }
        control.verifyReleased();
    }

    @Test void framesWithoutReadinessAreIgnoredAndNextAttemptUsesFreshStreams() throws Exception {
        var signals = new LinkedBlockingQueue<SourceKey>();
        var attempts = new AtomicInteger();
        try (var events = new DwsEvents(Map.of(A, GROUP), binding ->
                child(binding, attempts.incrementAndGet() == 1 ? "no-ready" : "stay"))) {
            events.start(A, signals::add);
            awaitState(events, A, DwsEvents.State.RETRYING);
            assertTrue(signals.isEmpty());
            assertEquals(A, signals.poll(12, TimeUnit.SECONDS));
            assertEquals(2, attempts.get());
            assertEquals(DwsEvents.State.LISTENING, events.state(A));
        }
    }
}
