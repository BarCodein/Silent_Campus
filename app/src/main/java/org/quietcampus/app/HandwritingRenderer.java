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
        if (timeout.isNegative() || timeout.isZero() || style == null) throw new IllegalArgumentException();
        var task = new FutureTask<>(() -> run(input.toAbsolutePath().normalize(), job.toAbsolutePath().normalize(),
                cache.toAbsolutePath().normalize(), style, seed, timeout));
        Thread.ofVirtual().name("local-handwriting-export").start(task);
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

    private static Path file(Path dir, String name) throws IOException {
        Path path = dir.resolve(name);
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) == 0
                || !path.toRealPath().getParent().equals(dir.toRealPath()))
            throw new IOException("Missing or external renderer artifact");
        return path;
    }

    static Export verify(Path out, String digest, Style style, long seed) throws IOException {
        if (!Files.isDirectory(out, NOFOLLOW_LINKS) || !out.toRealPath().getParent().equals(out.getParent().toRealPath()))
            throw new IOException("Missing or external renderer directory");
        Path manifest = file(out, "manifest.json");
        if (Files.size(manifest) > 1024 * 1024) throw new IOException("Oversized manifest");
        try {
            var data = JsonParser.parseString(Files.readString(manifest)).getAsJsonObject();
            var names = data.getAsJsonArray("pages");
            if (!digest.equalsIgnoreCase(data.get("inputSha256").getAsString())
                    || !style.name().equals(data.get("style").getAsString())
                    || !Long.toString(seed).equals(data.get("seed").getAsString()) || names.isEmpty())
                throw new IOException("Mismatched rendering job");
            var pages = new java.util.ArrayList<Path>();
            for (var name : names) {
                String expected = "page-" + (pages.size() + 1) + ".png";
                if (!expected.equals(name.getAsString())) throw new IOException("Unexpected page sequence");
                var page = file(out, expected);
                try (var in = new java.io.DataInputStream(Files.newInputStream(page, NOFOLLOW_LINKS))) {
                    if (in.readLong() != 0x89504e470d0a1a0aL || in.readInt() != 13 || in.readInt() != 0x49484452
                            || in.readInt() != 1536 || in.readInt() != 2048) throw new IOException("Invalid PNG page");
                }
                pages.add(page);
            }
            Path pdf = file(out, "document.pdf");
            try (var in = new java.io.DataInputStream(Files.newInputStream(pdf, NOFOLLOW_LINKS))) {
                if (in.readInt() != 0x25504446 || in.readByte() != '-') throw new IOException("Invalid PDF");
            }
            return new Export(pages, pdf, manifest);
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid renderer manifest");
        }
    }
}
