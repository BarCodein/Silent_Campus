package org.quietcampus.app;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.api.QuizRehearsal;
import org.quietcampus.domain.SourceKey;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Immutable injection point for offline teaching adapters. No transport, registration or consent on construction. */
final class CourseSources {
    record Provider(PullInput input, Map<SourceKey, String> labels, Optional<QuizRehearsal> rehearsal,
                    Optional<java.util.function.Function<java.util.UUID, String>> exampleReply) {
        Provider(PullInput input, Map<SourceKey, String> labels, Optional<QuizRehearsal> rehearsal) {
            this(input, labels, rehearsal, Optional.empty());
        }

        Provider {
            labels = Map.copyOf(labels);
            Objects.requireNonNull(rehearsal);
            if (input.origin() != CampusPlugin.Origin.DEMO || labels.isEmpty()
                    || rehearsal.isPresent() && !(input instanceof QuizDiscovery)
                    || exampleReply.isPresent() && rehearsal.isEmpty()) {
                throw new IllegalArgumentException("Invalid practice provider");
            }
            labels.forEach((key, name) -> {
                if (!key.pluginId().equals(input.id()) || name.isBlank() || name.length() > 128
                        || name.codePoints().anyMatch(Character::isISOControl)) {
                    throw new IllegalArgumentException("Invalid course binding");
                }
            });
        }

        @Override public String toString() { return "CourseProvider[count=" + labels.size() + "]"; }
    }

    static final CourseSources NONE = new CourseSources();
    private final Map<String, Provider> providers;
    private final Map<SourceKey, String> labels;

    CourseSources(Provider... entries) {
        var byId = new HashMap<String, Provider>();
        var bySource = new HashMap<SourceKey, String>();
        for (var provider : entries) {
            if (byId.putIfAbsent(provider.input().id(), provider) != null) {
                throw new IllegalArgumentException("Duplicate course provider");
            }
            bySource.putAll(provider.labels());
        }
        providers = Map.copyOf(byId);
        labels = Map.copyOf(bySource);
    }

    Map<SourceKey, String> labels() { return labels; }

    List<PullInput> inputs() { return providers.values().stream().map(Provider::input).toList(); }

    Optional<Provider> preview(SourceKey source) {
        if (!labels.containsKey(source)) return Optional.empty();
        var provider = providers.get(source.pluginId());
        return provider.input() instanceof QuizDiscovery ? Optional.of(provider) : Optional.empty();
    }
}
