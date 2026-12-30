package org.quietcampus.api;

import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Optional factory for a single account on a live teaching platform. Explicit injection only.
 * Creating the factory and opening a session perform no I/O. The host chooses a dedicated
 * profile and verifies user consent. Each pull must independently check identity and scope.
 */
public interface CourseConnector {
    String id();

    Session open(Context context) throws InputFailure;

    /** Optional QuizDiscovery is passive and requires PREVIEW on the exact binding. */
    interface Session extends PullInput, AutoCloseable {
        @Override void close();
    }

    enum Access { LOGS, TASKS, PREVIEW, OPEN_NOTICE }

    /** Section is a platform-defined code, group is the verified class or term label. */
    record Binding(SourceKey source, String section, String course, String group, Set<Access> access) {
        public Binding {
            Objects.requireNonNull(source);
            if (!label(section).matches("[a-z][a-z0-9.-]{0,31}")) {
                throw new IllegalArgumentException("Invalid section");
            }
            course = label(course);
            group = label(group);
            access = Set.copyOf(access);
            if (access.isEmpty() || access.contains(Access.PREVIEW) && !access.contains(Access.TASKS)) {
                throw new IllegalArgumentException("Invalid access");
            }
        }

        @Override public String toString() { return "Binding[redacted]"; }
    }

    /** The account label is local verification material. Never include it or the path in logs. */
    record Context(Path profile, String accountLabel, List<Binding> bindings, Clock clock, Duration timeout) {
        public Context {
            if (!profile.isAbsolute() || !profile.normalize().equals(profile) || profile.getParent() == null) {
                throw new IllegalArgumentException("Expected a dedicated absolute path");
            }
            accountLabel = label(accountLabel);
            bindings = List.copyOf(bindings);
            Objects.requireNonNull(clock);
            if (bindings.isEmpty() || timeout.compareTo(Duration.ofMillis(1)) < 0
                    || timeout.compareTo(Duration.ofMinutes(5)) > 0) {
                throw new IllegalArgumentException("Invalid session limits");
            }
            var first = bindings.getFirst().source();
            var unique = new HashSet<SourceKey>();
            for (var binding : bindings) {
                var source = binding.source();
                if (!first.pluginId().equals(source.pluginId()) || !first.account().equals(source.account())
                        || !unique.add(source)) {
                    throw new IllegalArgumentException("Mixed or repeated scope");
                }
            }
        }

        @Override public String toString() { return "Context[bindings=" + bindings.size() + "]"; }
    }

    private static String label(String text) {
        if (text == null || text.isBlank() || text.length() > 256 || !text.equals(text.strip())
                || text.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                || Character.getType(c) == Character.SURROGATE || Character.getType(c) == Character.LINE_SEPARATOR
                || Character.getType(c) == Character.PARAGRAPH_SEPARATOR)) {
            throw new IllegalArgumentException("Invalid binding label");
        }
        return text;
    }
}
