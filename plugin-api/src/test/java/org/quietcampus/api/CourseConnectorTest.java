package org.quietcampus.api;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.CourseConnector.Access;
import org.quietcampus.api.CourseConnector.Binding;
import org.quietcampus.api.CourseConnector.Context;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CourseConnectorTest {
    private static final Path PROFILE = Path.of("synthetic-profile").toAbsolutePath();
    private static final SourceKey KEY = new SourceKey("example", "local-alias", "a");

    private static Binding binding(SourceKey key) {
        return new Binding(key, "sample", "Course", "Term", Set.of(Access.TASKS));
    }

    private static Context context(List<Binding> entries) {
        return new Context(PROFILE, "Test student", entries, Clock.systemUTC(), Duration.ofSeconds(12));
    }

    @Test void contextIsImmutableAndRedacted() {
        var grants = EnumSet.of(Access.LOGS);
        var entry = new Binding(KEY, "sample", "Physics", "Group", grants);
        var bindings = new ArrayList<>(List.of(entry));
        var result = context(bindings);
        bindings.clear();
        grants.add(Access.TASKS);
        assertEquals(Set.of(Access.LOGS), result.bindings().getFirst().access());
        assertThrows(UnsupportedOperationException.class, () -> result.bindings().clear());
        assertThrows(UnsupportedOperationException.class, () -> entry.access().clear());
        assertEquals("Context[bindings=1]", result.toString());
        assertEquals("Binding[redacted]", entry.toString());
    }

    @Test void independentScopesMustBelongToOneAccountAndPlatform() {
        var first = binding(KEY);
        var next = binding(new SourceKey("example", "local-alias", "b"));
        assertEquals(2, context(List.of(first, next)).bindings().size());
        for (var key : List.of(KEY, new SourceKey("other", "local-alias", "b"),
                new SourceKey("example", "other", "b"))) {
            assertThrows(IllegalArgumentException.class, () -> context(List.of(first, binding(key))));
        }
    }

    @Test void rejectsUnboundedRequestsOrInvalidLabels() {
        var entries = List.of(binding(KEY));
        assertThrows(IllegalArgumentException.class, () -> context(List.of()));
        for (var duration : List.of(Duration.ZERO, Duration.ofMinutes(6))) {
            assertThrows(IllegalArgumentException.class,
                    () -> new Context(PROFILE, "Test", entries, Clock.systemUTC(), duration));
        }
        assertThrows(IllegalArgumentException.class,
                () -> new Context(Path.of("relative"), "Test", entries, Clock.systemUTC(), Duration.ofSeconds(5)));
        for (String label : List.of(" ", "bad\nlabel", "text\u200B", " trailing ")) {
            assertThrows(IllegalArgumentException.class,
                    () -> new Binding(KEY, "sample", label, "Term", Set.of(Access.LOGS)));
        }
    }

    @Test void passivePreviewDoesNotFollowFromTaskAccess() {
        assertFalse(binding(KEY).access().contains(Access.PREVIEW));
        for (Set<Access> access : List.of(Set.<Access>of(), Set.of(Access.PREVIEW), Set.of(Access.LOGS, Access.PREVIEW))) {
            assertThrows(IllegalArgumentException.class, () -> new Binding(KEY, "sample", "A", "B", access));
        }
    }

    @Test void lookupPinsAccountAndGroupAndDoesNotLeakLabels() throws InputFailure {
        var lookup = new CourseConnector.Selection(PROFILE, "sample", "Physics", Optional.of("A"),
                Optional.of("Student"), Clock.systemUTC(), Duration.ofSeconds(10));
        var valid = new CourseConnector.Match("Student", "Physics 1", "A");
        assertEquals(valid, lookup.checked(valid));
        assertEquals("Selection[redacted]", lookup.toString());
        assertEquals("Match[redacted]", valid.toString());
        for (var wrong : List.of(new CourseConnector.Match("Other", "Physics 1", "A"),
                new CourseConnector.Match("Student", "Physics 1", "AB"),
                new CourseConnector.Match("Student", "Math", "A"))) {
            assertEquals(InputFailure.Reason.INVALID_DATA,
                    assertThrows(InputFailure.class, () -> lookup.checked(wrong)).reason());
        }
    }

    @Test void lookupRejectsEmptySearchAndNonDedicatedProfiles() {
        var clock = Clock.systemUTC();
        var timeout = Duration.ofSeconds(8);
        assertThrows(IllegalArgumentException.class, () -> new CourseConnector.Selection(PROFILE, "sample", " ",
                Optional.empty(), Optional.empty(), clock, timeout));
        assertThrows(IllegalArgumentException.class, () -> new CourseConnector.Selection(PROFILE.resolve(".."), "sample",
                "Physics", Optional.empty(), Optional.empty(), clock, timeout));
        assertThrows(IllegalArgumentException.class, () -> new CourseConnector.Selection(PROFILE, "sample", "Physics",
                Optional.of(""), Optional.empty(), clock, timeout));
    }
}
