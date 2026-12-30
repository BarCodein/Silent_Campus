package org.quietcampus.core;

import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** 合成存储测试替身，多实例重启测试共享同一组持久状态。 */
final class MemoryActionJournal implements ActionJournal {
    private final Map<UUID, Entry> rows = new HashMap<>();
    Runnable afterReserve = () -> {};
    Runnable beforeTransition = () -> {};
    boolean unavailable;

    @Override
    public synchronized Optional<Entry> find(UUID operationId) {
        if (unavailable) throw new IllegalStateException("unavailable");
        return Optional.ofNullable(rows.get(operationId));
    }

    @Override
    public synchronized boolean reserve(Entry pending) {
        if (pending.status() != Status.PENDING) throw new IllegalArgumentException();
        if (find(pending.operationId()).isPresent() || rows.values().stream().anyMatch(
                row -> row.blocksDispatch() && row.effectKey().equals(pending.effectKey()))) return false;
        rows.put(pending.operationId(), pending);
        afterReserve.run();
        return true;
    }

    @Override
    public synchronized Entry transition(Entry expected, Status next) {
        beforeTransition.run();
        var result = expected.transition(next);
        if (!rows.replace(expected.operationId(), expected, result)) throw new ConcurrentModificationException();
        return result;
    }
}
