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
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Short-lived, single-conversation signals. Message data never flows out of this class. */
public final class DwsEvents implements AutoCloseable {
    public enum State { STOPPED, CONNECTING, LISTENING, RETRYING, LOGIN_REQUIRED }

    @FunctionalInterface
    interface Transport {
        Process open(DwsBinding binding) throws InputFailure, IOException, InterruptedException;
    }

    private final Map<SourceKey, DwsBinding> bindings;
    private final Map<SourceKey, Listener> listeners = new ConcurrentHashMap<>();
    private final Transport transport;
    private final DwsProcess controller;
    private boolean closed;

    public DwsEvents(Path path, Map<SourceKey, DwsBinding> bindings) {
        this(bindings, live(path), new DwsProcess(path, Duration.ofSeconds(10), 262144));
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

    private DwsEvents(Map<SourceKey, DwsBinding> bindings, Transport transport, DwsProcess controller) {
        this.controller = controller;
        this.bindings = Map.copyOf(bindings);
        if (bindings.keySet().stream().anyMatch(k -> !DingTalkInput.ID.equals(k.pluginId()))) {
            throw new IllegalArgumentException("Mismatched source");
        }
        this.transport = transport;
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
        var listener = new Listener(bindings.get(source), () -> signal.accept(source));
        listeners.put(source, listener);
        listener.worker.start();
    }

    public State state(SourceKey source) {
        var listener = listeners.get(source);
        return listener == null ? State.STOPPED : listener.state;
    }

    public synchronized void stop(SourceKey source) {
        var listener = listeners.remove(source);
        if (listener != null) {
            listener.cancel();
            listener.await();
        }
    }

    @Override public synchronized void close() {
        closed = true;
        var current = List.copyOf(listeners.values());
        listeners.clear();
        current.forEach(Listener::cancel);
        current.forEach(Listener::await);
    }

    static boolean matches(String line, DwsBinding binding) {
        try {
            var fields = DwsHistoryDecoder.parse(line);
            if (fields.containsKey("projection_error") || !binding.conversationId().equals(fields.get("conversation_id"))
                    || !(fields.get("message_id") instanceof String id) || id.isBlank()
                    || !(fields.get("event_id") instanceof String event) || event.isBlank()) return false;
            if (fields.containsKey("event_corp_id") && !binding.organizationId().equals(fields.get("event_corp_id"))) {
                return false;
            }
            return binding.kind() == DwsBinding.Kind.GROUP
                    || binding.targetId().equals(fields.get("sender_open_dingtalk_id"));
        } catch (JsonException | InputFailure | RuntimeException malformed) {
            return false;
        }
    }

    private final class Listener {
        private final DwsBinding binding;
        private final Runnable signal;
        private final AtomicBoolean stopped = new AtomicBoolean();
        private final Thread worker = Thread.ofVirtual().name("dws-event-watch").unstarted(this::run);
        private volatile State state = State.CONNECTING;
        private DwsEventLease lease;
        private CountDownLatch readiness;

        Listener(DwsBinding binding, Runnable signal) {
            this.binding = binding;
            this.signal = signal;
        }

        void cancel() {
            stopped.set(true);
            worker.interrupt();
        }

        void await() {
            if (Thread.currentThread() == worker) return;
            try {
                worker.join(Duration.ofSeconds(55));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        private void run() {
            long delay = 5;
            while (!stopped.get()) {
                state = State.CONNECTING;
                try {
                    long began = System.nanoTime();
                    lease = controller == null ? null : controller.prepare(binding);
                    readiness = new CountDownLatch(1);
                    if (stopped.get()) return;
                    watch(transport.open(binding));
                    if (System.nanoTime() - began > TimeUnit.SECONDS.toNanos(120)) {
                        delay = 5;
                        continue;
                    }
                } catch (InterruptedException interrupted) {
                    return;
                } catch (InputFailure failure) {
                    if (failure.reason() == InputFailure.Reason.LOGIN_REQUIRED) {
                        state = State.LOGIN_REQUIRED;
                        delay = 120;
                    }
                } catch (IOException | RuntimeException unavailable) {
                    // No diagnostics from the external client may escape to files or UI.
                }
                if (state != State.LOGIN_REQUIRED) state = State.RETRYING;
                try {
                    TimeUnit.SECONDS.sleep(delay);
                    delay = Math.min(120, delay * 2);
                } catch (InterruptedException interrupted) {
                    return;
                }
            }
        }

        private void watch(Process process) throws InterruptedException {
            Thread status = Thread.ofVirtual().name("dws-event-state").start(() -> read(process, true));
            Thread frames = Thread.ofVirtual().name("dws-event-frames").start(() -> read(process, false));
            try {
                if (!stopped.get()) process.waitFor(170, TimeUnit.SECONDS);
            } finally {
                // On Windows stdin EOF alone did not shorten an 18 second session. Before sending
                // a scoped stop, match the CLI ready marker, account and subscription listing.
                Thread.interrupted();
                try {
                    process.getOutputStream().close();
                } catch (IOException ignored) {}
                if (lease != null && process.isAlive()) {
                    try {
                        if (!readiness.await(8, TimeUnit.SECONDS) || !lease.release()) {
                            System.err.println("Temporary subscription cleanup not confirmed");
                        }
                    } catch (InputFailure unavailable) {
                        System.err.println("Temporary subscription cleanup unavailable");
                    }
                }
                // If ownership is uncertain leave the bounded client to expire on its own.
                if (process.isAlive()) process.waitFor(4, TimeUnit.SECONDS);
                frames.join(Duration.ofSeconds(1));
                status.join(Duration.ofSeconds(1));
            }
        }

        private void read(Process child, boolean status) {
            try (var input = new BufferedInputStream(status ? child.getErrorStream() : child.getInputStream())) {
                int limit = status ? 8192 : 1024 * 1024;
                var bytes = new ByteArrayOutputStream();
                boolean dropped = false;
                for (int b; (b = input.read()) != -1;) {
                    if (b != '\n') {
                        if (bytes.size() == limit) dropped = true;
                        else bytes.write(b);
                    } else {
                        if (!dropped) accept(bytes.toByteArray(), status);
                        bytes.reset();
                        dropped = false;
                    }
                }
            } catch (IOException | RuntimeException ignored) {
                // A short lease and the independent periodic history poll cover interrupted streams.
            }
        }

        private void accept(byte[] bytes, boolean status) {
            try {
                String line = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().strip();
                if (status) {
                    if (lease != null ? lease.ready(line) : line.startsWith("[event] ready")) {
                        state = State.LISTENING;
                        readiness.countDown();
                    }
                } else if (!stopped.get() && matches(line, binding)) {
                    signal.run();
                }
            } catch (java.nio.charset.CharacterCodingException invalid) {
                // Reject the whole frame. Partial decoding could change the target.
            }
        }
    }
}
