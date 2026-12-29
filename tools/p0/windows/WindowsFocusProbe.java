import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Map;
import java.util.TreeMap;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/** No event hooks or identity logs. Only aggregate statistics leave the sampler. */
public class WindowsFocusProbe {
    private static final int QUERY_LIMITED_INFORMATION = 0x1000;
    private static final long RUN_SEED = System.nanoTime() | 1L;

    private record Foreground(String status, long tag) {
        static Foreground unavailable(String status) { return new Foreground(status, 0); }
    }

    private static MethodHandle function(SymbolLookup library, String name, FunctionDescriptor type) {
        return Linker.nativeLinker().downcallHandle(library.find(name).orElseThrow(), type);
    }

    private static Foreground foreground(Arena arena, SymbolLookup user, SymbolLookup kernel)
            throws Throwable {
        var current = function(user, "GetForegroundWindow", FunctionDescriptor.of(ADDRESS));
        var pidFor = function(user, "GetWindowThreadProcessId",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        var open = function(kernel, "OpenProcess",
                FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT));
        var close = function(kernel, "CloseHandle", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        var image = function(kernel, "QueryFullProcessImageNameW",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS));

        MemorySegment window = (MemorySegment) current.invokeExact();
        if (window.address() == 0) return Foreground.unavailable("NO_WINDOW");
        var pid = arena.allocate(JAVA_INT);
        if ((int) pidFor.invokeExact(window, pid) == 0 || pid.get(JAVA_INT, 0) == 0)
            return Foreground.unavailable("NO_PID");
        MemorySegment handle = (MemorySegment) open.invokeExact(
                QUERY_LIMITED_INFORMATION, 0, pid.get(JAVA_INT, 0));
        if (handle.address() == 0) return Foreground.unavailable("NO_HANDLE");
        try {
            // The Win32 buffer never becomes a Java String or leaves this scope.
            var buffer = arena.allocate(32768 * 2, 2);
            var size = arena.allocateFrom(JAVA_INT, 32768);
            int ok = (int) image.invokeExact(handle, 0, buffer, size);
            try {
                if (ok == 0 || size.get(JAVA_INT, 0) <= 0) return Foreground.unavailable("NO_IMAGE");
                // Only compare adjacent samples. Never emit this transient equality tag.
                long tag = RUN_SEED;
                for (int i = 0; i < size.get(JAVA_INT, 0); i++) {
                    tag = 31 * tag + buffer.get(java.lang.foreign.ValueLayout.JAVA_CHAR, 2L * i);
                }
                if (!window.equals((MemorySegment) current.invokeExact()))
                    return Foreground.unavailable("WINDOW_CHANGED");
                return new Foreground("PASS", tag == 0 ? 1 : tag);
            } finally {
                buffer.fill((byte) 0);
            }
        } finally {
            if ((int) close.invokeExact(handle) == 0) throw new IllegalStateException();
        }
    }

    private static long elapsed(int now, int last) {
        return Integer.toUnsignedLong(now - last);
    }

    private static long idleSignal(Arena arena, SymbolLookup user, SymbolLookup kernel)
            throws Throwable {
        var last = function(user, "GetLastInputInfo", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        var ticks = function(kernel, "GetTickCount64", FunctionDescriptor.of(JAVA_LONG));
        // LASTINPUTINFO contains two DWORDs: cbSize and dwTime.
        var state = arena.allocate(8, 4);
        state.set(JAVA_INT, 0, 8);
        if ((int) last.invokeExact(state) == 0) return -1;
        int sample = state.get(JAVA_INT, 4);
        long now = (long) ticks.invokeExact();
        // Elapsed time cannot exceed total uptime. Do not print the actual duration.
        long age = elapsed((int) now, sample);
        return age <= now ? age : -1;
    }

    // Test thresholds, not product defaults.
    private static final class Totals {
        long active, idle, unknown, gap, transition;
        int switches;

        void add(long interval, boolean observed, long before, long after, long age) {
            if (interval <= 0) return;
            if (!observed || interval > 5000) gap += interval;
            else if (before == 0 || after == 0 || age < 0) unknown += interval;
            else if (before != after) {
                switches++;
                transition += interval;
            } else if (age >= 300_000) idle += interval;
            else active += interval;
        }

        long sum() { return active + idle + unknown + gap + transition; }
    }

    private static void testBoundaries() {
        var totals = new Totals();
        totals.add(1000, true, 1, 1, 299_999);
        totals.add(1000, true, 1, 1, 300_000);
        totals.add(1000, false, 1, 2, 0); // lock/unlock
        totals.add(3_600_000, true, 2, 1, 0); // gap after resume
        totals.add(1000, true, 1, 0, 0);
        totals.add(1000, true, 0, 2, 0);
        totals.add(1000, true, 2, 2, -1);
        totals.add(1000, true, 2, 1, 0);
        totals.add(-1000, true, 1, 1, 0);
        if (elapsed(4, -6) != 10 || totals.active != 1000 || totals.idle != 1000
                || totals.unknown != 3000 || totals.gap != 3_601_000
                || totals.transition != 1000 || totals.switches != 1 || totals.sum() != 3_607_000) {
            throw new AssertionError("Synthetic boundary check failed");
        }
    }

    // Synthetic reports use only previously accepted activity. Never split a sampling gap
    // into smaller intervals before classification, as that could turn it into activity.
    private static final class Reports {
        final ZoneId zone;
        final Map<LocalDate, Long> daily = new TreeMap<>();
        final Map<LocalDate, Long> weekly = new TreeMap<>();

        Reports(String zone) { this.zone = ZoneId.of(zone); }

        void addActive(Instant start, long millis) {
            long cursor = start.toEpochMilli();
            long end = Math.addExact(cursor, millis);
            while (cursor < end) {
                var day = Instant.ofEpochMilli(cursor).atZone(zone).toLocalDate();
                long midnight = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
                long until = Math.min(end, midnight);
                if (until <= cursor) throw new AssertionError("Invalid day boundary");
                daily.merge(day, until - cursor, Long::sum);
                weekly.merge(day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)),
                        until - cursor, Long::sum);
                cursor = until;
            }
        }

        void check(long expected) {
            if (daily.values().stream().mapToLong(Long::longValue).sum() != expected
                    || weekly.values().stream().mapToLong(Long::longValue).sum() != expected)
                throw new AssertionError("Report time not conserved");
        }
    }

    private static void testReports() {
        var report = new Reports("Asia/Shanghai");
        var monday = LocalDate.of(2027, 1, 4);
        var boundary = monday.atStartOfDay(report.zone).toInstant();
        var accepted = new Totals();
        accepted.add(1000, true, 1, 1, 0);
        report.addActive(boundary.minusMillis(350), accepted.active);
        var paused = new Totals();
        paused.add(2000, false, 1, 1, 0);
        report.addActive(boundary.plusMillis(650), paused.active);
        report.check(1000);
        if (!report.daily.equals(Map.of(monday.minusDays(1), 350L, monday, 650L))
                || !report.weekly.equals(Map.of(monday.minusWeeks(1), 350L, monday, 650L)))
            throw new AssertionError("Cross-week split failed");

        // A long contiguous segment here represents already aggregated activity,
        // not an unobserved interval between samples.
        for (int hours : new int[]{23, 25}) {
            var dst = new Reports("America/New_York");
            var date = LocalDate.parse(hours == 23 ? "2025-03-09" : "2025-11-02");
            long duration = hours * 3_600_000L;
            dst.addActive(date.atStartOfDay(dst.zone).toInstant(), duration + 1);
            dst.check(duration + 1);
            if (!dst.daily.equals(Map.of(date, duration, date.plusDays(1), 1L)))
                throw new AssertionError("DST day split failed");
        }
    }

    private static void sampleMinute(SymbolLookup user, SymbolLookup kernel) throws Throwable {
        var totals = new Totals();
        int samples = 0, recognized = 0, validInput = 0;
        long start = 0, previousMillis = 0, previousTag = 0;
        for (int step = 0; step <= 60; step++) {
            if (step != 0) {
                long remaining = start + step * 1_000_000_000L - System.nanoTime();
                if (remaining > 0) Thread.sleep(java.time.Duration.ofNanos(remaining));
            }
            try (var sample = Arena.ofConfined()) {
                long tag = foreground(sample, user, kernel).tag();
                long age = idleSignal(sample, user, kernel);
                long now = System.nanoTime();
                if (step == 0) start = now;
                long millis = (now - start) / 1_000_000;
                samples++;
                if (tag != 0) recognized++;
                if (age >= 0) validInput++;
                totals.add(millis - previousMillis, true, previousTag, tag, age);
                previousTag = tag;
                previousMillis = millis;
                if (millis >= 60_000) break;
                step = Math.max(step, (int) (millis / 1000));
            }
        }
        if (totals.sum() != previousMillis) throw new AssertionError("Time not conserved");
        System.out.printf("samples=%d recognized=%d valid_input=%d switches=%d%n",
                samples, recognized, validInput, totals.switches);
        System.out.printf("elapsed_ms=%d active_ms=%d idle_ms=%d transition_ms=%d unknown_ms=%d gap_ms=%d%n",
                previousMillis, totals.active, totals.idle, totals.transition, totals.unknown, totals.gap);
        if (recognized == 0 || validInput == 0) throw new IllegalStateException("No usable samples");
    }

    public static void main(String[] args) throws Throwable {
        testBoundaries();
        System.out.println("synthetic-boundaries=PASS");
        testReports();
        System.out.println("synthetic-reports=PASS");
        if (args.length == 1 && args[0].equals("--synthetic")) return;
        boolean continuous = args.length == 1 && args[0].equals("--minute");
        if (args.length != 0 && !continuous) throw new IllegalArgumentException("Unknown mode");
        var system = Path.of(System.getenv("SystemRoot"), "System32");
        String identified;
        boolean sampled;
        try (var arena = Arena.ofConfined()) {
            var user = SymbolLookup.libraryLookup(system.resolve("user32.dll"), arena);
            var kernel = SymbolLookup.libraryLookup(system.resolve("kernel32.dll"), arena);
            if (continuous) {
                sampleMinute(user, kernel);
                return;
            }
            identified = foreground(arena, user, kernel).status();
            sampled = idleSignal(arena, user, kernel) >= 0;
        }
        System.out.println("foreground-image=" + identified);
        System.out.println("last-input-signal=" + (sampled ? "PASS" : "UNAVAILABLE"));
        if (!identified.equals("PASS") || !sampled) System.exit(1);
    }
}
