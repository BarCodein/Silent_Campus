package org.quietcampus.app;

import com.google.gson.stream.JsonReader;
import com.sun.nio.file.ExtendedOpenOption;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static java.nio.file.StandardOpenOption.READ;
import static org.junit.jupiter.api.Assertions.*;

class StudyBudgetTest {
    @TempDir Path directory;

    private Path ledger() { return directory.resolve("reviews-v1.json"); }
    private Path marker() { return directory.resolve("reviews.lock"); }

    private static String json(long count, long used, long uncertain) {
        return "{\"version\":1,\"count\":" + count + ",\"microYuan\":" + used + ",\"uncertain\":" + uncertain + "}";
    }

    private void seed(long count, long used, long uncertain) throws IOException {
        Files.writeString(ledger(), json(count, used, uncertain));
    }

    @Test void reservesBeforeReturningAndSettlesOnlyTheNewChargeOnce() throws Exception {
        Files.writeString(ledger(), "{ \"uncertain\":2, \"count\":6, \"microYuan\":45678, \"version\":1 }");
        assertEquals(45678, StudyBudget.used(directory));
        try (var budget = StudyBudget.reserve(directory, 8192, 1024)) {
            assertEquals(json(7, 45678 + 24576, 3), Files.readString(ledger()));
            assertThrows(StudyBudget.Busy.class, () -> StudyBudget.reserve(directory, 1, 1));
            assertThrows(StudyBudget.Busy.class, () -> StudyBudget.used(directory));
            assertEquals(45678 + 3850, budget.settle(125, 450));
            assertEquals(json(7, 45678 + 3850, 2), Files.readString(ledger()));
            assertThrows(IOException.class, () -> budget.settle(1, 0));
            assertThrows(IOException.class, () -> StudyBudget.reserve(directory, 1, 1));
        }
        assertEquals(45678 + 3850, StudyBudget.used(directory));
    }

    @Test void failureAndDoubleClosePreserveUncertaintyAcrossReopen() throws Exception {
        seed(0, 0, 0);
        var lost = StudyBudget.reserve(directory, 100, 20);
        lost.close();
        lost.close();
        assertThrows(IOException.class, () -> lost.settle(30, 10));
        assertEquals(json(1, 360, 1), Files.readString(ledger()));
        try (var next = StudyBudget.reserve(directory, 50, 20)) {
            assertEquals(362, next.settle(1, 0));
        }
        assertEquals(json(2, 362, 1), Files.readString(ledger()));
    }

    @Test void exactCapacityIsAllowedButOneMicroYuanShortOrLargeTokenCountsCannotPass() throws Exception {
        seed(12, 9_999_991, 1);
        assertThrows(StudyBudget.Exhausted.class, () -> StudyBudget.reserve(directory, 1, 1));
        assertThrows(StudyBudget.Exhausted.class, () -> StudyBudget.reserve(directory, Integer.MAX_VALUE, Integer.MAX_VALUE));
        assertEquals(json(12, 9_999_991, 1), Files.readString(ledger()));
        seed(12, 9_999_990, 1);
        try (var budget = StudyBudget.reserve(directory, 1, 1)) {
            assertEquals(10_000_000, budget.settle(1, 1));
        }
        assertEquals(10_000_000, StudyBudget.used(directory));
        assertThrows(StudyBudget.Exhausted.class, () -> StudyBudget.reserve(directory, 1, 0));
    }

    @Test void incorrectUsageNeverRefundsAndCannotBeReplacedByAnotherReceipt() throws IOException {
        seed(0, 0, 0);
        assertThrows(IOException.class, () -> StudyBudget.reserve(directory, 0, 1));
        assertThrows(IOException.class, () -> StudyBudget.reserve(directory, 1, -1));
        assertEquals(json(0, 0, 0), Files.readString(ledger()));
        int count = 0;
        for (var usage : List.of(new int[]{0, 1}, new int[]{-1, 0}, new int[]{1, -1}, new int[]{101, 0},
                new int[]{1, 11}, new int[]{Integer.MAX_VALUE, Integer.MAX_VALUE})) {
            try (var budget = StudyBudget.reserve(directory, 100, 10)) {
                assertThrows(IOException.class, () -> budget.settle(usage[0], usage[1]));
                assertThrows(IOException.class, () -> budget.settle(1, 0));
            }
            count++;
            assertEquals(json(count, count * 280L, count), Files.readString(ledger()));
        }
    }

    @Test void missingFilesAndDirectoriesNeverBootstrapAZeroLedger() throws IOException {
        Path absent = directory.resolve("absent");
        assertThrows(IOException.class, () -> StudyBudget.reserve(absent, 1, 1));
        assertFalse(Files.exists(absent));
        assertThrows(IOException.class, () -> StudyBudget.used(directory));
        assertThrows(IOException.class, () -> StudyBudget.reserve(directory, 1, 1));
        assertFalse(Files.exists(ledger()));
        Files.createDirectory(ledger());
        assertThrows(IOException.class, () -> StudyBudget.reserve(directory, 1, 1));
        Files.delete(ledger());
        seed(1, 10, 1);
        Files.createDirectory(marker());
        assertThrows(IOException.class, () -> StudyBudget.reserve(directory, 1, 1));
        Files.delete(marker());
        Files.writeString(marker(), "unexpected");
        assertThrows(IOException.class, () -> StudyBudget.reserve(directory, 1, 1));
        assertEquals("unexpected", Files.readString(marker()));
        assertEquals(json(1, 10, 1), Files.readString(ledger()));
    }

    @Test void malformedAmbiguousOrOutOfRangeLedgersAreNotRewritten() throws IOException {
        String valid = json(3, 30, 1);
        for (String invalid : List.of("", "null", "[]", "{}", valid + "{}", valid.substring(0, valid.length() - 1),
                valid.replace("version\":1", "version\":2"), valid.replace("\"count\":3,", ""),
                valid.replace("count", "other"), valid.replace("30", "\"30\""), valid.replace("30", "3e1"),
                valid.replace("30", "30.0"), valid.replace("30", "null"), valid.replace("30", "false"),
                valid.replace("30", "9223372036854775808"), valid.replace("{", "{\"secret-test-field\":1,"),
                valid.replace("{", "{\"count\":3,"), valid.replace("{", "{\"\\u0063ount\":3,"),
                valid.replace(",", ",,"), valid.replace("}", ",}"), " ".repeat(2000) + valid,
                json(-1, 0, 0), json(0, 0, 1), json(2, 0, -1), json(0, -1, 0), json(1, 10_000_001, 0))) {
            Files.writeString(ledger(), invalid);
            var failure = assertThrows(IOException.class, () -> StudyBudget.used(directory));
            assertFalse(failure.toString().contains("secret-test-field"));
            assertThrows(IOException.class, () -> StudyBudget.reserve(directory, 1, 1));
            assertEquals(invalid, Files.readString(ledger()));
        }
        seed(Long.MAX_VALUE, 30, Long.MAX_VALUE);
        assertThrows(IOException.class, () -> StudyBudget.reserve(directory, 1, 1));
        assertEquals(json(Long.MAX_VALUE, 30, Long.MAX_VALUE), Files.readString(ledger()));
        Files.write(ledger(), new byte[]{(byte) 0xff});
        assertThrows(IOException.class, () -> StudyBudget.reserve(directory, 1, 1));
        assertArrayEquals(new byte[]{(byte) 0xff}, Files.readAllBytes(ledger()));
    }

    @Test void externalChangeWhileReservedCannotBeOverwrittenBySettlement() throws Exception {
        seed(1, 500, 0);
        try (var budget = StudyBudget.reserve(directory, 100, 5)) {
            seed(3, 900, 2);
            assertThrows(IOException.class, () -> budget.settle(10, 1));
        }
        assertEquals(json(3, 900, 2), Files.readString(ledger()));
    }

    @Test void interruptionBeforeReservationOrDuringUsageConfirmationDoesNotReleaseMoney() throws Exception {
        seed(0, 0, 0);
        try {
            Thread.currentThread().interrupt();
            assertThrows(InterruptedIOException.class, () -> StudyBudget.reserve(directory, 100, 10));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        assertEquals(0, StudyBudget.used(directory));
        try (var budget = StudyBudget.reserve(directory, 100, 10)) {
            Thread.currentThread().interrupt();
            assertThrows(InterruptedIOException.class, () -> budget.settle(1, 0));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        assertEquals(280, StudyBudget.used(directory));
        assertEquals(json(1, 280, 1), Files.readString(ledger()));
    }

    @Test void competingRequestsCanClaimTheLastTenMicroYuanOnlyOnce() throws Exception {
        seed(5, 9_999_990, 0);
        var start = new CountDownLatch(1);
        var jobs = new ArrayList<Future<Boolean>>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 32; i++) {
                jobs.add(executor.submit(() -> {
                    start.await();
                    try (var budget = StudyBudget.reserve(directory, 1, 1)) {
                        return budget.settle(1, 1) == 10_000_000;
                    } catch (IOException unavailable) {
                        return false;
                    }
                }));
            }
            start.countDown();
            int accepted = 0;
            for (var job : jobs) if (job.get(10, TimeUnit.SECONDS)) accepted++;
            assertEquals(1, accepted);
        }
        assertEquals(json(6, 10_000_000, 0), Files.readString(ledger()));
    }

    @Test @EnabledOnOs(OS.WINDOWS)
    void windowsReplacementFailurePreservesLastDurableStateAndCleansStagingFiles() throws Exception {
        seed(1, 10, 0);
        try (var ignored = FileChannel.open(ledger(), READ, ExtendedOpenOption.NOSHARE_DELETE)) {
            assertThrows(IOException.class, () -> StudyBudget.reserve(directory, 100, 10));
        }
        assertEquals(json(1, 10, 0), Files.readString(ledger()));
        try (var budget = StudyBudget.reserve(directory, 100, 10);
             var ignored = FileChannel.open(ledger(), READ, ExtendedOpenOption.NOSHARE_DELETE)) {
            assertThrows(IOException.class, () -> budget.settle(1, 0));
        }
        assertEquals(json(2, 290, 1), Files.readString(ledger()));
        try (var files = Files.list(directory)) {
            assertEquals(2, files.count());
        }
    }

    @Test @EnabledOnOs(OS.WINDOWS)
    void powerShellFileShareNoneAndJavaExcludeEachOtherAndReadEachOthersState() throws Exception {
        seed(0, 0, 0);
        try (var budget = StudyBudget.reserve(directory, 8192, 1024)) {
            assertEquals("busy", powerShellProbe(() -> {}));
            assertEquals(3850, budget.settle(125, 450));
        }
        assertEquals("1/1/3850/0", powerShellProbe(() -> {
            assertThrows(StudyBudget.Busy.class, () -> StudyBudget.reserve(directory, 20, 5));
            assertThrows(StudyBudget.Busy.class, () -> StudyBudget.used(directory));
        }));
        assertEquals(3850, StudyBudget.used(directory));
    }

    private String powerShellProbe(Runnable whileOpen) throws Exception {
        var ps = Path.of(System.getenv("SystemRoot"), "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
        var process = new ProcessBuilder(ps.toString(), "-NoLogo", "-NoProfile", "-NonInteractive", "-Command", """
                $ErrorActionPreference = 'Stop'
                try { $lock = [IO.File]::Open('reviews.lock','OpenOrCreate','ReadWrite','None') }
                catch [IO.IOException] { [Console]::WriteLine('busy'); exit 0 }
                try {
                    $state = [IO.File]::ReadAllText('reviews-v1.json') | ConvertFrom-Json
                    [Console]::WriteLine(($state.version,$state.count,$state.microYuan,$state.uncertain -join '/'))
                    [Console]::Out.Flush()
                    [void][Console]::ReadLine()
                } finally { $lock.Dispose() }
                """).directory(directory.toFile()).redirectErrorStream(true).start();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                String status = executor.submit(() -> process.inputReader().readLine()).get(15, TimeUnit.SECONDS);
                whileOpen.run();
                process.getOutputStream().close();
                assertTrue(process.waitFor(10, TimeUnit.SECONDS));
                assertEquals(0, process.exitValue());
                return status;
            } finally {
                if (process.isAlive()) process.destroyForcibly();
            }
        }
    }

    @Test void abruptChildExitKeepsMaximumChargeAndReleasesTheOsLock() throws Exception {
        seed(3, 300, 1);
        Files.createFile(directory.resolve("synthetic-exit-check"));
        var java = Path.of(System.getProperty("java.home"), "bin", File.separatorChar == '\\' ? "java.exe" : "java");
        String cp = String.join(File.pathSeparator, classes(ExitCheck.class), classes(StudyBudget.class), classes(JsonReader.class));
        var process = new ProcessBuilder(java.toString(), "-cp", cp, ExitCheck.class.getName())
                .directory(directory.toFile()).redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(20, TimeUnit.SECONDS));
            assertEquals(73, process.exitValue());
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
        assertEquals(json(4, 580, 2), Files.readString(ledger()));
        try (var next = StudyBudget.reserve(directory, 5, 1)) {
            assertEquals(582, next.settle(1, 0));
        }
        assertEquals(json(5, 582, 2), Files.readString(ledger()));
    }

    private static String classes(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }

    static final class ExitCheck {
        public static void main(String[] args) throws Exception {
            if (!Files.isRegularFile(Path.of("synthetic-exit-check"))) throw new IllegalStateException();
            StudyBudget.reserve(Path.of("."), 100, 10);
            Runtime.getRuntime().halt(73);
        }
    }
}
