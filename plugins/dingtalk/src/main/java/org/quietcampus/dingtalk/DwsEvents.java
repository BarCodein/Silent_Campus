package org.quietcampus.dingtalk;

import com.github.cliftonlabs.json_simple.JsonException;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Short-lived, single-conversation signals. Message data never flows out of this class. */
public final class DwsEvents implements AutoCloseable {
    public enum State { STOPPED, CONNECTING, LISTENING, RETRYING, LOGIN_REQUIRED }

    @FunctionalInterface
    interface Transport {
        Process open(DwsBinding binding) throws InputFailure, IOException, InterruptedException;
    }

    @FunctionalInterface
    interface LeaseFactory {
        DwsEventLease prepare(DwsBinding binding) throws InputFailure, InterruptedException;
    }

    private Map<SourceKey, DwsBinding> bindings;
    private final Map<SourceKey, Listener> listeners = new HashMap<>();
    private final Set<Listener> running = new HashSet<>();
    private final Transport transport;
    private final LeaseFactory controller;
    private boolean closed;

    public DwsEvents(Path path, Map<SourceKey, DwsBinding> bindings) {
        this(bindings, live(path), new DwsProcess(path, Duration.ofSeconds(10), 262144)::prepare);
    }

    /** Passive read-back of authenticated event status. Never takes over or stops another client. */
    public static void requireIdle(Path path, DwsBinding binding) throws InputFailure, InterruptedException {
        var process = new DwsProcess(path, Duration.ofSeconds(15), 262144);
        process.verify(binding);
        process.prepare(binding);
    }

    private static Transport live(Path path) {
        var verifier = new DwsProcess(path, Duration.ofSeconds(15), 65536);
        return binding -> {
            verifier.verify(binding);
            var command = new ArrayList<String>();
            command.add(path.toString());
            command.addAll(arguments(binding));
            var builder = new ProcessBuilder(command);
            builder.environment().put("DWS_NO_UPDATE_CHECK", "1");
            if (Thread.interrupted()) throw new InterruptedException();
            return builder.start();
        };
    }

    DwsEvents(Map<SourceKey, DwsBinding> bindings, Transport transport) {
        this(bindings, transport, null);
    }

    DwsEvents(Map<SourceKey, DwsBinding> bindings, Transport transport, LeaseFactory controller) {
        this.controller = controller;
        this.bindings = Map.copyOf(bindings);
        if (this.bindings.keySet().stream().anyMatch(k -> !DingTalkInput.ID.equals(k.pluginId()))) {
            throw new IllegalArgumentException("Mismatched source");
        }
        this.transport = Objects.requireNonNull(transport);
    }

    static List<String> arguments(DwsBinding binding) {
        boolean direct = binding.kind() == DwsBinding.Kind.DIRECT;
        return List.of("event", "consume", direct ? "user_im_message_receive_o2o" : "user_im_message_receive_group",
                "--profile", binding.organizationId() + ":" + binding.userId(),
                direct ? "--open-dingtalk-id" : "--group", binding.targetId(), "--flatten", "-f", "ndjson",
                "--ephemeral", "--duration", "150s", "--ttl", "180s", "--timeout", "15");
    }

    /** The callback must only queue a bounded history read. Untrusted fields never select a target. */
    public synchronized void start(SourceKey source, Consumer<SourceKey> signal) {
        if (closed || !bindings.containsKey(source)) throw new IllegalStateException("Inactive source");
        if (listeners.containsKey(source)) return;
        Objects.requireNonNull(signal);
        var listener = new Listener(source, () -> signal.accept(source));
        listeners.put(source, listener);
        running.add(listener);
        listener.worker.start();
    }

    public synchronized State state(SourceKey source) {
        var listener = listeners.get(source);
        return listener == null ? State.STOPPED : listener.state;
    }

    /** Call stop on removed listeners first. Existing listeners must keep their exact targets. */
    public synchronized void replaceBindings(Map<SourceKey, DwsBinding> replacements) {
        var copy = Map.copyOf(replacements);
        if (closed || copy.keySet().stream().anyMatch(k -> !DingTalkInput.ID.equals(k.pluginId()))
                || listeners.keySet().stream().anyMatch(k -> !bindings.get(k).equals(copy.get(k)))) {
            throw new IllegalStateException("Cannot retarget an active listener");
        }
        bindings = copy;
    }

    public void stop(SourceKey source) {
        List<Listener> current;
        synchronized (this) {
            listeners.remove(source);
            current = running.stream().filter(worker -> worker.source.equals(source)).toList();
            current.forEach(Listener::cancel);
        }
        await(current);
    }

    @Override public void close() {
        List<Listener> current;
        synchronized (this) {
            closed = true;
            listeners.clear();
            current = List.copyOf(running);
            current.forEach(Listener::cancel);
        }
        await(current);
    }

    private static void await(List<Listener> current) {
        // A callback may itself disable the source. Never join a worker that is draining this frame.
        if (current.stream().anyMatch(l -> l.frames == Thread.currentThread())) return;
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(65);
        boolean interrupted = false;
        try {
            for (var listener : current) {
                if (listener.worker == Thread.currentThread()) continue;
                while (listener.worker.isAlive()) {
                    long left = end - System.nanoTime();
                    if (left <= 0) return;
                    try {
                        listener.worker.join(Duration.ofNanos(left));
                    } catch (InterruptedException cancelled) {
                        interrupted = true;
                    }
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private record SignalKey(String event, String message) {
        @Override public String toString() { return "SignalKey[redacted]"; }
    }

    static boolean matches(String line, DwsBinding binding) {
        return signalKey(line, binding) != null;
    }

    private static boolean validIdentifier(String id) {
        return !id.isBlank() && id.chars().noneMatch(Character::isISOControl)
                && StandardCharsets.UTF_8.newEncoder().canEncode(id);
    }

    private static SignalKey signalKey(String line, DwsBinding binding) {
        try {
            var fields = DwsHistoryDecoder.parse(line);
            DwsHistoryDecoder.checkErrors(fields, 0);
            DwsHistoryDecoder.checkScope(fields, binding);
            if (fields.containsKey("projection_error") || !binding.conversationId().equals(fields.get("conversation_id"))
                    || !(fields.get("message_id") instanceof String id) || !validIdentifier(id)
                    || !(fields.get("event_id") instanceof String event) || !validIdentifier(event)) return null;
            if (fields.containsKey("event_corp_id") && !binding.organizationId().equals(fields.get("event_corp_id"))
                    || fields.containsKey("event_user_id") && !binding.userId().equals(fields.get("event_user_id"))
                    || fields.containsKey("event_key") && !arguments(binding).get(2).equals(fields.get("event_key"))) {
                return null;
            }
            if (binding.kind() == DwsBinding.Kind.DIRECT
                    && !binding.targetId().equals(fields.get("sender_open_dingtalk_id"))) return null;
            return new SignalKey(event, id);
        } catch (JsonException | InputFailure | RuntimeException malformed) {
            return null;
        }
    }

    private final class Listener {
        private final SourceKey source;
        private final DwsBinding binding;
        private final Runnable signal;
        private final LinkedHashSet<SignalKey> recent = new LinkedHashSet<>();
        private final Thread worker = Thread.ofVirtual().name("dws-event-watch").unstarted(this::run);
        private volatile State state = State.CONNECTING;
        private volatile Thread frames;
        private volatile boolean stopped;
        private boolean cleaning;

        Listener(SourceKey source, Runnable signal) {
            this.source = source;
            this.binding = bindings.get(source);
            this.signal = signal;
        }

        synchronized void cancel() {
            if (stopped) return;
            stopped = true;
            // Interrupt connection, streaming and backoff, never an ownership check or a scoped stop.
            if (!cleaning) worker.interrupt();
        }

        private void run() {
            try {
                listen();
            } catch (InterruptedException cancelled) {
                // Cancellation never schedules another attempt.
            } finally {
                synchronized (DwsEvents.this) {
                    listeners.remove(source, this);
                    running.remove(this);
                }
            }
        }

        private void listen() throws InterruptedException {
            long delay = 5;
            while (!stopped) {
                try (var slot = DwsEventSlot.acquire(binding, () -> state = State.RETRYING)) {
                    if (stopped) return;
                    state = State.CONNECTING;
                    var lease = controller == null ? null : controller.prepare(binding);
                    if (stopped) return;
                    long began = System.nanoTime();
                    var process = transport.open(binding);
                    slot.attach(process);
                    new Session(process, lease).watch();
                    if (System.nanoTime() - began > TimeUnit.SECONDS.toNanos(120)) {
                        delay = 5;
                        continue;
                    }
                } catch (InputFailure failure) {
                    if (failure.reason() == InputFailure.Reason.LOGIN_REQUIRED) {
                        state = State.LOGIN_REQUIRED;
                        delay = 120;
                    }
                } catch (IOException | RuntimeException unavailable) {
                    // External diagnostics must not escape to files or UI.
                }
                if (stopped) return;
                if (state != State.LOGIN_REQUIRED) state = State.RETRYING;
                TimeUnit.SECONDS.sleep(delay);
                delay = Math.min(120, delay * 2);
            }
        }

        // Never share readiness, lease IDs or stream state between two reconnect attempts.
        private final class Session {
            private final Process process;
            private final DwsEventLease lease;
            private final CountDownLatch readiness = new CountDownLatch(1);
            private final CountDownLatch ended = new CountDownLatch(1);
            private volatile boolean ready;
            private volatile boolean accepting = true;

            Session(Process process, DwsEventLease lease) {
                this.process = process;
                this.lease = lease;
            }

            void watch() throws InterruptedException {
                var status = Thread.ofVirtual().name("dws-event-state").start(() -> read(true));
                frames = Thread.ofVirtual().name("dws-event-frames").start(() -> read(false));
                try {
                    if (!stopped && readiness.await(20, TimeUnit.SECONDS) && ready) {
                        // Either side can go first. An inherited pipe might stay open after
                        // our consumer exits. Give already-buffered complete frames time to drain.
                        process.onExit().thenRun(ended::countDown);
                        if (ended.await(150, TimeUnit.SECONDS) && !process.isAlive()) {
                            frames.join(Duration.ofSeconds(1));
                        }
                    }
                } finally {
                    synchronized (Listener.this) {
                        cleaning = true;
                        accepting = false;
                        if (!stopped) state = State.RETRYING;
                        Thread.interrupted();
                    }
                    try {
                        finish();
                        frames.join(Duration.ofSeconds(1));
                        status.join(Duration.ofSeconds(1));
                    } finally {
                        synchronized (Listener.this) {
                            cleaning = false;
                        }
                    }
                }
            }

            private void finish() throws InterruptedException {
                try {
                    process.getOutputStream().close();
                } catch (IOException ignored) {
                    // The consumer may have exited before the subscription did.
                }
                if (lease != null) {
                    try {
                        if (!readiness.await(8, TimeUnit.SECONDS) || !ready || !lease.release()) {
                            System.err.println("Temporary subscription cleanup not confirmed stage=" + lease.stage());
                        }
                    } catch (InputFailure failure) {
                        System.err.println("Temporary subscription cleanup unavailable stage=" + lease.stage()
                                + " reason=" + failure.reason());
                    } catch (RuntimeException unavailable) {
                        System.err.println("Temporary subscription cleanup unavailable stage=" + lease.stage());
                    }
                }
                // No global stop, no forced termination of a shared bus or unproven subscription.
                if (process.isAlive()) process.waitFor(4, TimeUnit.SECONDS);
            }

            private void read(boolean status) {
                try (var input = new BufferedInputStream(status ? process.getErrorStream() : process.getInputStream())) {
                    int limit = status ? 8192 : 1024 * 1024;
                    var bytes = new ByteArrayOutputStream();
                    boolean dropped = false;
                    for (int b; (b = input.read()) != -1;) {
                        if (b != '\n') {
                            if (bytes.size() == limit) dropped = true;
                            else bytes.write(b);
                        } else {
                            if (!dropped && (status || accepting && !stopped)) accept(bytes.toByteArray(), status);
                            bytes.reset();
                            dropped = false;
                        }
                    }
                } catch (IOException | RuntimeException ignored) {
                    // A short lease and independent history poll cover interrupted streams.
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } finally {
                    if (status) readiness.countDown();
                    else ended.countDown();
                }
            }

            private void accept(byte[] bytes, boolean status) throws InterruptedException {
                try {
                    String line = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().strip();
                    if (status) {
                        if (lease != null ? lease.ready(line)
                                : line.equals("[event] ready") || line.startsWith("[event] ready ")) {
                            synchronized (Listener.this) {
                                ready = true;
                                if (accepting && !stopped) state = State.LISTENING;
                            }
                            readiness.countDown();
                        } else if (lease != null && lease.stage() == DwsEventLease.Stage.CONTESTED) {
                            accepting = false;
                            ended.countDown();
                        }
                    } else if (accepting && !stopped) {
                        var key = signalKey(line, binding);
                        if (key != null && readiness.await(20, TimeUnit.SECONDS) && ready) dispatch(key);
                    }
                } catch (java.nio.charset.CharacterCodingException invalid) {
                    // Reject the whole frame. Partial decoding could change the target.
                }
            }

            private void dispatch(SignalKey key) {
                // Keep only short, fully validated keys across reconnects of this listener.
                // Another event for the same message may describe an edit and must wake history.
                boolean remember = key.event().length() + key.message().length() <= 1024;
                synchronized (Listener.this) {
                    if (!accepting || stopped || remember && !recent.add(key)) return;
                    if (recent.size() > 256) recent.removeFirst();
                }
                try {
                    signal.run();
                } catch (RuntimeException failure) {
                    // The host failed to enqueue the read. Do not suppress a future replay.
                    synchronized (Listener.this) {
                        recent.remove(key);
                    }
                    throw failure;
                }
            }
        }
    }
}
