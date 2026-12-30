package org.quietcampus.yuketang;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/** Bounded in-memory evidence ledger. Persistence is a host concern for a later phase. */
final class EvidenceJournal {
    private final int capacity;
    private final Deque<Evidence> entries = new ArrayDeque<>();

    EvidenceJournal(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("Invalid capacity");
        }
        this.capacity = capacity;
    }

    synchronized void record(Evidence evidence) {
        Objects.requireNonNull(evidence);
        while (entries.size() >= capacity) {
            entries.removeFirst();
        }
        entries.addLast(evidence);
    }

    synchronized List<Evidence> snapshot() {
        return List.copyOf(entries);
    }
}
