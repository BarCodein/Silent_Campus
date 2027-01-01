package org.quietcampus.app;

import org.quietcampus.desktop.StudyHandwriting;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.FutureTask;

/**
 * Adapts the existing HandwritingRenderer to the desktop's optional capability.
 * Deployment paths are read only from trusted process configuration and are never
 * part of a document or returned to the desktop. Only title and body are rendered.
 */
public final class StudyHandwritingAdapter implements StudyHandwriting {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT);
    private static final String PYTHON_ENV = "QUIETCAMPUS_HANDWRITING_PYTHON";
    private static final String SCRIPT_ENV = "QUIETCAMPUS_HANDWRITING_SCRIPT";
    private static final String RUNTIME_ENV = "QC_HOLOGRAPH_RUNTIME";
    private static final String CACHE_ENV = "QUIETCAMPUS_HANDWRITING_CACHE";
    private static final String STAGING_ENV = "QUIETCAMPUS_HANDWRITING_STAGING";

    private final Path interpreter;
    private final Path script;
    private final Path cache;
    private final Path staging;
    private final String runtime;
    private final HandwritingRenderer renderer;
    private final boolean configured;

    StudyHandwritingAdapter(Path interpreter, Path script, Path cache, Path staging, String runtime) {
        this.interpreter = interpreter.toAbsolutePath().normalize();
        this.script = script.toAbsolutePath().normalize();
        this.cache = cache.toAbsolutePath().normalize();
        this.staging = staging.toAbsolutePath().normalize();
        this.runtime = runtime;
        this.renderer = new HandwritingRenderer(this.interpreter, this.script);
        this.configured = filesAvailable();
    }

    /** Deployment-configured capability. Empty if any required local setting is absent or invalid. */
    public static Optional<StudyHandwriting> configured() {
        try {
            Path python = configuredPath(PYTHON_ENV);
            Path script = configuredPath(SCRIPT_ENV);
            String runtime = System.getenv(RUNTIME_ENV);
            if (python == null || script == null || runtime == null || runtime.isBlank()) {
                return Optional.empty();
            }
            Path cache = configuredPath(CACHE_ENV);
            Path staging = configuredPath(STAGING_ENV);
            String local = System.getenv("LOCALAPPDATA");
            if (cache == null && local != null && !local.isBlank()) {
                cache = Path.of(local, "QuietCampus", "Handwriting", "cache");
            }
            if (staging == null && local != null && !local.isBlank()) {
                staging = Path.of(local, "QuietCampus", "Handwriting", "staging");
            }
            if (cache == null || staging == null) return Optional.empty();
            StudyHandwritingAdapter adapter = new StudyHandwritingAdapter(python, script, cache, staging, runtime);
            return adapter.available() ? Optional.of(adapter) : Optional.empty();
        } catch (RuntimeException invalid) {
            return Optional.empty();
        }
    }

    private static Path configuredPath(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) return null;
        try {
            Path path = Path.of(value.strip());
            return path.isAbsolute() ? path.normalize() : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    @Override public boolean available() {
        return configured;
    }

    private boolean filesAvailable() {
        return runtime != null && !runtime.isBlank()
                && runtime.equals(System.getenv(RUNTIME_ENV))
                && Path.of(runtime).isAbsolute()
                && Files.isRegularFile(Path.of(runtime, "source", "holograph", "pyproject.toml"))
                && Files.isDirectory(Path.of(runtime, "tex", "TinyTeX", "bin", "windows"))
                && Files.isRegularFile(interpreter)
                && Files.isRegularFile(script, LinkOption.NOFOLLOW_LINKS)
                && (!Files.exists(cache) || Files.isDirectory(cache))
                && (!Files.exists(staging) || Files.isDirectory(staging));
    }

    /** Builds the only document text sent to the renderer: a Han title followed by the body. */
    static String markdownFor(String title, String body) {
        return HandwritingExportRequest.markdownFor(title, body);
    }

    @Override public Job start(String title, String body, Path folder, Style style, long seed, Duration timeout) {
        if (title == null || body == null || folder == null || style == null || timeout == null) {
            throw new NullPointerException("Handwriting request is incomplete");
        }
        if (timeout.isZero() || timeout.isNegative()) throw new IllegalArgumentException("Timeout must be positive");
        return new AdapterJob(() -> render(title, body, folder, style, seed, timeout));
    }

    private Export render(String title, String body, Path folder, Style style, long seed, Duration timeout)
            throws IOException, InterruptedException {
        Path inputDir = null;
        try {
            if (!filesAvailable()) throw new IOException("Handwriting configuration unavailable");
            String markdown = markdownFor(title, body);
            Path outFolder = folder.toAbsolutePath().normalize();
            if (outFolder.toString().startsWith("\\\\")
                    || !Files.isDirectory(outFolder, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Choose an existing local directory");
            }
            Files.createDirectories(staging);
            Files.createDirectories(cache);
            inputDir = Files.createTempDirectory(staging, "input-");
            Path input = inputDir.resolve("input.md");
            Files.writeString(input, markdown, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            Path jobDir = nextJobDirectory(outFolder);
            var rendered = renderer.renderBlocking(input, jobDir, cache,
                    HandwritingRenderer.Style.valueOf(style.name()), seed, timeout);
            return new Export(rendered.pages(), rendered.pdf(), rendered.manifest());
        } finally {
            if (inputDir != null) deleteInput(inputDir);
        }
    }

    private static Path nextJobDirectory(Path folder) throws IOException {
        String base = "手写导出-" + STAMP.format(LocalDateTime.now());
        for (int index = 1; index <= 100; index++) {
            Path candidate = folder.resolve(index == 1 ? base : base + "-" + index);
            if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) return candidate;
        }
        throw new IOException("Too many handwriting exports in this second");
    }

    private static void deleteInput(Path root) {
        try {
            if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return;
            Files.deleteIfExists(root.resolve("input.md"));
            Files.deleteIfExists(root);
        } catch (IOException ignored) {
        }
    }

    static final class AdapterJob implements Job {
        private final CompletableFuture<Export> done = new CompletableFuture<>();
        private final FutureTask<Export> task;

        AdapterJob(Callable<Export> render) {
            task = new FutureTask<>(render);
            Thread.ofPlatform().daemon(false).name("study-handwriting-adapter").start(() -> {
                // A cancelled Future reports completion before the renderer and input cleanup return.
                task.run();
                switch (task.state()) {
                    case SUCCESS -> done.complete(task.resultNow());
                    case CANCELLED -> done.cancel(false);
                    default -> done.completeExceptionally(new IOException("Handwriting export failed"));
                }
            });
        }

        @Override public CompletionStage<Export> done() {
            return done.minimalCompletionStage();
        }

        @Override public void cancel() {
            task.cancel(true);
        }
    }
}
