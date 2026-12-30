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
final class CourseSources implements AutoCloseable {
    record Option(String title, Map<SourceKey, String> labels) {
        Option { labels = Map.copyOf(labels); }
    }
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
    private final Map<SourceKey, String> basic;
    private final Map<String, Option> options;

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
        basic = labels;
        options = Map.of();
    }

    private CourseSources(CourseSources prior, String title, Provider provider) {
        String id = provider.input().id();
        if (prior.providers.containsKey(id) || title.isBlank()) throw new IllegalArgumentException("Invalid option");
        var all = new HashMap<>(prior.providers);
        all.put(id, provider);
        providers = Map.copyOf(all);
        var names = new HashMap<>(prior.labels);
        names.putAll(provider.labels());
        labels = Map.copyOf(names);
        basic = prior.basic;
        var packs = new HashMap<>(prior.options);
        packs.put(id, new Option(title, provider.labels()));
        options = Map.copyOf(packs);
    }

    CourseSources withOption(String title, Provider provider) {
        return new CourseSources(this, title, provider);
    }

    Map<SourceKey, String> basic() { return basic; }

    Map<String, Option> options() { return options; }

    @Override public void close() {
        boolean failed = false;
        for (var provider : providers.values()) {
            if (provider.input() instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                } catch (Exception ex) {
                    if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
                    failed = true;
                }
            }
        }
        if (failed) throw new IllegalStateException("Course adapter cleanup failed");
    }

    Map<SourceKey, String> labels() { return labels; }

    List<PullInput> inputs() { return providers.values().stream().map(Provider::input).toList(); }

    Optional<Provider> preview(SourceKey source) {
        if (!labels.containsKey(source)) return Optional.empty();
        var provider = providers.get(source.pluginId());
        return provider.input() instanceof QuizDiscovery ? Optional.of(provider) : Optional.empty();
    }
}
