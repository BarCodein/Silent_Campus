package org.quietcampus.dingtalk;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;

/**
 * A status check followed by consume is not atomic. In this JVM serialize the whole lease
 * (including its status checks) for the selected account and event type across all adapters.
 * There is no shared lock with history reads, other accounts, or the other event type.
 */
final class DwsEventSlot implements AutoCloseable {
    private record Key(String organization, String user, DwsBinding.Kind kind) {
        @Override public String toString() { return "Key[redacted]"; }
    }

    private static final Map<Key, DwsEventSlot> SLOTS = new HashMap<>();
    private final Key key;
    private final Semaphore permit = new Semaphore(1, true);
    private int references;
    private Process consumer;

    private DwsEventSlot(Key key) {
        this.key = key;
    }

    static DwsEventSlot acquire(DwsBinding binding, Runnable waiting) throws InterruptedException {
        var key = new Key(binding.organizationId(), binding.userId(), binding.kind());
        DwsEventSlot slot;
        synchronized (SLOTS) {
            slot = SLOTS.computeIfAbsent(key, DwsEventSlot::new);
            if (++slot.references > 1) waiting.run();
        }
        try {
            slot.permit.acquire();
            return slot;
        } catch (InterruptedException interrupted) {
            slot.dropReference();
            throw interrupted;
        }
    }

    void attach(Process consumer) {
        this.consumer = consumer;
    }

    @Override public void close() {
        var remaining = consumer;
        consumer = null;
        if (remaining != null && remaining.isAlive()) {
            // An unproven lease must expire by its own duration. Don't race it with a new consume.
            remaining.onExit().thenRun(this::release);
        } else {
            release();
        }
    }

    private void release() {
        permit.release();
        dropReference();
    }

    private void dropReference() {
        synchronized (SLOTS) {
            if (--references == 0) SLOTS.remove(key);
        }
    }
}
