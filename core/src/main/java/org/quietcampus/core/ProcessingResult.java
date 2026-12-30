package org.quietcampus.core;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** saved 仅在有已提交任务时提供。重复投递可返回原快照，通知只消费 changed 为真的结果。 */
public record ProcessingResult(MessageDecision decision, Optional<TaskStore.Snapshot> saved,
                               boolean changed, List<Instant> deadlineCandidates) {
    public ProcessingResult {
        Objects.requireNonNull(decision);
        Objects.requireNonNull(saved);
        deadlineCandidates = List.copyOf(deadlineCandidates);
        if (changed && saved.isEmpty()) {
            throw new IllegalArgumentException("Missing committed snapshot");
        }
    }

    @Override
    public String toString() {
        return "ProcessingResult[category=" + decision.category() + ", changed=" + changed + "]";
    }
}
