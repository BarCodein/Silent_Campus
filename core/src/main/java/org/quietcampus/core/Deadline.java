package org.quietcampus.core;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** 有确切时刻才给出候选。冲突时保留全部候选，先按较早时间提醒。 */
public record Deadline(List<Instant> candidates, Set<Issue> issues) {
    public enum Issue { MISSING_SENT_AT, MISSING_YEAR, MISSING_DATE, MISSING_TIME, INVALID_DATE_TIME, AMBIGUOUS_ZONE }

    public Deadline {
        candidates = candidates.stream().distinct().sorted().toList();
        issues = Set.copyOf(issues);
    }

    public Optional<Instant> dueAt() {
        return candidates.stream().findFirst();
    }

    public boolean requiresConfirmation() {
        return candidates.size() > 1 || !issues.isEmpty();
    }

    @Override
    public String toString() {
        return "Deadline[candidates=" + candidates.size() + ", issues=" + issues + "]";
    }
}
