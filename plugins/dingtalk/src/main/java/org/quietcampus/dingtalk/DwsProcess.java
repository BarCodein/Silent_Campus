package org.quietcampus.dingtalk;

import org.quietcampus.api.InputFailure;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** A single bounded child per request. No console, inherited standard input or diagnostic logging. */
final class DwsProcess implements DwsHistoryReader.Runner {
    private final Path executable;
    private final Duration timeout;
    private final int maxBytes;

    DwsProcess(Path executable, Duration timeout, int maxBytes) {
        if (!executable.isAbsolute() || executable.getFileName() == null
                || !executable.getFileName().toString().equalsIgnoreCase("dws.exe")) {
            throw new IllegalArgumentException("Select an absolute path to dws.exe");
        }
        if (!timeout.isPositive() || timeout.compareTo(Duration.ofMinutes(2)) > 0
                || maxBytes < 1 || maxBytes > 16 * 1024 * 1024) {
            throw new IllegalArgumentException("Invalid process limits");
        }
        this.executable = executable.normalize();
        this.timeout = timeout;
        this.maxBytes = maxBytes;
    }

    @Override
    public DwsHistoryReader.Reply run(DwsHistoryCommand command) throws InputFailure, InterruptedException {
        return execute(command.arguments());
    }

    void verify(DwsBinding binding) throws InputFailure, InterruptedException {
        var status = execute(java.util.List.of("auth", "status", "--profile",
                binding.organizationId() + ":" + binding.userId(), "--format", "json", "--timeout", "10"));
        DwsHistoryDecoder.verifyProfile(status, binding);
    }

    DwsEventLease prepare(DwsBinding binding) throws InputFailure, InterruptedException {
        return new DwsEventLease(binding, this::execute);
    }

    DwsDirectory directory() {
        return new DwsDirectory(this::execute);
    }

    private DwsHistoryReader.Reply execute(java.util.List<String> arguments) throws InputFailure, InterruptedException {
        if (Thread.interrupted()) throw new InterruptedException();
        if (!Files.isRegularFile(executable)) throw unavailable();
        var parts = new ArrayList<String>();
        parts.add(executable.toString());
        parts.addAll(arguments);
        var builder = new ProcessBuilder(parts);
        builder.environment().put("DWS_NO_UPDATE_CHECK", "1");
        return capture(builder, timeout, maxBytes);
    }

    /** Package visibility lets tests run a synthetic JVM child without installing or invoking DWS. */
    static DwsHistoryReader.Reply capture(ProcessBuilder builder, Duration timeout, int maxBytes)
            throws InterruptedException, InputFailure {
        if (Thread.interrupted()) throw new InterruptedException();
        long deadline = System.nanoTime() + timeout.toNanos();
        Process process;
        try {
            process = builder.redirectErrorStream(false).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException | SecurityException e) {
            throw unavailable();
        }
        var stdout = new FutureTask<>(() -> process.getInputStream().readNBytes(maxBytes + 1));
        try {
            process.getOutputStream().close();
            Thread.ofVirtual().name("dws-history-read").start(stdout);
            byte[] bytes = stdout.get(remaining(deadline), TimeUnit.NANOSECONDS);
            if (bytes.length > maxBytes) throw HistoryWindow.invalid();
            if (!process.waitFor(remaining(deadline), TimeUnit.NANOSECONDS)) throw unavailable();
            String body = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return new DwsHistoryReader.Reply(process.exitValue(), body);
        } catch (CharacterCodingException malformed) {
            throw HistoryWindow.invalid();
        } catch (IOException | TimeoutException | ExecutionException failure) {
            throw unavailable();
        } finally {
            stdout.cancel(true);
            if (process.isAlive()) {
                process.destroyForcibly();
                if (!process.waitFor(3, TimeUnit.SECONDS)) throw unavailable();
            }
            try {
                process.getInputStream().close();
            } catch (IOException ignored) {
                // The child has exited, so a closed pipe is expected during cancellation.
            }
        }
    }

    private static long remaining(long deadline) throws TimeoutException {
        long left = deadline - System.nanoTime();
        if (left <= 0) throw new TimeoutException();
        return left;
    }

    private static InputFailure unavailable() {
        return new InputFailure(InputFailure.Reason.UNAVAILABLE);
    }
}
