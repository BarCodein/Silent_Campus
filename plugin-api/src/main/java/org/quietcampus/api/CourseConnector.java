package org.quietcampus.api;

import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Optional factory for a single account on a live teaching platform. Explicit injection only.
 * Creating the factory and opening a session perform no I/O. The host chooses a dedicated
 * profile and verifies user consent. Each pull must independently check identity and scope.
 */
public interface CourseConnector {
    String id();

    /**
     * Explicit, bounded directory lookup. No task, lesson or quiz navigation. Return exactly
     * one visible match, never a candidate list. Missing or ambiguous identity is a failure.
     * A candidate alone is not permission to create a binding.
     */
    Match match(Selection selection) throws InputFailure, InterruptedException;

    Session open(Context context) throws InputFailure;

    /** Optional QuizDiscovery is passive and requires PREVIEW on the exact binding. */
    interface Session extends PullInput, AutoCloseable {
        @Override void close();
    }

    enum Access { LOGS, TASKS, PREVIEW, OPEN_NOTICE }

    record Selection(Path profile, String section, String courseHint, Optional<String> groupHint,
                     Optional<String> expectedAccount, Clock clock, Duration timeout) {
        public Selection {
            limits(profile, clock, timeout);
            validateSection(section);
            courseHint = label(courseHint);
            groupHint = groupHint.map(CourseConnector::label);
            expectedAccount = expectedAccount.map(CourseConnector::label);
        }

        /** Provider must establish uniqueness within the selected section before calling this. */
        public Match checked(Match only) throws InputFailure {
            if (!only.course().contains(courseHint)
                    || groupHint.filter(value -> !value.equals(only.group())).isPresent()
                    || expectedAccount.filter(value -> !value.equals(only.accountLabel())).isPresent()) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            return only;
        }

        @Override public String toString() { return "Selection[redacted]"; }
    }

    record Match(String accountLabel, String course, String group) {
        public Match {
            accountLabel = label(accountLabel);
            course = label(course);
            group = label(group);
        }

        @Override public String toString() { return "Match[redacted]"; }
    }

    /** Section is a platform-defined code, group is the verified class or term label. */
    record Binding(SourceKey source, String section, String course, String group, Set<Access> access) {
        public Binding {
            Objects.requireNonNull(source);
            validateSection(section);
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
            limits(profile, clock, timeout);
            accountLabel = label(accountLabel);
            bindings = List.copyOf(bindings);
            if (bindings.isEmpty()) throw new IllegalArgumentException("No course bindings");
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

    private static void limits(Path profile, Clock clock, Duration timeout) {
        Objects.requireNonNull(clock);
        if (!profile.isAbsolute() || !profile.normalize().equals(profile) || profile.getParent() == null) {
            throw new IllegalArgumentException("Expected a dedicated absolute path");
        }
        if (timeout.compareTo(Duration.ofMillis(1)) < 0 || timeout.compareTo(Duration.ofMinutes(5)) > 0) {
            throw new IllegalArgumentException("Invalid session limits");
        }
    }

    private static void validateSection(String section) {
        if (!label(section).matches("[a-z][a-z0-9.-]{0,31}")) {
            throw new IllegalArgumentException("Invalid section");
        }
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
