package org.quietcampus.yuketang;

import org.quietcampus.api.InputFailure;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Controlled local entry. No arguments runs only a scripted synthetic check.
 * --directory-only reads the host-provided dedicated profile's directory (never a course
 * detail) and requires the profile path in the environment, not on the command line.
 * Only an authorized local operator runs the real-data mode.
 */
public final class DirectorySmoke {
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final List<String> STAGE_ORDER = List.of("PROFILE", "LAUNCH", "HOME", "DIRECTORY",
            "IDENTITY", "CANDIDATE", "DETAIL", "RECORDS", "CLOSE");
    private static final List<String> COUNT_ORDER = List.of("BLOCK_DOCUMENT", "BLOCK_METHOD", "BLOCK_POST",
            "BLOCK_RESOURCE", "BLOCK_SCRIPT", "BLOCK_STYLE", "BLOCK_DATA", "BLOCK_DATA_SAME_SITE",
            "BLOCK_DATA_OTHER_SOURCE", "BLOCK_DATA_GET", "BLOCK_DATA_POST", "BLOCK_DATA_OTHER_METHOD",
            "BLOCK_OTHER", "BLOCK_SOCKET", "IDENTITY_REQUEST_SEEN", "IDENTITY_REQUEST_BLOCKED",
            "IDENTITY_REQUEST_LOAD_FAILED", "IDENTITY_REQUEST_RESPONSE_OK", "COURSE_REQUEST_SEEN",
            "COURSE_REQUEST_BLOCKED", "COURSE_REQUEST_LOAD_FAILED", "COURSE_REQUEST_RESPONSE_OK",
            "OTHER_REQUEST_SEEN", "OTHER_REQUEST_BLOCKED", "OTHER_REQUEST_LOAD_FAILED",
            "OTHER_REQUEST_RESPONSE_OK", "LOAD_FAILED", "LOGIN_VISIBLE", "LOGIN_TRANSIENT",
            "LOGIN_PERSISTENT", "LOGIN_CONFLICT", "LOGIN_DATA_BLOCKED", "SHELL_VISIBLE",
            "LIST_VISIBLE", "EMPTY_VISIBLE",
            "MATCH_COUNT", "ROW_COUNT", "TIMEOUT");
    private static final Set<String> DIAGNOSTIC_KEYS = diagnosticKeys();

    private DirectorySmoke() {
    }

    public static void main(String[] args) {
        int exit = run(args);
        if (exit != 0) {
            System.exit(exit);
        }
    }

    static int run(String[] args) {
        if (args == null || args.length == 0) {
            return synthetic();
        }
        if (args.length == 1 && "--directory-only".equals(args[0])) {
            return directoryOnly();
        }
        System.out.println("YUKETANG_DIRECTORY_SMOKE_ERROR=ARGS");
        return 2;
    }

    private static int synthetic() {
        try {
            ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory().directory(
                    ConnectorTestSupport.directory(ConnectorTestSupport.card("合成课程", "合成班", "", 1, "")));
            YuketangConnector connector = new YuketangConnector(factory, attempt -> { });
            Path profile = Path.of(System.getProperty("java.io.tmpdir"),
                    "quietcampus-yuketang-directory-smoke").toAbsolutePath().normalize();
            YuketangDirectoryView view = connector.probeDirectory(profile, Duration.ofSeconds(1), "合成");
            if (view.state() != YuketangPageState.READY || view.cards().size() != 1) {
                System.out.println("YUKETANG_DIRECTORY_SMOKE_ERROR=SYNTHETIC_STATE");
                return 1;
            }
            System.out.println("YUKETANG_DIRECTORY_SMOKE_OK synthetic=1");
            return 0;
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            System.out.println("YUKETANG_DIRECTORY_SMOKE_ERROR=SYNTHETIC_INTERRUPTED");
            return 1;
        } catch (InputFailure | RuntimeException failure) {
            System.out.println("YUKETANG_DIRECTORY_SMOKE_ERROR=SYNTHETIC_FAILED");
            return 1;
        }
    }

    private static int directoryOnly() {
        String profileValue = firstNonBlank(System.getenv("QUIETCAMPUS_YUKETANG_PROFILE"),
                System.getProperty("quietcampus.yuketang.profile"));
        if (profileValue == null) {
            System.out.println("YUKETANG_DIRECTORY_SMOKE_ERROR=PROFILE_MISSING");
            return 2;
        }
        Path profile;
        try {
            profile = Path.of(profileValue);
            var enrolled = Path.of(System.getenv("LOCALAPPDATA"), "QuietCampus", "Yuketang-P0", "Chrome");
            if (!profile.isAbsolute() || !profile.equals(enrolled) || !profile.normalize().equals(profile)
                    || !profile.toRealPath().equals(enrolled)) throw new IllegalArgumentException();
            var segment = profile.getRoot();
            for (var name : profile) {
                segment = segment.resolve(name);
                var attrs = Files.readAttributes(segment, java.nio.file.attribute.BasicFileAttributes.class,
                        java.nio.file.LinkOption.NOFOLLOW_LINKS);
                if (!attrs.isDirectory() || attrs.isOther() || attrs.isSymbolicLink()) throw new IllegalArgumentException();
            }
        } catch (java.io.IOException | RuntimeException invalid) {
            System.out.println("YUKETANG_DIRECTORY_SMOKE_ERROR=PROFILE_INVALID");
            return 2;
        }
        if (!profile.isAbsolute() || profile.getParent() == null || !Files.isDirectory(profile)) {
            System.out.println("YUKETANG_DIRECTORY_SMOKE_ERROR=PROFILE_UNAVAILABLE");
            return 2;
        }

        Map<String, Integer> totals = Collections.synchronizedMap(new LinkedHashMap<>());
        AtomicReference<String> lastBusinessStage = new AtomicReference<>("NONE");
        AtomicInteger closeCount = new AtomicInteger();
        long started = System.nanoTime();
        YuketangConnector connector = YuketangConnector.withDiagnostics((key, value) -> {
            if (!isDiagnosticKey(key)) {
                return;
            }
            totals.merge(key, value, Integer::sum);
            if ("CLOSE".equals(key)) {
                closeCount.addAndGet(value);
            } else if (STAGE_ORDER.contains(key)) {
                lastBusinessStage.set(key);
            }
        });
        String state;
        int cards = 0;
        int exit = 1;
        try {
            var selection = new org.quietcampus.api.CourseConnector.Selection(profile, "classroom",
                    "大学物理AII-2026", java.util.Optional.of("计算机专业"), java.util.Optional.empty(),
                    java.time.Clock.system(java.time.ZoneId.of("Asia/Shanghai")), TIMEOUT);
            var match = selection.checked(connector.match(selection));
            if (!selection.courseHint().equals(match.course())) throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            state = "MATCH_REQUIRES_LOCAL_CONFIRMATION";
            cards = 1;
            exit = 0;
        } catch (InputFailure failure) {
            state = failure.reason().name();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            state = "INTERRUPTED";
        } catch (RuntimeException failure) {
            state = "UNAVAILABLE";
        }
        synchronized (totals) {
            System.out.println("YUKETANG_DIRECTORY_SMOKE state=" + state + " cards=" + cards
                    + " lastStage=" + lastBusinessStage.get() + " closed=" + (closeCount.get() > 0 ? 1 : 0)
                    + " login=" + loginOutcome(totals)
                    + " blockedData=" + blockedDataSource(totals)
                    + " blockedMethods=" + blockedDataMethods(totals)
                    + " identity=" + endpointOutcome(totals, "IDENTITY_REQUEST")
                    + " courses=" + endpointOutcome(totals, "COURSE_REQUEST")
                    + " other=" + endpointOutcome(totals, "OTHER_REQUEST")
                    + " elapsedMs=" + Math.max(0L, (System.nanoTime() - started) / 1_000_000L));
        }
        StringBuilder line = new StringBuilder("YUKETANG_DIAGNOSTICS");
        synchronized (totals) {
            for (String key : STAGE_ORDER) {
                Integer value = totals.get(key);
                if (value != null && value > 0) {
                    line.append(' ').append(key).append('=').append(value);
                }
            }
            for (String key : COUNT_ORDER) {
                Integer value = totals.get(key);
                if (value != null && value > 0) {
                    line.append(' ').append(key).append('=').append(value);
                }
            }
        }
        System.out.println(line);
        return exit;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static Set<String> diagnosticKeys() {
        Set<String> keys = new HashSet<>(STAGE_ORDER);
        keys.addAll(COUNT_ORDER);
        return Set.copyOf(keys);
    }

    static boolean isDiagnosticKey(String key) {
        return key != null && DIAGNOSTIC_KEYS.contains(key);
    }

    static String loginOutcome(Map<String, Integer> totals) {
        if (totals.getOrDefault("LOGIN_CONFLICT", 0) > 0) return "CONFLICT";
        if (totals.getOrDefault("LOGIN_DATA_BLOCKED", 0) > 0) return "DATA_BLOCKED";
        if (totals.getOrDefault("LOGIN_PERSISTENT", 0) > 0) return "PERSISTENT";
        if (totals.getOrDefault("LOGIN_TRANSIENT", 0) > 0) return "TRANSIENT";
        return totals.getOrDefault("LOGIN_VISIBLE", 0) > 0 ? "UNRESOLVED" : "NONE";
    }

    static String blockedDataSource(Map<String, Integer> totals) {
        boolean sameSite = totals.getOrDefault("BLOCK_DATA_SAME_SITE", 0) > 0;
        boolean other = totals.getOrDefault("BLOCK_DATA_OTHER_SOURCE", 0) > 0;
        if (sameSite && other) return "BOTH";
        if (sameSite) return "SAME_SITE";
        return other ? "OTHER_SOURCE" : "NONE";
    }

    static String blockedDataMethods(Map<String, Integer> totals) {
        int categories = 0;
        String only = "NONE";
        if (totals.getOrDefault("BLOCK_DATA_GET", 0) > 0) {
            categories++;
            only = "GET";
        }
        if (totals.getOrDefault("BLOCK_DATA_POST", 0) > 0) {
            categories++;
            only = "POST";
        }
        if (totals.getOrDefault("BLOCK_DATA_OTHER_METHOD", 0) > 0) {
            categories++;
            only = "OTHER";
        }
        if (categories > 1) return "MIXED";
        return only;
    }

    static String endpointOutcome(Map<String, Integer> totals, String prefix) {
        if (totals.getOrDefault(prefix + "_SEEN", 0) == 0) return "NOT_SEEN";
        if (totals.getOrDefault(prefix + "_BLOCKED", 0) > 0) return "BLOCKED";
        if (totals.getOrDefault(prefix + "_LOAD_FAILED", 0) > 0) return "LOAD_FAILED";
        if (totals.getOrDefault(prefix + "_RESPONSE_OK", 0) > 0) return "RESPONSE_OK";
        return "PENDING";
    }
}
