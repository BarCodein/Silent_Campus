package org.quietcampus.app;

import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Opt-in local renderer. The interpreter and script are deployment settings, never document input. */
public final class HandwritingRenderer {
    public enum Style { A, C, E }

    public record Export(List<Path> pages, Path pdf, Path manifest) {
        public Export { pages = List.copyOf(pages); }
        @Override public String toString() { return "Export[pages=" + pages.size() + "]"; }
    }

    private final Path interpreter;
    private final Path script;

    public HandwritingRenderer(Path interpreter, Path script) {
        this.interpreter = interpreter.toAbsolutePath().normalize();
        this.script = script.toAbsolutePath().normalize();
    }

    /** A fresh job directory under an existing parent. Failed jobs never replace a previous export. */
    public Future<Export> render(Path input, Path job, Path cache, Style style, long seed, Duration timeout) {
        return render(input, job, cache, style, seed, timeout, () -> {});
    }

    Future<Export> render(Path input, Path job, Path cache, Style style, long seed, Duration timeout,
                          Runnable releaseInput) {
        if (timeout.isNegative() || timeout.isZero() || style == null) throw new IllegalArgumentException();
        var task = new FutureTask<>(() -> run(input.toAbsolutePath().normalize(), job.toAbsolutePath().normalize(),
                cache.toAbsolutePath().normalize(), style, seed, timeout));
        // cancel(true) completes the Future before the process cleanup in run() has finished.
        // Keep normal JVM shutdown from abandoning the child or releasing its input too early.
        Thread.ofPlatform().daemon(false).name("local-handwriting-export").start(() -> {
            try {
                task.run();
            } finally {
                releaseInput.run();
            }
        });
        return task;
    }

    private Export run(Path input, Path job, Path cache, Style style, long seed, Duration timeout)
            throws IOException, InterruptedException {
        if (!Files.isRegularFile(input, NOFOLLOW_LINKS) || !Files.isRegularFile(script, NOFOLLOW_LINKS)
                || !Files.isRegularFile(interpreter) || cache.startsWith(job) || job.startsWith(cache))
            throw new IOException("Invalid rendering configuration");
        String digest = digest(input);
        Files.createDirectory(job);
        Path work = Files.createDirectory(job.resolve("work"));
        Path out = job.resolve("output");
        ProcessBuilder builder = new ProcessBuilder(interpreter.toString(), "-B", script.toString(),
                "--input", input.toString(), "--out", out.toString(), "--seed", Long.toString(seed),
                "--style", style.name(), "--cache", cache.toString());
        builder.directory(work.toFile());
        builder.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
        var env = builder.environment();
        env.put("PYTHONUTF8", "1");
        env.put("PYTHONDONTWRITEBYTECODE", "1");
        env.remove("PYTHONPATH");
        for (String name : List.of("TMP", "TEMP", "TMPDIR", "MPLCONFIGDIR", "XDG_CACHE_HOME", "HOME"))
            env.put(name, work.toString());
        if (Thread.interrupted()) throw new InterruptedException();
        var process = builder.start();
        try {
            process.getOutputStream().close();
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS))
                throw new IOException("Renderer timed out");
            if (process.exitValue() != 0) throw new IOException("Renderer stopped (" + process.exitValue() + ")");
        } finally {
            if (process.isAlive()) {
                var children = process.descendants().toList();
                process.destroyForcibly();
                for (var child : children.reversed()) if (child.isAlive()) child.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        }
        if (Thread.interrupted()) throw new InterruptedException();
        if (!digest.equals(digest(input))) throw new IOException("Input changed during export");
        return verify(out, digest, style, seed);
    }

    static String digest(Path path) throws IOException {
        try (var stream = Files.newInputStream(path, NOFOLLOW_LINKS)) {
            var hash = MessageDigest.getInstance("SHA-256");
            var bytes = new byte[8192];
            int n;
            while ((n = stream.read(bytes)) != -1) hash.update(bytes, 0, n);
            return HexFormat.of().formatHex(hash.digest());
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    static Export verify(Path out, String digest, Style style, long seed) throws IOException {
        return HandwritingExportArtifacts.verify(out, digest, style, seed);
    }
}
