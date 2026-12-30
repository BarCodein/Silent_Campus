package org.quietcampus.yuketang;

import java.util.List;
import java.util.Objects;

/** Counts from one local discovery application. No content leaves the plugin. */
public record DiscoveryResult(int accepted, int rejected, List<Reminder> emittedReminders) {
    public DiscoveryResult {
        if (accepted < 0 || rejected < 0) {
            throw new IllegalArgumentException("Invalid discovery counts");
        }
        emittedReminders = List.copyOf(Objects.requireNonNull(emittedReminders));
    }
}
