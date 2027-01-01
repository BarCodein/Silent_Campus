package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class HandwritingRendererTest {
    @TempDir Path dir;

    @Test void verifiesInputOrderAndPageDimensions() throws Exception {
        Path markdown = Files.writeString(dir.resolve("input.md"), "示例");
        String digest = HandwritingRenderer.digest(markdown);
        var style = HandwritingRenderer.Style.C;
        Path manifest = dir.resolve("manifest.json");
        String json = """
                {"style":"C","seed":10,"inputSha256":"%s","pages":["page-1.png"]}
                """.formatted(digest);
        Files.writeString(manifest, json);
        Files.writeString(dir.resolve("document.pdf"), "%PDF-1.7");
        var bitmap = new java.awt.image.BufferedImage(1536, 2048, java.awt.image.BufferedImage.TYPE_BYTE_GRAY);
        Path png = dir.resolve("page-1.png");
        javax.imageio.ImageIO.write(bitmap, "png", png.toFile());
        var result = HandwritingRenderer.verify(dir, digest, style, 10);
        assertEquals(png, result.pages().getFirst());
        assertThrows(IOException.class, () -> HandwritingRenderer.verify(dir, "changed", style, 10));
        assertThrows(IOException.class, () -> HandwritingRenderer.verify(dir, digest, style, 11));
        Files.writeString(manifest, json.replace("page-1.png", "../page-1.png"));
        assertThrows(IOException.class, () -> HandwritingRenderer.verify(dir, digest, style, 10));
        Files.writeString(manifest, json);
        javax.imageio.ImageIO.write(bitmap.getSubimage(0, 0, 100, 110), "png", png.toFile());
        assertThrows(IOException.class, () -> HandwritingRenderer.verify(dir, digest, style, 10));
    }

    @Test void existingJobIsNeverReplaced() throws Exception {
        Path input = Files.writeString(dir.resolve("input.md"), "合成稿");
        Path job = Files.createDirectory(dir.resolve("old"));
        Path old = Files.writeString(job.resolve("keep"), "saved");
        var renderer = new HandwritingRenderer(input, input);
        var task = renderer.render(input, job, dir.resolve("cache"),
                HandwritingRenderer.Style.C, 0, Duration.ofSeconds(3));
        var failure = assertThrows(ExecutionException.class, task::get);
        assertInstanceOf(java.nio.file.FileAlreadyExistsException.class, failure.getCause());
        assertEquals("saved", Files.readString(old));
    }

    @Test void cancelledExportReleasesInputOnWorkerBeforeJvmExit() throws Exception {
        // No interpreter is needed. An absent input fails before any process can start.
        var missing = dir.resolve("missing");
        var renderer = new HandwritingRenderer(missing, missing);
        var started = new CompletableFuture<Thread>();
        var cleaning = new java.util.concurrent.CountDownLatch(1);
        var release = new CompletableFuture<Void>();
        var job = new StudyHandwritingAdapter.AdapterJob(() -> {
            started.complete(Thread.currentThread());
            try {
                renderer.renderBlocking(missing, dir.resolve("job"), dir.resolve("cache"),
                        HandwritingRenderer.Style.C, 0, Duration.ofSeconds(3));
                return null;
            } finally {
                cleaning.countDown();
                release.orTimeout(5, TimeUnit.SECONDS).join();
            }
        });
        var worker = started.get(5, TimeUnit.SECONDS);
        assertFalse(worker.isDaemon());
        assertNotEquals(Thread.currentThread(), worker);
        assertTrue(cleaning.await(5, TimeUnit.SECONDS));
        var done = job.done().toCompletableFuture();
        job.cancel();
        assertFalse(done.isDone());
        release.complete(null);
        assertInstanceOf(CancellationException.class,
                assertThrows(ExecutionException.class,
                        () -> done.get(5, TimeUnit.SECONDS)).getCause());
        assertFalse(Files.exists(dir.resolve("job")));
    }
}
