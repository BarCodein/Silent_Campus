package org.quietcampus.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** 独立的本地任务。手动创建时 evidence 为空，来源冲突时保留多条证据。 */
public record Task(UUID id, String title, Optional<Instant> dueAt, Status status,
                   Urgency urgency, Handler handler, List<ItemKey> evidence) {
    public enum Status { OPEN, NEEDS_CONFIRMATION, COMPLETED, CANCELLED }
    public enum Urgency { UNASSESSED, BRIEFING, URGENT }
    public enum Handler { HUMAN, AGENT_CANDIDATE }

    public Task {
        Objects.requireNonNull(id);
        SourceKey.required(title);
        Objects.requireNonNull(dueAt);
        Objects.requireNonNull(status);
        Objects.requireNonNull(urgency);
        Objects.requireNonNull(handler);
        evidence = List.copyOf(evidence);
    }

    @Override
    public String toString() {
        return "Task[status=" + status + ", urgency=" + urgency + "]";
    }
}
