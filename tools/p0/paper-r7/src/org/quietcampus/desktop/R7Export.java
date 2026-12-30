package org.quietcampus.desktop;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;

/** Atomic output for round-seven pages. It mirrors StudyExport publishing rules. */
final class R7Export {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss", Locale.ROOT);

    record Result(Path directory, int pages) {}

    @FunctionalInterface
    interface Encoder {
        void encode(BufferedImage page, OutputStream output) throws IOException;
    }

    @FunctionalInterface
    private interface FileWriter {
        void write(Path staging, List<Path> created) throws IOException;
    }

    private R7Export() {}

    static Result pdf(R7Paper paper, Path folder, Clock clock) throws IOException {
        return publish(paper, folder, clock, "作业文档-", (staging, files) -> {
            var destination = staging.resolve("作业.pdf");
            try (var out = Files.newOutputStream(destination, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                files.add(destination);
                R7Pdf.write(paper, out);
            }
        });
    }

    static Result png(R7Paper paper, Path folder, Clock clock) throws IOException {
        return publish(paper, folder, clock, "作业图片-", (staging, files) -> {
            for (int i = 0; i < paper.count(); i++) {
                check();
                var file = staging.resolve(String.format(Locale.ROOT, "%02d.png", i + 1));
                var page = paper.render(i);
                try (var output = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                    files.add(file);
                    encode(page, output);
                } finally {
                    page.flush();
                }
            }
        });
    }

    static Result write(R7Paper paper, Path folder, Clock clock, Encoder encoder) throws IOException {
        return publish(paper, folder, clock, "作业图片-", (staging, files) -> {
            for (int i = 0; i < paper.count(); i++) {
                check();
                var file = staging.resolve(String.format(Locale.ROOT, "%02d.png", i + 1));
                var page = paper.render(i);
                try (var output = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                    files.add(file);
                    encoder.encode(page, output);
                } finally {
                    page.flush();
                }
            }
        });
    }

    private static Result publish(R7Paper paper, Path folder, Clock clock, String prefix,
                                  FileWriter writer) throws IOException {
        check();
        if (!folder.isAbsolute() || folder.toString().startsWith("\\\\")
                || !Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Choose an existing local directory");
        }
        var parent = folder.toRealPath();
        var name = prefix + STAMP.withZone(clock.getZone()).format(clock.instant());
        var pending = Files.createTempDirectory(parent, ".qc-export-");
        List<Path> created = new ArrayList<>();
        try {
            writer.write(pending, created);
            check();
            for (int index = 1; index <= 100; index++) {
                var destination = parent.resolve(index == 1 ? name : name + "-" + index);
                try {
                    Files.move(pending, destination);
                    return new Result(destination, paper.count());
                } catch (FileAlreadyExistsException occupied) {
                    // A second export in this second gets a fresh directory.
                }
            }
            throw new IOException("Too many exports in this second");
        } catch (IOException | RuntimeException error) {
            for (var file : created) {
                try { Files.deleteIfExists(file); }
                catch (IOException cleanup) { error.addSuppressed(cleanup); }
            }
            try { Files.deleteIfExists(pending); }
            catch (IOException cleanup) { error.addSuppressed(cleanup); }
            throw error;
        }
    }

    private static void check() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
    }

    private static void encode(BufferedImage page, OutputStream output) throws IOException {
        try (var stream = new MemoryCacheImageOutputStream(output)) {
            if (!ImageIO.write(page, "png", stream)) throw new IOException("No PNG writer");
        }
    }
}
