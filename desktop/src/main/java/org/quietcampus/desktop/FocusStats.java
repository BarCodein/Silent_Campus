package org.quietcampus.desktop;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** until 是当前专注的计划结束时刻。今日累计和各应用的时长均由宿主结算。 */
public record FocusStats(Optional<Instant> until, Duration today, Map<String, Duration> applications) {
    public FocusStats {
        Objects.requireNonNull(until);
        applications = Map.copyOf(applications);
        if (today.isNegative() || applications.values().stream().anyMatch(Duration::isNegative)
                || applications.keySet().stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("Invalid focus statistics");
        }
    }

    public static FocusStats empty() {
        return new FocusStats(Optional.empty(), Duration.ZERO, Map.of());
    }

    @Override
    public String toString() {
        return "FocusStats[applications=" + applications.size() + "]";
    }
}
