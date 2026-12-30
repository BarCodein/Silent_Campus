package org.quietcampus.app;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;

import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/** Explicit manual check. Never runs in JUnit, opens a course, or saves a binding. */
public final class CourseDirectoryCheck {
    private CourseDirectoryCheck() {}

    public static void main(String[] args) throws Exception {
        var factories = WorkspaceApplication.connectors();
        if (List.of(args).equals(List.of("--without-driver"))) {
            if (!factories.isEmpty()) throw new AssertionError("Unexpected provider");
            System.out.println("COURSE_DRIVER_ABSENT_OK");
            return;
        }
        if (!factories.stream().map(CourseConnector::id).toList().equals(List.of("mooc", "yuketang"))) {
            throw new IllegalStateException("Missing provider");
        }
        if (List.of(args).equals(List.of("--factories"))) {
            System.out.println("COURSE_FACTORIES_OK providers=2");
            return;
        }
        if (!List.of(args).equals(List.of("--authorized-directory-only"))) {
            throw new IllegalArgumentException("Select an explicit check");
        }
        var root = Path.of(System.getenv("LOCALAPPDATA"), "QuietCampus");
        if (!root.isAbsolute() || !root.equals(root.normalize())) throw new IllegalStateException("Invalid root");
        var clock = Clock.system(ZoneId.of("Asia/Shanghai"));
        try (var workers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var results = factories.stream().map(factory -> workers.submit(() -> {
                var diagnostics = new Diagnostics();
                CourseConnector target = switch (factory.id()) {
                    case "mooc" -> org.quietcampus.mooc.MoocConnector.withDiagnostics(diagnostics::record);
                    case "yuketang" -> org.quietcampus.yuketang.YuketangConnector.withDiagnostics(diagnostics::record);
                    default -> throw new IllegalArgumentException();
                };
                check(target, root, clock);
                diagnostics.report(target.id());
            })).toList();
            for (var result : results) result.get();
        }
    }

    /** Never print arbitrary keys or data returned from a live page. */
    static final class Diagnostics {
        private final java.util.Map<String, Long> counts = new java.util.TreeMap<>();
        private String stage = "NONE";

        synchronized void record(String key, Integer value) {
            if (key == null || value == null || value < 0) return;
            switch (key) {
                case "PROFILE", "LAUNCH", "HOME", "DIRECTORY", "IDENTITY", "CANDIDATE", "DETAIL", "RECORDS" ->
                        stage = key;
                case "CLOSE", "BLOCK_DOCUMENT", "BLOCK_METHOD", "BLOCK_RESOURCE", "BLOCK_SOCKET",
                        "BLOCK_SCRIPT", "BLOCK_STYLE", "BLOCK_DATA", "BLOCK_OTHER", "BLOCK_POST",
                        "LOAD_FAILED", "LOGIN_VISIBLE", "SHELL_VISIBLE", "LIST_VISIBLE", "EMPTY_VISIBLE",
                        "MATCH_COUNT", "ROW_COUNT", "TIMEOUT" -> counts.merge(key, value.longValue(), Long::sum);
                default -> { }
            }
        }

        synchronized void report(String platform) {
            System.out.println("DIRECTORY_DIAGNOSTICS platform=" + platform + " " + summary());
        }

        synchronized String summary() {
            return "last=" + stage + " " + counts;
        }
    }

    static void check(CourseConnector factory, Path root, Clock clock) {
        var profile = root.resolve(factory.id().equals("mooc") ? "MOOC-P0" : "Yuketang-P0").resolve("Chrome");
        Optional<String> account = Optional.empty();
        for (var slot : List.of(CourseConnectorHost.Slot.PUBLIC, CourseConnectorHost.Slot.LESSON)) {
            if (!slot.platform.equals(factory.id())) continue;
            long start = System.nanoTime();
            String outcome;
            try {
                CourseConnectorHost.checkProfile(profile);
                var query = slot.selection(profile, account, clock);
                var found = slot.checked(query, factory.match(query));
                account = Optional.of(found.accountLabel());
                outcome = "MATCH_REQUIRES_LOCAL_CONFIRMATION";
            } catch (InputFailure failure) {
                outcome = failure.reason().name();
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException | LinkageError failure) {
                outcome = "UNAVAILABLE";
            }
            System.out.println("DIRECTORY section=" + slot.section + " result=" + outcome
                    + " ms=" + (System.nanoTime() - start) / 1_000_000);
        }
    }
}
