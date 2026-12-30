package org.quietcampus.dingtalk;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.InputFailure;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** The only child process used in these tests is the same JDK running the synthetic fixture. */
class DwsProcessTest {
    private static final Duration LIMIT = Duration.ofSeconds(10);
    @TempDir Path directory;

    public static void main(String[] args) throws Exception {
        Files.writeString(Path.of(args[1]), Long.toString(ProcessHandle.current().pid()));
        switch (args[0]) {
            case "split" -> {
                byte[] response = "示例📘".getBytes(StandardCharsets.UTF_8);
                System.out.write(response, 0, 1);
                System.out.flush();
                System.err.write(new byte[512 * 1024]);
                System.err.flush();
                System.out.write(response, 1, response.length - 1);
                System.out.flush();
            }
            case "oversized" -> {
                System.out.write(new byte[256 * 1024]);
                System.out.flush();
                Thread.sleep(30_000);
            }
            case "block" -> Thread.sleep(30_000);
            case "no-eof" -> {
                System.out.close();
                Thread.sleep(30_000);
            }
            case "bad-encoding" -> {
                System.out.write(0xe6);
                System.out.flush();
            }
            case "error" -> {
                System.err.print("private stderr");
                System.exit(2);
            }
            default -> throw new IllegalArgumentException("Invalid synthetic scenario");
        }
    }

    private ProcessBuilder child(String scenario) throws Exception {
        var java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
        if (!Files.exists(java)) java = java.resolveSibling("java");
        var classes = Path.of(getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
        return new ProcessBuilder(java.toString(), "-cp", classes.toString(), getClass().getName(),
                scenario, directory.resolve("started").toString());
    }

    private void assertReaped() throws Exception {
        long pid = Long.parseLong(Files.readString(directory.resolve("started")));
        assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false));
    }

    @Test
    void drainsDiagnosticsAndDecodesUtf8AcrossFragments() throws Exception {
        var reply = DwsProcess.capture(child("split"), LIMIT, 100);
        assertEquals(0, reply.exitCode());
        assertEquals("示例📘", reply.output());
        assertReaped();
    }

    @Test
    void oversizedInputIsReapedEvenIfWriterDoesNotExit() throws Exception {
        var failure = assertThrows(InputFailure.class,
                () -> DwsProcess.capture(child("oversized"), LIMIT, 100));
        assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        assertReaped();
    }

    @Test
    void truncatedUtf8IsNotConvertedToReplacementCharacter() throws Exception {
        var failure = assertThrows(InputFailure.class,
                () -> DwsProcess.capture(child("bad-encoding"), LIMIT, 100));
        assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        assertReaped();
    }

    @Test
    void unusableStopOutputRequiresAnIndependentStatusCheckAndNoResend() throws Exception {
        var owner = new DwsBinding("org", "user", DwsBinding.Kind.GROUP, "scope", "scope");
        var empty = "{\"identity\":{\"corp_id\":\"org\",\"user_id\":\"user\"},\"subscriptions\":[]}";
        var active = empty.replace("[]",
                "[{\"event_key\":\"user_im_message_receive_group\",\"subscribe_id\":\"one\"}]");
        var states = new ArrayDeque<>(List.of(empty, active, active, empty));
        var stops = new AtomicInteger();
        var malformed = child("bad-encoding");
        var lease = new DwsEventLease(owner, command -> {
            if ("status".equals(command.get(1))) return new DwsHistoryReader.Reply(0, states.remove());
            if (command.contains("--dry-run")) return new DwsHistoryReader.Reply(0, "{\"subscribe_id\":\"one\"}");
            assertEquals(List.of("event", "stop", "one"), command.subList(0, 3));
            assertTrue(command.contains("--yes"));
            stops.incrementAndGet();
            return DwsProcess.capture(malformed, LIMIT, 100);
        });
        assertTrue(lease.ready("[event] ready event_key=user_im_message_receive_group subscribe_id=one"));
        assertTrue(lease.release());
        assertTrue(lease.release());
        assertEquals(1, stops.get());
        assertTrue(states.isEmpty());
        assertReaped();
    }

    @Test
    void exitStatusIsPreservedWithoutStderr() throws Exception {
        var reply = DwsProcess.capture(child("error"), LIMIT, 100);
        assertEquals(2, reply.exitCode());
        assertEquals("", reply.output());
        assertReaped();
    }

    @Test
    void deadlineAlsoAppliesAfterStdoutCloses() throws Exception {
        var failure = assertThrows(InputFailure.class,
                () -> DwsProcess.capture(child("no-eof"), Duration.ofSeconds(2), 100));
        assertEquals(InputFailure.Reason.UNAVAILABLE, failure.reason());
        assertReaped();
    }

    @Test
    void cancellationDuringReadReapsChild() throws Exception {
        var error = new AtomicReference<Throwable>();
        ProcessBuilder child = child("block");
        var worker = Thread.ofVirtual().start(() -> {
            try {
                DwsProcess.capture(child, LIMIT, 100);
            } catch (Throwable failure) {
                error.set(failure);
            }
        });
        var marker = directory.resolve("started");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(7);
        while ((!Files.exists(marker) || Files.size(marker) == 0) && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        worker.interrupt();
        assertTrue(worker.join(Duration.ofSeconds(5)));
        assertInstanceOf(InterruptedException.class, error.get());
        assertReaped();
    }
}
