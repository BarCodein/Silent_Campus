package org.quietcampus.app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Only small local setup records cross the pipe. No user material is interpolated into the command. */
final class WindowsProtection implements PersonalVault.Protection {
    private static final int MAX_BYTES = 65536;
    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    private static final String TEMPLATE = """
            $ErrorActionPreference = 'Stop'
            Add-Type -AssemblyName System.Security
            $data = [Convert]::FromBase64String([Console]::ReadLine())
            $result = [Security.Cryptography.ProtectedData]::%s(
                $data, $null, [Security.Cryptography.DataProtectionScope]::CurrentUser)
            [Console]::Write([Convert]::ToBase64String($result))
            """;

    @Override
    public byte[] protect(byte[] plain) throws IOException, InterruptedException {
        return invoke(plain, true);
    }

    @Override
    public byte[] unprotect(byte[] sealed) throws IOException, InterruptedException {
        return invoke(sealed, false);
    }

    private byte[] invoke(byte[] data, boolean protect) throws IOException, InterruptedException {
        String windows = System.getenv("SystemRoot");
        if (windows == null || data.length == 0 || data.length > MAX_BYTES) throw failure();
        Path shell = Path.of(windows, "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
        if (!shell.isAbsolute() || !Files.isRegularFile(shell)) throw failure();
        String script = TEMPLATE.formatted(protect ? "Protect" : "Unprotect");
        var child = new ProcessBuilder(shell.toString(), "-NoLogo", "-NoProfile", "-NonInteractive",
                "-Command", script).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        byte[] encoded = Base64.getEncoder().encode(data);
        var io = new FutureTask<>(() -> {
            try (var out = child.getOutputStream()) {
                out.write(encoded);
                out.write('\n');
            }
            try (var in = child.getInputStream()) {
                byte[] bytes = in.readNBytes(MAX_BYTES * 2);
                try {
                    if (bytes.length == 0 || bytes.length >= MAX_BYTES * 2) throw failure();
                    return Base64.getDecoder().decode(bytes);
                } finally {
                    Arrays.fill(bytes, (byte) 0);
                }
            }
        });
        try {
            Thread.ofVirtual().name("personal-dpapi").start(io);
            byte[] result = io.get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            if (!child.waitFor(3, TimeUnit.SECONDS) || child.exitValue() != 0
                    || result.length == 0 || result.length > MAX_BYTES) {
                Arrays.fill(result, (byte) 0);
                throw failure();
            }
            return result;
        } catch (ExecutionException | TimeoutException failed) {
            throw failure();
        } finally {
            if (child.isAlive()) child.destroyForcibly();
            io.cancel(true);
            Arrays.fill(encoded, (byte) 0);
        }
    }

    private static IOException failure() {
        return new IOException("Windows current-user data protection unavailable");
    }
}
