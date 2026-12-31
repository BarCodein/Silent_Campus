package org.quietcampus.desktop;

import org.quietcampus.desktop.WorkspaceStudy.Draft;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Round-eight C experiment entry point. Every output stays below target-round8/C, inputs are
 * synthetic, and approved external fonts are registered only inside this JVM process.
 */
public final class PaperR8 {
    static final long SEED = 20261231L;
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-12-31T00:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private static final Path REPO_ROOT = Path.of("").toAbsolutePath().normalize();
    private static final Path TARGET = REPO_ROOT.resolve("target-round8/C");
    private static final int CROP_X = 40;
    private static final int CROP_Y = 40;
    private static final int CROP_WIDTH = 1110;
    private static final double CROP_SCALE = 0.4;

    private record Export(Path root, Path pngDirectory, Path pdfFile, Path readbackDirectory,
                          int pages, List<String> pageHashes, long composeMs, long pngMs,
                          long pdfMs, long readbackMs) {
    }

    private record ExportR7(Path root, Path pngDirectory, Path pdfFile, Path readbackDirectory,
                            int pages, List<String> pageHashes, long composeMs, long pngMs,
                            long pdfMs, long readbackMs, int formulaTransforms,
                            int formulaFallbacks, double maxFormulaAxisDeviation) {
    }

    private record FontCase(String slug, String label, String family, List<String> families,
                            R8FontAudit.FileInfo info) {
    }

    private record LabCase(String slug, String label, R8GlyphBank bank, long seed) {
    }

    private PaperR8() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length >= 2 && args[0].equals("local")) {
            local(normalizeRun(Path.of(args[1])));
        } else if (args.length == 3 && args[0].equals("fonts")) {
            fonts(normalizeRun(Path.of(args[1])), Path.of(args[2]));
        } else if (args.length == 3 && args[0].equals("self")) {
            self(normalizeRun(Path.of(args[1])), Path.of(args[2]));
        } else {
            throw new IllegalArgumentException(
                    "Usage: local <run-dir> | fonts <run-dir> <approved-font-dir> | self <run-dir> <font-file>");
        }
    }

    private static Path normalizeRun(Path requested) throws IOException {
        Path absolute = requested.toAbsolutePath().normalize();
        if (!absolute.startsWith(TARGET) || absolute.equals(TARGET)) {
            throw new IllegalArgumentException("Output must stay below target-round8/C");
        }
        Files.createDirectories(absolute);
        return absolute;
    }

    private static Path freshDirectory(Path directory) throws IOException {
        if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("Refusing to overwrite " + display(directory));
        }
        Files.createDirectories(directory);
        return directory;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException("Check failed: " + message);
    }

    private static String display(Path path) {
        Path absolute = path.toAbsolutePath().normalize();
        return (absolute.startsWith(REPO_ROOT) ? REPO_ROOT.relativize(absolute) : absolute)
                .toString().replace('\\', '/');
    }

    private static String ms(long nanos) {
        return String.format(Locale.ROOT, "%.1f", nanos / 1_000_000.0);
    }

    private static String hash(Path file) throws IOException {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)))
                    .toUpperCase(Locale.ROOT);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    private static String pixelHash(BufferedImage image) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            int[] row = new int[image.getWidth()];
            for (int y = 0; y < image.getHeight(); y++) {
                image.getRGB(0, y, row.length, 1, row, 0, row.length);
                for (int pixel : row) {
                    digest.update((byte) (pixel >>> 16));
                    digest.update((byte) (pixel >>> 8));
                    digest.update((byte) pixel);
                }
            }
            return HexFormat.of().formatHex(digest.digest()).toUpperCase(Locale.ROOT);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    private static boolean samePixels(BufferedImage left, BufferedImage right) {
        if (left.getWidth() != right.getWidth() || left.getHeight() != right.getHeight()) return false;
        int[] a = new int[left.getWidth()];
        int[] b = new int[left.getWidth()];
        for (int y = 0; y < left.getHeight(); y++) {
            left.getRGB(0, y, a.length, 1, a, 0, a.length);
            right.getRGB(0, y, b.length, 1, b, 0, b.length);
            for (int x = 0; x < a.length; x++) if (a[x] != b[x]) return false;
        }
        return true;
    }

    private static boolean sameRegion(BufferedImage left, BufferedImage right, R8FallbackLab.Rect rect) {
        for (int y = rect.y(); y < rect.y() + rect.height(); y++) {
            for (int x = rect.x(); x < rect.x() + rect.width(); x++) {
                if (left.getRGB(x, y) != right.getRGB(x, y)) return false;
            }
        }
        return true;
    }

    private static List<Path> pngFiles(Path directory) throws IOException {
        try (var stream = Files.list(directory)) {
            return stream.filter(path -> path.getFileName().toString().endsWith(".png"))
                    .sorted().toList();
        }
    }

    private static Path firstPage(Export export) throws IOException {
        var files = pngFiles(export.pngDirectory());
        require(!files.isEmpty(), "export has PNG pages: " + display(export.root()));
        return files.get(0);
    }

    private static Path firstPage(ExportR7 export) throws IOException {
        var files = pngFiles(export.pngDirectory());
        require(!files.isEmpty(), "export has PNG pages: " + display(export.root()));
        return files.get(0);
    }

    private static Export exportStudy(Path root, String label, String content, Draft draft,
                                      List<String> families) throws IOException {
        freshDirectory(root);
        Path pngFolder = Files.createDirectory(root.resolve("png"));
        Path pdfFolder = Files.createDirectory(root.resolve("pdf"));
        long t0 = System.nanoTime();
        StudyPaper paper = StudyPaper.compose(draft, List.copyOf(families));
        long t1 = System.nanoTime();
        StudyExport.Result png = StudyExport.png(paper, pngFolder, CLOCK);
        long t2 = System.nanoTime();
        StudyExport.Result pdf = StudyExport.pdf(paper, pdfFolder, CLOCK);
        long t3 = System.nanoTime();
        Path pdfFile = pdf.directory().resolve("作业.pdf");
        var document = PaperPdfReadback.read(pdfFile, root.resolve("readback"));
        long t4 = System.nanoTime();
        var pngs = pngFiles(png.directory());
        require(png.pages() == paper.count() && pdf.pages() == paper.count(),
                "export page count " + label);
        require(document.pages() == paper.count() && document.images().size() == paper.count(),
                "readback page count " + label);
        require(pngs.size() == paper.count(), "PNG file count " + label);
        var hashes = new ArrayList<String>();
        for (int index = 0; index < paper.count(); index++) {
            var pngImage = R8Images.read(pngs.get(index));
            require(samePixels(pngImage, document.images().get(index)),
                    "PDF readback pixels page " + (index + 1) + " " + label);
            hashes.add(hash(pngs.get(index)));
            R8Images.writePng(document.images().get(index),
                    root.resolve("readback").resolve(String.format(Locale.ROOT, "%02d.png", index + 1)));
        }
        var result = new Export(root, png.directory(), pdfFile, root.resolve("readback"),
                paper.count(), List.copyOf(hashes), (t1 - t0) / 1_000_000,
                (t2 - t1) / 1_000_000, (t3 - t2) / 1_000_000, (t4 - t3) / 1_000_000);
        var summary = new StringBuilder();
        summary.append("label: ").append(label).append('\n');
        summary.append("content: ").append(content).append('\n');
        summary.append("families: ").append(String.join(", ", families)).append('\n');
        summary.append("pages: ").append(paper.count()).append('\n');
        summary.append("compose_ms: ").append(ms(t1 - t0)).append('\n');
        summary.append("png_export_ms: ").append(ms(t2 - t1)).append('\n');
        summary.append("pdf_export_ms: ").append(ms(t3 - t2)).append('\n');
        summary.append("readback_ms: ").append(ms(t4 - t3)).append('\n');
        summary.append("pdf_readback: exact_pixels\n");
        summary.append("pdf_readback_kind: project image-only PDF parser, not an independent viewer\n");
        summary.append("pdf_media_box: ").append(document.widthPoints()).append(' ')
                .append(document.heightPoints()).append('\n');
        summary.append("png_directory: ").append(display(png.directory())).append('\n');
        summary.append("pdf_file: ").append(display(pdfFile)).append('\n');
        summary.append("pdf_sha256: ").append(hash(pdfFile)).append('\n');
        for (int index = 0; index < hashes.size(); index++) {
            summary.append(String.format(Locale.ROOT, "page_%02d_sha256: %s%n",
                    index + 1, hashes.get(index)));
        }
        Files.writeString(root.resolve("summary.txt"), summary.toString(), StandardCharsets.UTF_8);
        return result;
    }

    private static void requireSameExport(Export first, Export second, String name) {
        require(first.pages() == second.pages(), name + " page count");
        require(first.pageHashes().equals(second.pageHashes()), name + " page pixels");
    }

    private static void local(Path run) throws Exception {
        Path inputs = freshDirectory(run.resolve("inputs"));
        Path bodyInput = inputs.resolve("shared-body.md");
        Path formulaInput = inputs.resolve("shared-formula.md");
        Files.writeString(bodyInput, R8Sample.sharedBody().body(), StandardCharsets.UTF_8);
        Files.writeString(formulaInput, R8Sample.sharedFormula().body(), StandardCharsets.UTF_8);
        Files.writeString(inputs.resolve("summary.txt"),
                "shared-body.md sha256: " + hash(bodyInput) + "\n"
                        + "shared-formula.md sha256: " + hash(formulaInput) + "\n"
                        + "encoding: UTF-8 without BOM; synthetic material only\n",
                StandardCharsets.UTF_8);
        Path javaRoot = run.resolve("java").resolve("stkaiti");
        var shortExport = exportStudy(javaRoot.resolve("short"), "STKaiti", "R8Sample.fontCompare()",
                R8Sample.fontCompare(), List.of("STKaiti", "KaiTi"));
        var longExport = exportStudy(javaRoot.resolve("long"), "STKaiti", "R7Sample.note()",
                R7Sample.note(), List.of("STKaiti", "KaiTi"));

        Path c84 = freshDirectory(run.resolve("c84"));
        Path tiles = Files.createDirectory(c84.resolve("tiles"));
        var zhen0 = tile('振', 0);
        var zhen1 = tile('振', 1);
        var ping0 = tile('平', 0);
        var ping1 = tile('平', 1);
        var blank = blankTile();
        R8Images.writePng(zhen0, tiles.resolve("zhen-0.png"));
        R8Images.writePng(zhen1, tiles.resolve("zhen-1.png"));
        R8Images.writePng(ping0, tiles.resolve("ping-0.png"));
        R8Images.writePng(ping1, tiles.resolve("ping-1.png"));
        R8Images.writePng(blank, tiles.resolve("fu-blank.png"));
        var tilePanels = List.of(
                new R8Images.Panel("振 variant 0 U+632F", enlarged(zhen0)),
                new R8Images.Panel("振 variant 1 U+632F", enlarged(zhen1)),
                new R8Images.Panel("平 variant 0 U+5E73", enlarged(ping0)),
                new R8Images.Panel("平 variant 1 U+5E73", enlarged(ping1)),
                new R8Images.Panel("复 blank U+590D", enlarged(blank)));
        R8Images.writePng(R8Images.contactSheet("Synthetic placeholder glyph tiles", tilePanels, 3),
                tiles.resolve("sheet.png"));

        R8GlyphBank partialBank = R8GlyphBank.builder()
                .add('振', zhen0).add('振', zhen1)
                .add('平', ping0).add('平', ping1)
                .add('复', blank)
                .corrupt('声')
                .expect('量')
                .build();
        R8GlyphBank badOnlyBank = R8GlyphBank.builder()
                .add('复', blank)
                .corrupt('声')
                .expect('量')
                .build();
        var cases = new ArrayList<LabCase>();
        cases.add(new LabCase("no-bank", "No glyph bank", null, SEED));
        cases.add(new LabCase("partial", "Partial hits and invalid tiles", partialBank, SEED));
        cases.add(new LabCase("bad-only", "Invalid and missing only", badOnlyBank, SEED));
        cases.add(new LabCase("same-seed", "Partial bank, same seed", partialBank, SEED));
        cases.add(new LabCase("other-seed", "Partial bank, other seed", partialBank, SEED + 1));

        Path pages = Files.createDirectory(c84.resolve("pages"));
        var rendered = new LinkedHashMap<String, R8FallbackLab.Result>();
        var images = new ArrayList<BufferedImage>();
        for (var item : cases) {
            var result = R8FallbackLab.render(item.bank(), item.seed(), List.of("STKaiti"));
            rendered.put(item.slug(), result);
            images.add(result.image());
            R8Images.writePng(result.image(), pages.resolve(item.slug() + ".png"));
        }
        Path labPdf = c84.resolve("pages.pdf");
        try (var out = Files.newOutputStream(labPdf, StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE)) {
            R8Pdf.write(images, out);
        }
        var labDocument = PaperPdfReadback.read(labPdf, c84.resolve("readback"));
        require(labDocument.pages() == images.size(), "C84 PDF page count");
        for (int index = 0; index < images.size(); index++) {
            require(samePixels(images.get(index), labDocument.images().get(index)),
                    "C84 PDF readback pixels page " + (index + 1));
        }

        var noBank = rendered.get("no-bank");
        var partial = rendered.get("partial");
        var badOnly = rendered.get("bad-only");
        var sameSeed = rendered.get("same-seed");
        var otherSeed = rendered.get("other-seed");
        require(partial.stats().hits() == 19, "partial hit count");
        require(partial.stats().absent() == 7, "partial absent count");
        require(partial.stats().blank() == 2, "partial blank count");
        require(partial.stats().corrupt() == 6, "partial corrupt count");
        require(partial.stats().maxMetricDelta() == 0.0, "partial metric delta");
        require(badOnly.stats().hits() == 0, "bad-only hit count");
        require(badOnly.stats().absent() == 7, "bad-only absent count");
        require(badOnly.stats().blank() == 2, "bad-only blank count");
        require(badOnly.stats().corrupt() == 6, "bad-only corrupt count");
        require(badOnly.stats().maxMetricDelta() == 0.0, "bad-only metric delta");
        var zhenUse0 = partial.stats().variantUse().getOrDefault("U+632F#0", 0);
        var zhenUse1 = partial.stats().variantUse().getOrDefault("U+632F#1", 0);
        var pingUse0 = partial.stats().variantUse().getOrDefault("U+5E73#0", 0);
        var pingUse1 = partial.stats().variantUse().getOrDefault("U+5E73#1", 0);
        require(zhenUse0 > 0 && zhenUse1 > 0, "振 uses both variants");
        require(pingUse0 > 0 && pingUse1 > 0, "平 uses both variants");
        require(samePixels(noBank.image(), badOnly.image()), "bad-only equals no-bank");
        require(!samePixels(noBank.image(), partial.image()), "partial differs from no-bank");
        require(samePixels(partial.image(), sameSeed.image()), "same seed is stable");
        require(!samePixels(partial.image(), otherSeed.image()), "other seed changes body glyphs");
        for (var entry : rendered.entrySet()) {
            require(entry.getValue().image().getWidth() == R8FallbackLab.WIDTH
                            && entry.getValue().image().getHeight() == R8FallbackLab.HEIGHT,
                    "lab page size " + entry.getKey());
        }
        var regions = noBank.formulaRegions();
        require(regions.size() == 2, "two formula regions");
        for (var entry : rendered.entrySet()) {
            require(entry.getValue().formulaRegions().equals(regions),
                    "formula rectangles " + entry.getKey());
            for (var rect : regions) {
                require(sameRegion(noBank.image(), entry.getValue().image(), rect),
                        "formula region pixels " + entry.getKey());
            }
        }
        for (var rect : regions) {
            require(sameRegion(noBank.image(), partial.image(), rect), "formula unchanged with partial bank");
        }

        Path crops = Files.createDirectory(c84.resolve("crops"));
        var cropPanels = new ArrayList<R8Images.Panel>();
        for (var item : cases) {
            var page = rendered.get(item.slug()).image();
            var crop = R8Images.crop3x4(page, CROP_X, CROP_Y, CROP_WIDTH, CROP_SCALE);
            R8Images.writePng(crop, crops.resolve(item.slug() + ".png"));
            cropPanels.add(new R8Images.Panel(item.label(), crop));
        }
        R8Images.writePng(R8Images.contactSheet(
                "Synthetic glyph bank fallback - same 3:4 region (no stretching)", cropPanels, 3),
                c84.resolve("compare-3x4.png"));
        var overviewPanels = new ArrayList<R8Images.Panel>();
        for (var item : cases) {
            var page = rendered.get(item.slug()).image();
            var small = R8Images.crop(page, 0, 0, page.getWidth(), page.getHeight(), 0.24, 0.24);
            overviewPanels.add(new R8Images.Panel(item.label(), small));
        }
        R8Images.writePng(R8Images.contactSheet("Synthetic glyph bank fallback - full pages",
                overviewPanels, 3), c84.resolve("overview.png"));

        var summary = new StringBuilder();
        summary.append("section: C84 synthetic glyph bank laboratory\n");
        summary.append("page_px: ").append(R8FallbackLab.WIDTH).append('x')
                .append(R8FallbackLab.HEIGHT).append('\n');
        summary.append("body_font_px: ").append(R8FallbackLab.BODY).append('\n');
        summary.append("formula_font_px: ").append(R8FallbackLab.FORMULA_SIZE).append('\n');
        summary.append("paper: RULED, ink #1C3963, fixed baselines 236,306,376,446,850; formulas 570,710\n");
        summary.append("tile_px: 64x64 ARGB, transparent background\n");
        summary.append("crop: x=").append(CROP_X).append(" y=").append(CROP_Y)
                .append(" width=").append(CROP_WIDTH).append(" height=")
                .append(CROP_WIDTH * 4 / 3).append(" scale=").append(CROP_SCALE)
                .append(" (3:4)\n");
        summary.append("no_bank: hits=").append(noBank.stats().hits())
                .append(" max_metric_delta=").append(noBank.stats().maxMetricDelta()).append('\n');
        summary.append("partial: hits=").append(partial.stats().hits())
                .append(" absent=").append(partial.stats().absent())
                .append(" blank=").append(partial.stats().blank())
                .append(" corrupt=").append(partial.stats().corrupt())
                .append(" max_metric_delta=").append(partial.stats().maxMetricDelta()).append('\n');
        summary.append("partial_variant_use: ").append(partial.stats().variantUse()).append('\n');
        summary.append("bad_only: hits=").append(badOnly.stats().hits())
                .append(" absent=").append(badOnly.stats().absent())
                .append(" blank=").append(badOnly.stats().blank())
                .append(" corrupt=").append(badOnly.stats().corrupt())
                .append(" max_metric_delta=").append(badOnly.stats().maxMetricDelta()).append('\n');
        summary.append("checks: bad_only_equals_no_bank=true; same_seed_identical=true; ")
                .append("other_seed_differs=true; both_variants_used=true; ")
                .append("formula_regions_identical=true; pdf_readback_exact=true\n");
        summary.append("pdf_readback_kind: project image-only PDF parser, not an independent viewer\n");
        for (var entry : rendered.entrySet()) {
            summary.append("page_pixel_sha256[").append(entry.getKey()).append("]: ")
                    .append(pixelHash(entry.getValue().image())).append('\n');
        }
        summary.append("png_directory: ").append(display(pages)).append('\n');
        summary.append("pdf_file: ").append(display(labPdf)).append('\n');
        summary.append("pdf_page_order: no-bank, partial, bad-only, same-seed, other-seed\n");
        summary.append("pdf_sha256: ").append(hash(labPdf)).append('\n');
        Files.writeString(c84.resolve("summary.txt"), summary.toString(), StandardCharsets.UTF_8);

        var localSummary = new StringBuilder();
        localSummary.append("section: C82 fixed Java baseline\n");
        localSummary.append("short_pages: ").append(shortExport.pages()).append('\n');
        localSummary.append("long_pages: ").append(longExport.pages()).append('\n');
        localSummary.append("short_png: ").append(display(firstPage(shortExport))).append('\n');
        localSummary.append("long_png: ").append(display(firstPage(longExport))).append('\n');
        localSummary.append("short_pdf: ").append(display(shortExport.pdfFile())).append('\n');
        localSummary.append("long_pdf: ").append(display(longExport.pdfFile())).append('\n');
        localSummary.append("pdf_readback: short_exact=true; long_exact=true\n");
        localSummary.append("C84_summary: ").append(display(c84.resolve("summary.txt"))).append('\n');
        localSummary.append("C84_3x4: ").append(display(c84.resolve("compare-3x4.png"))).append('\n');
        localSummary.append("C84_pdf: ").append(display(labPdf)).append('\n');
        localSummary.append("status: local_complete\n");
        Files.writeString(run.resolve("local-summary.txt"), localSummary.toString(), StandardCharsets.UTF_8);
        System.out.println("R8_LOCAL_OK run=" + display(run) + " shortPages=" + shortExport.pages()
                + " longPages=" + longExport.pages() + " c84Pages=" + images.size());
    }

    private static BufferedImage enlarged(BufferedImage image) {
        var target = new BufferedImage(image.getWidth() * 2, image.getHeight() * 2,
                BufferedImage.TYPE_INT_RGB);
        var g = target.createGraphics();
        try {
            g.setColor(new Color(0xfffefa));
            g.fillRect(0, 0, target.getWidth(), target.getHeight());
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(image, 0, 0, target.getWidth(), target.getHeight(), null);
        } finally {
            g.dispose();
        }
        return target;
    }

    private static BufferedImage blankTile() {
        return new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
    }

    private static BufferedImage tile(int codePoint, int variant) {
        var image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setColor(R8FallbackLab.INK);
            g.setStroke(new BasicStroke(4.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            if (codePoint == '振') {
                if (variant == 0) {
                    for (int y : new int[]{17, 32, 48}) {
                        var stroke = new Path2D.Double();
                        stroke.moveTo(11, y + 1);
                        stroke.quadTo(31, y - 3, 53, y + 1);
                        g.draw(stroke);
                    }
                    g.draw(new java.awt.geom.Line2D.Double(32, 7, 30, 58));
                    g.draw(new java.awt.geom.Line2D.Double(49, 9, 18, 57));
                } else {
                    var loop = new Path2D.Double();
                    loop.moveTo(15, 27);
                    loop.curveTo(26, 6, 52, 12, 49, 31);
                    loop.curveTo(46, 50, 22, 57, 13, 43);
                    loop.curveTo(7, 32, 21, 28, 31, 35);
                    g.draw(loop);
                    g.draw(new java.awt.geom.Line2D.Double(12, 54, 54, 48));
                    g.fill(new Ellipse2D.Double(37, 8, 10, 10));
                }
            } else {
                if (variant == 0) {
                    g.draw(new java.awt.geom.Line2D.Double(10, 18, 54, 18));
                    g.draw(new java.awt.geom.Line2D.Double(15, 33, 50, 33));
                    g.draw(new java.awt.geom.Line2D.Double(32, 8, 32, 57));
                    g.draw(new java.awt.geom.Line2D.Double(21, 40, 12, 55));
                    g.draw(new java.awt.geom.Line2D.Double(43, 40, 52, 55));
                } else {
                    var wave = new Path2D.Double();
                    wave.moveTo(9, 22);
                    wave.curveTo(21, 6, 27, 35, 39, 20);
                    wave.curveTo(47, 10, 51, 24, 56, 18);
                    g.draw(wave);
                    var wave2 = new Path2D.Double();
                    wave2.moveTo(9, 42);
                    wave2.curveTo(19, 34, 25, 53, 35, 40);
                    wave2.curveTo(43, 30, 50, 45, 55, 38);
                    g.draw(wave2);
                    g.draw(new java.awt.geom.Line2D.Double(17, 54, 47, 51));
                }
            }
        } finally {
            g.dispose();
        }
        return image;
    }

    private static void fonts(Path run, Path fontDirectory) throws Exception {
        Path directory = fontDirectory.toAbsolutePath().normalize();
        if (directory.startsWith(REPO_ROOT)) {
            throw new IllegalArgumentException("Approved external font files must stay outside the repository");
        }
        if (!Files.isDirectory(directory)) throw new IOException("Font directory is missing");
        var specs = new LinkedHashMap<String, String>();
        specs.put("yozai-light", "Yozai-Light.ttf");
        specs.put("yozai-regular", "Yozai-Regular.ttf");
        specs.put("lxgw-wenkai-light", "LXGWWenKai-Light.ttf");
        specs.put("lxgw-wenkai-regular", "LXGWWenKai-Regular.ttf");
        for (var file : specs.values()) {
            if (!Files.isRegularFile(directory.resolve(file))) {
                throw new IOException("Missing approved font file: " + file);
            }
        }
        Path windows = Path.of(System.getenv().getOrDefault("WINDIR", "C:\\Windows"), "Fonts", "STKAITI.TTF");
        if (!Files.isRegularFile(windows)) throw new IOException("Baseline STKAITI.TTF is missing");

        Path fontsRoot = freshDirectory(run.resolve("fonts"));
        var shortDraft = R8Sample.fontCompare();
        var longDraft = R7Sample.note();
        var preShort = exportStudy(fontsRoot.resolve("stkaiti-pre").resolve("short"),
                "STKaiti", "R8Sample.fontCompare()", shortDraft, List.of("STKaiti", "KaiTi"));
        var preLong = exportStudy(fontsRoot.resolve("stkaiti-pre").resolve("long"),
                "STKaiti", "R7Sample.note()", longDraft, List.of("STKaiti", "KaiTi"));
        var preLab = R8FallbackLab.render(null, SEED, List.of("STKaiti"));
        R8Images.writePng(preLab.image(), fontsRoot.resolve("baseline-stkaiti-pre.png"));

        var externalInfo = new LinkedHashMap<String, R8FontAudit.FileInfo>();
        for (var entry : specs.entrySet()) {
            var info = R8FontAudit.inspect(directory.resolve(entry.getValue()));
            require(!info.javaBold() && !info.javaItalic(), "no synthetic bold/italic " + entry.getKey());
            require(info.os2Weight() == (entry.getKey().endsWith("-light") ? 300 : 400),
                    "OS/2 weight " + entry.getKey());
            var font = R8FontAudit.register(info.path());
            require(font.getFamily(Locale.ENGLISH).equals(info.family()),
                    "registered family " + entry.getKey());
            require(R8FontAudit.available(info.family()), "available family " + entry.getKey());
            externalInfo.put(entry.getKey(), info);
        }

        var stkaiti = R8FontAudit.inspect(windows);
        require(!stkaiti.javaBold(), "STKaiti is not bold");
        require(stkaiti.os2Weight() == 400, "STKaiti weight");
        var postLab = R8FallbackLab.render(null, SEED, List.of("STKaiti"));
        R8Images.writePng(postLab.image(), fontsRoot.resolve("baseline-stkaiti-post.png"));
        require(samePixels(preLab.image(), postLab.image()),
                "registering external fonts does not change STKaiti/formula baseline");

        var postShort = exportStudy(fontsRoot.resolve("stkaiti").resolve("short"),
                "STKaiti", "R8Sample.fontCompare()", shortDraft, List.of("STKaiti", "KaiTi"));
        var postLong = exportStudy(fontsRoot.resolve("stkaiti").resolve("long"),
                "STKaiti", "R7Sample.note()", longDraft, List.of("STKaiti", "KaiTi"));
        requireSameExport(preShort, postShort, "STKaiti short before/after registration");
        requireSameExport(preLong, postLong, "STKaiti long before/after registration");

        var cases = new ArrayList<FontCase>();
        cases.add(new FontCase("stkaiti", "STKaiti (华文楷体, baseline)", "STKaiti",
                List.of("STKaiti", "KaiTi"), stkaiti));
        for (var entry : externalInfo.entrySet()) {
            cases.add(new FontCase(entry.getKey(), entry.getValue().family(),
                    entry.getValue().family(), List.of(entry.getValue().family()), entry.getValue()));
        }
        var exports = new LinkedHashMap<String, Export>();
        var shorts = new LinkedHashMap<String, Export>();
        var longs = new LinkedHashMap<String, Export>();
        var table = new StringBuilder();
        table.append("slug\tlabel\tjava_family\tpostscript_name\tfile\tbytes\tsha256\tos2_weight\t")
                .append("java_bold\tjava_italic\tregistered\tshort_pages\tlong_pages\t")
                .append("short_eligible\tunique_eligible\tshort_missing\tshort_unique_missing\t")
                .append("short_unresolved\tshort_fallbacks\tlong_missing\tlong_unique_missing\t")
                .append("long_unresolved\tlong_fallbacks\n");
        for (var item : cases) {
            Export shortOut;
            Export longOut;
            if (item.slug().equals("stkaiti")) {
                shortOut = postShort;
                longOut = postLong;
            } else {
                shortOut = exportStudy(fontsRoot.resolve(item.slug()).resolve("short"),
                        item.label(), "R8Sample.fontCompare()", shortDraft, item.families());
                longOut = exportStudy(fontsRoot.resolve(item.slug()).resolve("long"),
                        item.label(), "R7Sample.note()", longDraft, item.families());
            }
            shorts.put(item.slug(), shortOut);
            longs.put(item.slug(), longOut);
            exports.put(item.slug(), shortOut);
            var shortCoverage = R8FontAudit.coverage(item.family(),
                    shortDraft.title() + "\n" + shortDraft.body());
            var longCoverage = R8FontAudit.coverage(item.family(),
                    longDraft.title() + "\n" + longDraft.body());
            table.append(item.slug()).append('\t').append(item.label()).append('\t')
                    .append(item.info().family()).append('\t').append(item.info().postScriptName()).append('\t')
                    .append(item.info().fileName()).append('\t').append(item.info().bytes()).append('\t')
                    .append(item.info().sha256()).append('\t').append(item.info().os2Weight()).append('\t')
                    .append(item.info().javaBold()).append('\t').append(item.info().javaItalic()).append('\t')
                    .append(R8FontAudit.available(item.family())).append('\t')
                    .append(shortOut.pages()).append('\t').append(longOut.pages()).append('\t')
                    .append(shortCoverage.eligibleOccurrences()).append('\t')
                    .append(shortCoverage.uniqueEligible()).append('\t')
                    .append(shortCoverage.missingOccurrences()).append('\t')
                    .append(shortCoverage.uniqueMissing()).append('\t')
                    .append(shortCoverage.unresolved()).append('\t')
                    .append(fallbacks(shortCoverage)).append('\t')
                    .append(longCoverage.missingOccurrences()).append('\t')
                    .append(longCoverage.uniqueMissing()).append('\t')
                    .append(longCoverage.unresolved()).append('\t')
                    .append(fallbacks(longCoverage)).append('\n');
        }
        Files.writeString(fontsRoot.resolve("font-audit.tsv"), table.toString(), StandardCharsets.UTF_8);

        Path cropDirectory = Files.createDirectory(fontsRoot.resolve("crops"));
        var cropPanels = new ArrayList<R8Images.Panel>();
        var overviewShort = new ArrayList<R8Images.Panel>();
        var overviewLong = new ArrayList<R8Images.Panel>();
        var formulaRect = new R8FallbackLab.Rect(100, 715, 1080, 160);
        var stkaitiShortPage = R8Images.read(firstPage(postShort));
        for (var item : cases) {
            var shortPage = R8Images.read(firstPage(shorts.get(item.slug())));
            var crop = R8Images.crop3x4(shortPage, CROP_X, CROP_Y, CROP_WIDTH, CROP_SCALE);
            R8Images.writePng(crop, cropDirectory.resolve(item.slug() + ".png"));
            cropPanels.add(new R8Images.Panel(item.label(), crop));
            require(sameRegion(shortPage, stkaitiShortPage, formulaRect),
                    "short display formula region identical across fonts " + item.slug());
            overviewShort.add(new R8Images.Panel(item.label(),
                    R8Images.crop(shortPage, 0, 0, shortPage.getWidth(), shortPage.getHeight(),
                            0.24, 0.24)));
            var longPage = R8Images.read(firstPage(longs.get(item.slug())));
            overviewLong.add(new R8Images.Panel(item.label(),
                    R8Images.crop(longPage, 0, 0, longPage.getWidth(), longPage.getHeight(),
                            0.18, 0.18)));
        }
        R8Images.writePng(R8Images.contactSheet(
                "Round-eight fonts - same 3:4 region, same content and visible sizes", cropPanels, 3),
                fontsRoot.resolve("compare-3x4.png"));
        R8Images.writePng(R8Images.contactSheet("Round-eight fonts - short sample first pages",
                overviewShort, 5), fontsRoot.resolve("overview-short.png"));
        R8Images.writePng(R8Images.contactSheet("Round-eight fonts - R7 fixed sample first pages",
                overviewLong, 5), fontsRoot.resolve("overview-long.png"));

        var summary = new StringBuilder();
        summary.append("section: C82 font comparison with formal StudyPaper\n");
        summary.append("scope: PaperFormula.Fonts routes Han/CJK punctuation to the requested family; ")
                .append("Latin, digits, Greek and formula faces stay unchanged\n");
        summary.append("baseline_stkaiti_before_after_pixel_identical=true\n");
        summary.append("baseline_lab_formula_and_prose_before_after_pixel_identical=true\n");
        summary.append("short_formula_region_pixel_identical_across_fonts=true\n");
        summary.append("short_formula_region_check: x=100 y=715 width=1080 height=160\n");
        summary.append("external_fonts_registered_in_this_jvm_only=true\n");
        summary.append("java_version: ").append(System.getProperty("java.version")).append('\n');
        summary.append("short_crop: x=").append(CROP_X).append(" y=").append(CROP_Y)
                .append(" width=").append(CROP_WIDTH).append(" height=")
                .append(CROP_WIDTH * 4 / 3).append(" scale=").append(CROP_SCALE)
                .append(" (3:4)\n");
        summary.append("all_pdf_readbacks_exact=true\n");
        summary.append("pdf_readback_kind: project image-only PDF parser, not an independent viewer\n");
        for (var item : cases) {
            summary.append("font[").append(item.slug()).append("]: family=").append(item.family())
                    .append(" png=").append(display(firstPage(shorts.get(item.slug()))))
                    .append(" pdf=").append(display(shorts.get(item.slug()).pdfFile()))
                    .append(" short_pages=").append(shorts.get(item.slug()).pages())
                    .append(" long_pages=").append(longs.get(item.slug()).pages()).append('\n');
        }
        summary.append("font_audit: ").append(display(fontsRoot.resolve("font-audit.tsv"))).append('\n');
        summary.append("status: fonts_complete\n");
        Files.writeString(fontsRoot.resolve("summary.txt"), summary.toString(), StandardCharsets.UTF_8);
        System.out.println("R8_FONTS_OK run=" + display(run) + " fonts=" + cases.size()
                + " baselineUnchanged=true");
    }

    private static String fallbacks(R8FontAudit.Coverage coverage) {
        if (coverage.fallbacks().isEmpty()) return "";
        var parts = new ArrayList<String>();
        coverage.fallbacks().forEach((family, count) -> parts.add(family + "=" + count));
        return String.join(";", parts);
    }

    private static ExportR7 exportR7(Path root, String label, String content, String style,
                                     R7Paper paper) throws IOException {
        freshDirectory(root);
        Path pngFolder = Files.createDirectory(root.resolve("png"));
        Path pdfFolder = Files.createDirectory(root.resolve("pdf"));
        long t0 = System.nanoTime();
        R7Export.Result png = R7Export.png(paper, pngFolder, CLOCK);
        long t1 = System.nanoTime();
        R7Export.Result pdf = R7Export.pdf(paper, pdfFolder, CLOCK);
        long t2 = System.nanoTime();
        Path pdfFile = pdf.directory().resolve("作业.pdf");
        var document = PaperPdfReadback.read(pdfFile, root.resolve("readback"));
        long t3 = System.nanoTime();
        var pngs = pngFiles(png.directory());
        require(png.pages() == paper.count() && pdf.pages() == paper.count(),
                "R7 export page count " + label);
        require(document.pages() == paper.count() && pngs.size() == paper.count(),
                "R7 readback count " + label);
        var hashes = new ArrayList<String>();
        for (int index = 0; index < paper.count(); index++) {
            var pngImage = R8Images.read(pngs.get(index));
            require(samePixels(pngImage, document.images().get(index)),
                    "R7 PDF readback pixels page " + (index + 1) + " " + label);
            hashes.add(hash(pngs.get(index)));
        }
        var result = new ExportR7(root, png.directory(), pdfFile, root.resolve("readback"),
                paper.count(), List.copyOf(hashes), 0L, (t1 - t0) / 1_000_000,
                (t2 - t1) / 1_000_000, (t3 - t2) / 1_000_000,
                paper.formulaTransforms(), paper.formulaFallbacks(), paper.maxFormulaAxisDeviation());
        var summary = new StringBuilder();
        summary.append("label: ").append(label).append('\n');
        summary.append("classification: self-built Java reproduction (round-7 R7Paper), not an upstream original\n");
        summary.append("content: ").append(content).append('\n');
        summary.append("style: ").append(style).append('\n');
        summary.append("pages: ").append(paper.count()).append('\n');
        summary.append("png_export_ms: ").append(ms(t1 - t0)).append('\n');
        summary.append("pdf_export_ms: ").append(ms(t2 - t1)).append('\n');
        summary.append("readback_ms: ").append(ms(t3 - t2)).append('\n');
        summary.append("formula_transforms: ").append(paper.formulaTransforms()).append('\n');
        summary.append("formula_fallbacks: ").append(paper.formulaFallbacks()).append('\n');
        summary.append("max_formula_axis_deviation: ")
                .append(String.format(Locale.ROOT, "%.6f", paper.maxFormulaAxisDeviation())).append('\n');
        summary.append("pdf_readback: exact_pixels\n");
        summary.append("pdf_readback_kind: project image-only PDF parser, not an independent viewer\n");
        summary.append("png_directory: ").append(display(png.directory())).append('\n');
        summary.append("pdf_file: ").append(display(pdfFile)).append('\n');
        summary.append("pdf_sha256: ").append(hash(pdfFile)).append('\n');
        for (int index = 0; index < hashes.size(); index++) {
            summary.append(String.format(Locale.ROOT, "page_%02d_sha256: %s%n",
                    index + 1, hashes.get(index)));
        }
        Files.writeString(root.resolve("summary.txt"), summary.toString(), StandardCharsets.UTF_8);
        return result;
    }

    private static void self(Path run, Path fontFile) throws Exception {
        Path selected = fontFile.toAbsolutePath().normalize();
        if (selected.startsWith(REPO_ROOT)) {
            throw new IllegalArgumentException("Approved external font file must stay outside the repository");
        }
        if (!Files.isRegularFile(selected)) throw new IOException("Self-reproduction font is missing");
        var info = R8FontAudit.inspect(selected);
        require(!info.javaBold() && !info.javaItalic(), "self font is not bold/italic");
        var font = R8FontAudit.register(info.path());
        require(font.getFamily(Locale.ENGLISH).equals(info.family()), "self font registered family");
        require(R8FontAudit.available(info.family()), "self font is available");

        Path selfRoot = freshDirectory(run.resolve("self"));
        Path root = Files.createDirectory(selfRoot.resolve("r7-java"));
        var all = new LinkedHashMap<String, ExportR7>();
        for (var content : List.of("shared-body", "shared-formula")) {
            var draft = content.equals("shared-body") ? R8Sample.sharedBody() : R8Sample.sharedFormula();
            Path contentRoot = Files.createDirectory(root.resolve(content));
            var styleOutputs = new ArrayList<ExportR7>();
            for (var styleName : List.of("original", "fusion")) {
                var style = styleName.equals("original") ? R7Style.original(SEED) : R7Style.fusion(SEED);
                long t0 = System.nanoTime();
                var paper = R7Paper.compose(draft, style, info.family());
                long composeMs = (System.nanoTime() - t0) / 1_000_000;
                var output = exportR7(contentRoot.resolve(styleName), content + "/" + styleName,
                        content, styleName, paper);
                var timed = new ExportR7(output.root(), output.pngDirectory(), output.pdfFile(),
                        output.readbackDirectory(), output.pages(), output.pageHashes(), composeMs,
                        output.pngMs(), output.pdfMs(), output.readbackMs(), output.formulaTransforms(),
                        output.formulaFallbacks(), output.maxFormulaAxisDeviation());
                all.put(content + "/" + styleName, timed);
                styleOutputs.add(timed);
            }
            var cropPanels = new ArrayList<R8Images.Panel>();
            for (int index = 0; index < styleOutputs.size(); index++) {
                var page = R8Images.read(firstPage(styleOutputs.get(index)));
                var crop = R8Images.crop3x4(page, CROP_X, CROP_Y, CROP_WIDTH, CROP_SCALE);
                cropPanels.add(new R8Images.Panel(index == 0 ? "R7 original" : "R7 fusion", crop));
            }
            R8Images.writePng(R8Images.contactSheet(
                    "Java reproduction - " + content + " - 3:4 crop",
                    cropPanels, 2), contentRoot.resolve("compare-3x4.png"));
        }
        var summary = new StringBuilder();
        summary.append("section: C83 Java self-built reproduction, separate from the three upstream originals\n");
        summary.append("classification: R7Paper round-seven Java algorithm; not upstream source\n");
        summary.append("shared_java_font_file: ").append(info.fileName()).append('\n');
        summary.append("shared_java_font_family: ").append(info.family()).append('\n');
        summary.append("shared_java_font_sha256: ").append(info.sha256()).append('\n');
        summary.append("primary_font_scope: R7TextFonts applies the primary family before its fallback chain\n");
        summary.append("formula_engine: unchanged PaperFormula bounded subset\n");
        summary.append("seed: ").append(SEED).append('\n');
        for (var entry : all.entrySet()) {
            var output = entry.getValue();
            summary.append("case[").append(entry.getKey()).append("]: pages=").append(output.pages())
                    .append(" png=").append(display(firstPage(output)))
                    .append(" pdf=").append(display(output.pdfFile()))
                    .append(" formula_transforms=").append(output.formulaTransforms())
                    .append(" formula_fallbacks=").append(output.formulaFallbacks())
                    .append(" max_formula_axis_deviation=")
                    .append(String.format(Locale.ROOT, "%.6f", output.maxFormulaAxisDeviation()))
                    .append('\n');
        }
        summary.append("all_pdf_readbacks_exact=true\n");
        summary.append("status: self_complete\n");
        Files.writeString(selfRoot.resolve("summary.txt"), summary.toString(), StandardCharsets.UTF_8);
        System.out.println("R8_SELF_OK run=" + display(run) + " family=" + info.family()
                + " cases=" + all.size());
    }
}
