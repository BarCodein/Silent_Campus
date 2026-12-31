package org.quietcampus.desktop;

import org.quietcampus.desktop.WorkspaceStudy.Draft;

import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Round-nine C synthetic hard-pen experiment entry point. */
public final class PaperR9 {
    static final long SEED = 81437L;
    static final long OTHER_SEED = 81439L;
    private static final Path REPO_ROOT = Path.of("").toAbsolutePath().normalize();
    private static final Path TARGET = REPO_ROOT.resolve("target-round9/C");
    private static final Path ARCHIVED_BASELINE = REPO_ROOT.resolve("target-round8/A/pen-sample");
    private static final String BASELINE_PNG_SHA256 =
            "7657D961004A4E3B33D09E8947E62E0358C99829E56E8722ECC2430E48CF59E3";
    private static final String YOZAI_SHA256 =
            "0EFC843308810C04EC394D8AF27D0871ADA3A9CC4860A226ABDE88A1BC67B3BD";
    private static final int STANDARD_X = 40;
    private static final int STANDARD_Y = 40;
    private static final int STANDARD_WIDTH = 1110;
    private static final double STANDARD_SCALE = 0.4;
    private static final int DETAIL_X = 86;
    private static final int DETAIL_Y = 300;
    private static final int DETAIL_WIDTH = 1008;
    private static final int RIGHT = R9Paper.WIDTH - 86;

    record FontSpec(String slug, String label, String fileName, String version, String familyHint,
                    String source, String license, String licenseFiles) {
    }

    record RegisteredFont(FontSpec spec, R9FontAudit.FileInfo info, Font font) {
    }

    record PageOut(Path root, Path png, Path pdf, Path readback, String pngSha256,
                   String pdfSha256, String pixelSha256) {
    }

    record InkCase(String slug, String label, R9InkStyle ink) {
    }

    record BaselineInfo(Path png, Path pdf, String source, String sha256) {
    }

    private static final FontSpec YOZAI = new FontSpec(
            "yozai-light", "Yozai Light（基线）", "Yozai-Light.ttf", "0.868; September 12, 2025",
            "Yozai Light",
            "https://github.com/lxgw/yozai-font release v0.868; approved round-8 cache",
            "SIL OFL 1.1", "yozai-font-OFL.txt (round-8 temp cache)");

    private static final List<FontSpec> CANDIDATES = List.of(
            new FontSpec("long-cang", "Long Cang（龙藏体）", "LongCang-Regular.ttf", "2.001",
                    "Long Cang",
                    "https://github.com/google/fonts commit d50d12f162efc7bde4ce60f64b03949c56c9f317 "
                            + "ofl/longcang",
                    "SIL OFL 1.1", "LongCang-OFL.txt"),
            new FontSpec("yono-hand-0100", "Yono Hand 0.100（验证 fixture）",
                    "yono-v0.100-reference.ttf", "0.100", "Yono Hand",
                    "https://github.com/guanghechen/yono commit 19a4dbe7ed37ab396391f42c5971b74d5b585363 "
                            + "tests/fixtures; README announces 0.300 but that build/release was absent",
                    "SIL OFL 1.1; fixture README; derived from JasonHandwriting8",
                    "yono-jason8-OFL.txt; yono-glyphwiki-LICENSE.txt"),
            new FontSpec("yisu-huasha", "Yisu Huasha Regular（一粟画沙）",
                    "YisuHuasha-Regular.otf", "1.070", "Yisu Huasha",
                    "https://github.com/zjlgdx/yisu-fonts release v1.070",
                    "SIL OFL 1.1", "Yisu-OFL.txt"),
            new FontSpec("zhi-mang-xing", "Zhi Mang Xing（志莽行书）",
                    "ZhiMangXing-Regular.ttf", "2.001", "Zhi Mang Xing",
                    "https://github.com/google/fonts commit d50d12f162efc7bde4ce60f64b03949c56c9f317 "
                            + "ofl/zhimangxing",
                    "SIL OFL 1.1", "ZhiMangXing-OFL.txt"));

    private PaperR9() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length >= 2 && args[0].equals("local")) {
            Path run = normalizeRun(Path.of(args[1]));
            Path yozai = args.length >= 3 && !args[2].isBlank() ? Path.of(args[2]) : null;
            local(run, yozai);
        } else if (args.length == 4 && args[0].equals("fonts")) {
            fonts(normalizeRun(Path.of(args[1])), Path.of(args[2]), Path.of(args[3]));
        } else if (args.length == 4 && args[0].equals("bank")) {
            bank(normalizeRun(Path.of(args[1])), Path.of(args[2]), Path.of(args[3]));
        } else if (args.length == 5 && args[0].equals("strokes")) {
            strokes(normalizeRun(Path.of(args[1])), Path.of(args[2]), Path.of(args[3]), Path.of(args[4]));
        } else {
            throw new IllegalArgumentException(
                    "Usage: local <run> [yozai-font] | fonts <run> <yozai-font> <font-dir> | "
                            + "bank <run> <yozai-font> <font-dir> | strokes <run> <yozai-font> <font-dir> <hanzi-dir>");
        }
    }

    private static Path normalizeRun(Path requested) throws IOException {
        Path absolute = requested.toAbsolutePath().normalize();
        if (!absolute.startsWith(TARGET) || absolute.equals(TARGET)) {
            throw new IllegalArgumentException("Output must stay below target-round9/C");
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

    private static String hash(Path file) throws IOException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                            .digest(Files.readAllBytes(file))).toUpperCase(Locale.ROOT);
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
                    digest.update((byte) (pixel >>> 24));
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

    private static long diffPixels(BufferedImage left, BufferedImage right) {
        int[] a = new int[left.getWidth()];
        int[] b = new int[left.getWidth()];
        long count = 0;
        for (int y = 0; y < left.getHeight(); y++) {
            left.getRGB(0, y, a.length, 1, a, 0, a.length);
            right.getRGB(0, y, b.length, 1, b, 0, b.length);
            for (int x = 0; x < a.length; x++) if (a[x] != b[x]) count++;
        }
        return count;
    }

    private static boolean sameRegion(BufferedImage left, BufferedImage right, R9Paper.Rect rect) {
        int x0 = Math.max(0, (int) Math.floor(rect.x()));
        int y0 = Math.max(0, (int) Math.floor(rect.y()));
        int x1 = Math.min(left.getWidth(), (int) Math.ceil(rect.x() + rect.width()));
        int y1 = Math.min(left.getHeight(), (int) Math.ceil(rect.y() + rect.height()));
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) if (left.getRGB(x, y) != right.getRGB(x, y)) return false;
        }
        return true;
    }

    private static void requireFormulaRegions(BufferedImage base, BufferedImage candidate,
                                              List<R9Paper.Rect> regions, String name) {
        for (var rect : regions) {
            require(sameRegion(base, candidate, rect), "formula region unchanged: " + name);
        }
    }

    private static void writeText(Path file, String text) throws IOException {
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private static PageOut saveSinglePage(Path directory, String pngName, String pdfName,
                                          BufferedImage image) throws IOException {
        freshDirectory(directory);
        Path png = directory.resolve(pngName);
        Path pdf = directory.resolve(pdfName);
        R9Images.writePng(image, png);
        try (var out = Files.newOutputStream(pdf, StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE)) {
            R9Pdf.write(List.of(image), out);
        }
        Path readback = directory.resolve("readback");
        var document = PaperPdfReadback.read(pdf, readback);
        require(document.pages() == 1, "single-page PDF count " + display(directory));
        require(samePixels(image, document.images().get(0)), "PDF readback pixels " + display(directory));
        return new PageOut(directory, png, pdf, readback, hash(png), hash(pdf), pixelHash(image));
    }

    private static RegisteredFont registerYozai(Path path) throws IOException {
        if (path == null || !Files.isRegularFile(path)) {
            throw new IOException("Approved Yozai Light cache is missing");
        }
        var info = R9FontAudit.inspect(path);
        require(info.sha256().equals(YOZAI_SHA256), "approved Yozai Light SHA-256");
        require(info.family().equals("Yozai Light"), "Yozai Light family");
        require(info.os2Weight() == 300, "Yozai Light true OS/2 weight 300");
        require(!info.javaBold() && !info.javaItalic(), "Yozai Light not faux bold/italic");
        var font = R9FontAudit.register(info.path());
        require(R9FontAudit.available(info.family()), "Yozai Light is registered");
        return new RegisteredFont(YOZAI, info, font);
    }

    private static List<RegisteredFont> registerCandidates(Path directory, List<String> skipped)
            throws IOException {
        Path absolute = directory.toAbsolutePath().normalize();
        if (absolute.startsWith(REPO_ROOT)) {
            throw new IllegalArgumentException("Approved external fonts must stay outside the repository");
        }
        if (!Files.isDirectory(absolute)) throw new IOException("Candidate font directory is missing");
        var result = new ArrayList<RegisteredFont>();
        for (var spec : CANDIDATES) {
            Path file = absolute.resolve(spec.fileName());
            if (!Files.isRegularFile(file)) {
                skipped.add(spec.slug() + ": missing " + spec.fileName());
                continue;
            }
            var info = R9FontAudit.inspect(file);
            require(info.os2Weight() == 400, "candidate true OS/2 weight 400: " + spec.slug());
            require(!info.javaBold() && !info.javaItalic(), "no faux bold/italic: " + spec.slug());
            var font = R9FontAudit.register(info.path());
            require(R9FontAudit.available(info.family()), "registered candidate family " + spec.slug());
            result.add(new RegisteredFont(spec, info, font));
        }
        return List.copyOf(result);
    }

    private static String styleParameters(R9InkStyle ink) {
        return "enabled=" + ink.enabled() + ",seed=" + ink.seed() + ",bendPx=" + ink.bendPx()
                + ",pressure=" + ink.pressure();
    }

    private static BaselineInfo prepareBaseline(Path run, Path baselineDir,
                                                RegisteredFont yozai) throws IOException {
        Path sourcePng = ARCHIVED_BASELINE.resolve("physics.png");
        Path sourcePdf = ARCHIVED_BASELINE.resolve("physics.pdf");
        Path png = baselineDir.resolve("physics.png");
        Path pdf = baselineDir.resolve("physics.pdf");
        String source;
        if (Files.isRegularFile(sourcePng) && Files.isRegularFile(sourcePdf)) {
            Files.copy(sourcePng, png);
            Files.copy(sourcePdf, pdf);
            String actual = hash(png);
            require(actual.equals(BASELINE_PNG_SHA256), "archived physics.png SHA-256");
            source = "original target-round8/A/pen-sample/physics.png; SHA verified";
        } else {
            if (yozai == null) {
                throw new IOException("Archived baseline image is missing and no approved Yozai Light cache is available");
            }
            var paper = R7Paper.compose(R9Sample.physics(), R7Style.wholeLine(SEED), "Yozai Light");
            require(paper.count() == 1, "rebuilt baseline page count");
            var image = paper.render(0);
            R9Images.writePng(image, png);
            try (var out = Files.newOutputStream(pdf, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE)) {
                R7Pdf.write(paper, out);
            }
            source = "rebuilt from archived R7Style/R7Seed + R7Paper, page 1, seed " + SEED;
        }
        var readback = PaperPdfReadback.read(pdf, baselineDir.resolve("readback"));
        var image = R9Images.read(png);
        require(image.getWidth() == R9Paper.WIDTH && image.getHeight() == R9Paper.HEIGHT,
                "baseline 1240x1754");
        require(readback.pages() == 1 && samePixels(image, readback.images().get(0)),
                "baseline PDF readback exact");
        R9Images.writePng(R9Images.crop3x4(image, STANDARD_X, STANDARD_Y, STANDARD_WIDTH,
                STANDARD_SCALE), baselineDir.resolve("crop-3x4.png"));
        R9Images.writePng(R9Images.crop3x4(image, DETAIL_X, DETAIL_Y, DETAIL_WIDTH, 1.0),
                baselineDir.resolve("detail-1to1-3x4.png"));
        var summary = new StringBuilder();
        summary.append("baseline_source: ").append(source).append('\n');
        summary.append("page_px: ").append(R9Paper.WIDTH).append('x').append(R9Paper.HEIGHT).append('\n');
        summary.append("seed: ").append(SEED).append('\n');
        summary.append("archived_r7style: target-round8/A/pen-sample/R7Style.java (wholeLine(81437))\n");
        summary.append("archived_r7seed: target-round8/A/pen-sample/R7Seed.java (Gaussian signed clamp)\n");
        summary.append("physics_png_sha256: ").append(hash(png)).append('\n');
        summary.append("physics_pdf_sha256: ").append(hash(pdf)).append('\n');
        summary.append("baseline_png_expected_sha256: ").append(BASELINE_PNG_SHA256).append('\n');
        summary.append("pdf_readback: exact_pixels\n");
        summary.append("pdf_readback_kind: project image-only PDF parser, not an independent viewer\n");
        summary.append("baseline_crop_3x4: x=").append(STANDARD_X).append(" y=").append(STANDARD_Y)
                .append(" w=").append(STANDARD_WIDTH).append(" h=")
                .append(STANDARD_WIDTH * 4 / 3).append(" scale=").append(STANDARD_SCALE).append('\n');
        writeText(baselineDir.resolve("summary.txt"), summary.toString());
        return new BaselineInfo(png, pdf, source, hash(png));
    }

    private static void local(Path run, Path yozaiPath) throws Exception {
        RegisteredFont yozai = yozaiPath == null ? null : registerYozai(yozaiPath);

        Path inputs = freshDirectory(run.resolve("inputs"));
        Path physicsFile = inputs.resolve("physics.txt");
        Path appendedFile = inputs.resolve("physics-appended.txt");
        writeText(physicsFile, R9Sample.physicsText());
        var appended = R9Sample.physicsWithAppendedEnding();
        writeText(appendedFile, appended.title() + "\n\n" + appended.body() + "\n");
        writeText(inputs.resolve("summary.txt"), "physics.txt sha256: " + hash(physicsFile) + "\n"
                + "physics-appended.txt sha256: " + hash(appendedFile) + "\n"
                + "encoding: UTF-8 without BOM; synthetic physics draft reconstructed from archived PenSample.java\n");

        Path baselineDir = freshDirectory(run.resolve("baseline"));
        var baseline = prepareBaseline(run, baselineDir, yozai);
        if (yozai == null) {
            writeText(run.resolve("local-summary.txt"),
                    "baseline_source: " + baseline.source() + "\n"
                            + "C92: skipped because approved Yozai Light cache was not supplied\n"
                            + "status: baseline_only\n");
            System.out.println("R9_LOCAL_OK run=" + display(run) + " baseline=original c92=skipped");
            return;
        }
        require(Files.isRegularFile(Path.of(yozai.info().path().toString())), "Yozai Light file still present");

        var style = R7Style.wholeLine(SEED);
        var offInk = R9InkStyle.off(SEED);
        var bendInk = R9InkStyle.bend(SEED);
        var mildInk = R9InkStyle.mild(SEED);
        var otherInk = R9InkStyle.mild(OTHER_SEED);
        var strongerInk = R9InkStyle.stronger(SEED);
        var basePaper = R9Paper.compose(R9Sample.physics(), style, "Yozai Light", offInk);
        require(basePaper.count() == 1, "C92 base must be one page");
        var baseLines = basePaper.lineInfo(0);
        var baseRegions = basePaper.formulaRegions(0);
        var baseOffImage = basePaper.render(0);
        var baselineImage = R9Images.read(baseline.png());
        require(samePixels(baseOffImage, baselineImage),
                "R9Paper with ink disabled must equal archived baseline exactly");

        Path c92 = freshDirectory(run.resolve("c92"));
        var cases = List.of(
                new InkCase("off", "关闭字内变形", offInk),
                new InkCase("bend-81437", "只加平滑弯曲", bendInk),
                new InkCase("mild-81437", "弯曲+轻微提按", mildInk),
                new InkCase("mild-81439", "弯曲+轻微提按（换种子）", otherInk),
                new InkCase("stronger-81437", "过量对照（不推荐）", strongerInk));
        var images = new LinkedHashMap<String, BufferedImage>();
        var outputs = new LinkedHashMap<String, PageOut>();
        for (var item : cases) {
            var paper = item.ink().enabled()
                    ? R9Paper.compose(R9Sample.physics(), style, "Yozai Light", item.ink())
                    : basePaper;
            require(paper.count() == 1, "C92 page count " + item.slug());
            require(paper.lineInfo(0).equals(baseLines), "C92 line geometry " + item.slug());
            require(paper.formulaRegions(0).equals(baseRegions), "C92 formula geometry " + item.slug());
            var image = paper.render(0);
            requireFormulaRegions(baseOffImage, image, baseRegions, item.slug());
            images.put(item.slug(), image);
            outputs.put(item.slug(), saveSinglePage(c92.resolve(item.slug()), "physics.png",
                    "document.pdf", image));
            R9Images.writePng(R9Images.crop3x4(image, DETAIL_X, DETAIL_Y, DETAIL_WIDTH, 1.0),
                    c92.resolve(item.slug()).resolve("detail-1to1-3x4.png"));
        }
        require(samePixels(images.get("off"), baselineImage), "off image must equal archived baseline");
        var repeatPaper = R9Paper.compose(R9Sample.physics(), style, "Yozai Light", mildInk);
        var repeatImage = repeatPaper.render(0);
        require(samePixels(repeatImage, images.get("mild-81437")), "same C92 seed must be pixel-identical");
        require(!samePixels(images.get("mild-81437"), images.get("mild-81439")),
                "different C92 seeds must change body ink");
        require(!samePixels(images.get("bend-81437"), images.get("mild-81437")),
                "pressure layer must change something");

        var testFonts = new R9TextFonts(true, "Yozai Light");
        var glyph = testFonts.text("振", 70);
        var glyphHashes = new ArrayList<String>();
        for (int index = 0; index < 6; index++) {
            var patch = R9GlyphWarp.rasterize(glyph, 70, mildInk, "repeat-verification", index,
                    '振', new Color(0x1c3963));
            glyphHashes.add(pixelHash(patch));
        }
        var repeatPatch = R9GlyphWarp.rasterize(glyph, 70, mildInk, "repeat-verification", 0,
                '振', new Color(0x1c3963));
        require(pixelHash(repeatPatch).equals(glyphHashes.getFirst()),
                "same seed and position glyph raster is stable");
        require(new TreeSet<>(glyphHashes).size() > 1,
                "same character must differ at different stable positions");

        var panels = new ArrayList<R9Images.Panel>();
        for (var item : cases) {
            var image = images.get(item.slug());
            panels.add(new R9Images.Panel(item.label(),
                    R9Images.crop3x4(image, STANDARD_X, STANDARD_Y, STANDARD_WIDTH, STANDARD_SCALE)));
        }
        R9Images.writePng(R9Images.contactSheet(
                "Round-nine C92 - whole physics page, same 3:4 region", panels, 3),
                c92.resolve("compare-3x4.png"));
        var overview = new ArrayList<R9Images.Panel>();
        for (var item : cases) {
            var image = images.get(item.slug());
            overview.add(new R9Images.Panel(item.label(),
                    R9Images.crop(image, 0, 0, image.getWidth(), image.getHeight(), 0.24, 0.24)));
        }
        R9Images.writePng(R9Images.contactSheet("Round-nine C92 - full pages", overview, 3),
                c92.resolve("overview.png"));

        var sheet = R9InkSheet.render(offInk, bendInk, mildInk, otherInk, strongerInk);
        var sheetRepeat = R9InkSheet.render(offInk, bendInk, mildInk, otherInk, strongerInk);
        require(samePixels(sheet, sheetRepeat), "C92 ink sheet same-seed repeat");
        var sheetOut = saveSinglePage(c92.resolve("ink-sheet"), "ink-sheet.png", "document.pdf", sheet);
        R9Images.writePng(R9Images.crop3x4(sheet, 64, 60, 1110, 0.5),
                c92.resolve("ink-sheet-3x4.png"));
        R9Images.writePng(R9Images.crop3x4(sheet, 64, 60, 1110, 1.0),
                c92.resolve("ink-sheet-1to1-3x4.png"));

        var appendedPaper = R9Paper.compose(R9Sample.physicsWithAppendedEnding(), style,
                "Yozai Light", mildInk);
        require(appendedPaper.count() >= 1, "appended draft page count");
        var appendedImage = appendedPaper.render(0);
        var appendedLines = appendedPaper.lineInfo(0);
        boolean prefixLines = appendedLines.size() >= baseLines.size()
                && appendedLines.subList(0, baseLines.size()).equals(baseLines);
        int prefixBottom = Math.min(R9Paper.HEIGHT, baseLines.getLast().rule());
        boolean prefixPixels = prefixPixelsEqual(images.get("mild-81437"), appendedImage, prefixBottom);
        R9Images.writePng(appendedImage, c92.resolve("stability-page-1.png"));

        var summary = new StringBuilder();
        summary.append("section: C92 intra-glyph variation with fixed Yozai Light and R7 whole-line seed\n");
        summary.append("page_px: ").append(R9Paper.WIDTH).append('x').append(R9Paper.HEIGHT).append('\n');
        summary.append("style: R7Style.wholeLine(").append(SEED).append(") from archived R7Style\n");
        summary.append("layout_family: Yozai Light (unchanged)\n");
        summary.append("formulas: PaperFormula faces unchanged; regions=").append(baseRegions.size()).append('\n');
        summary.append("baseline_source: ").append(baseline.source()).append('\n');
        summary.append("disabled_equals_archived_baseline: true\n");
        summary.append("all_line_geometry_same: true\n");
        summary.append("all_formula_geometry_same: true\n");
        summary.append("all_formula_pixels_same: true\n");
        for (var item : cases) {
            var output = outputs.get(item.slug());
            summary.append("case[").append(item.slug()).append("]: ink=").append(styleParameters(item.ink()))
                    .append(" pages=1 diffPixelsVsOff=").append(diffPixels(images.get("off"), images.get(item.slug())))
                    .append(" png=").append(display(output.png()))
                    .append(" pdf=").append(display(output.pdf()))
                    .append(" png_sha256=").append(output.pngSha256())
                    .append(" pixel_sha256=").append(output.pixelSha256()).append('\n');
        }
        summary.append("same_seed_repeat_pixel_identical: true\n");
        summary.append("different_seed_changes_body_pixels: true\n");
        summary.append("pressure_layer_changes_pixels: true\n");
        summary.append("glyph_instances_tested: 6; distinct_rasters=")
                .append(new TreeSet<>(glyphHashes).size()).append("; same_seed_position_stable=true\n");
        summary.append("appended_draft_pages: ").append(appendedPaper.count()).append('\n');
        summary.append("appended_prefix_line_info_unchanged: ").append(prefixLines).append('\n');
        summary.append("appended_prefix_pixels_unchanged_before_rule=").append(prefixPixels).append('\n');
        summary.append("prefix_pixel_check_bottom_y: ").append(prefixBottom)
                .append(" (page number area masked)\n");
        summary.append("ink_sheet_png: ").append(display(sheetOut.png())).append('\n');
        summary.append("ink_sheet_pdf: ").append(display(sheetOut.pdf())).append('\n');
        summary.append("ink_sheet_3x4: ").append(display(c92.resolve("ink-sheet-3x4.png"))).append('\n');
        summary.append("ink_sheet_1to1_3x4: ").append(display(c92.resolve("ink-sheet-1to1-3x4.png"))).append('\n');
        summary.append("pdf_readback: all generated C92 PDFs exact by project parser\n");
        writeText(c92.resolve("summary.txt"), summary.toString());

        writeText(run.resolve("local-summary.txt"),
                "baseline_source: " + baseline.source() + "\n"
                        + "baseline_png: " + display(baseline.png()) + "\n"
                        + "baseline_pdf: " + display(baseline.pdf()) + "\n"
                        + "c92_pages: 1 per case\n"
                        + "c92_summary: " + display(c92.resolve("summary.txt")) + "\n"
                        + "c92_compare_3x4: " + display(c92.resolve("compare-3x4.png")) + "\n"
                        + "c92_ink_sheet_1to1_3x4: " + display(c92.resolve("ink-sheet-1to1-3x4.png")) + "\n"
                        + "status: local_complete\n");
        require(prefixLines && prefixPixels, "appended suffix must not change the original prefix");
        System.out.println("R9_LOCAL_OK run=" + display(run) + " baseline=exact c92=" + cases.size()
                + " prefixStable=true");
    }

    private static boolean prefixPixelsEqual(BufferedImage baseline, BufferedImage appended, int bottom) {
        int[] a = new int[R9Paper.WIDTH];
        int[] b = new int[R9Paper.WIDTH];
        for (int y = 0; y < bottom; y++) {
            baseline.getRGB(0, y, R9Paper.WIDTH, 1, a, 0, R9Paper.WIDTH);
            appended.getRGB(0, y, R9Paper.WIDTH, 1, b, 0, R9Paper.WIDTH);
            for (int x = 0; x < R9Paper.WIDTH; x++) {
                if (x >= 1000 && y >= 70 && y <= 130) continue; // page count "01 / 01" vs "01 / 02"
                if (a[x] != b[x]) return false;
            }
        }
        return true;
    }

    private static String coverageText(R9FontAudit.Coverage coverage) {
        var parts = new ArrayList<String>();
        coverage.fallbacks().forEach((family, count) -> parts.add(family + "=" + count));
        return String.join(";", parts);
    }

    private static void fonts(Path run, Path yozaiPath, Path fontDirectory) throws Exception {
        var yozai = registerYozai(yozaiPath);
        var skipped = new ArrayList<String>();
        var candidates = registerCandidates(fontDirectory, skipped);
        Path baselineFile = run.resolve("baseline/physics.png");
        if (!Files.isRegularFile(baselineFile)) {
            throw new IOException("Run baseline is missing; run local first");
        }
        Path fonts = freshDirectory(run.resolve("fonts"));
        var baselineImage = R9Images.read(baselineFile);
        var basePaper = R9Paper.compose(R9Sample.physics(), R7Style.wholeLine(SEED),
                "Yozai Light", R9InkStyle.off(SEED));
        var baseLines = basePaper.lineInfo(0);
        var baseRegions = basePaper.formulaRegions(0);
        require(samePixels(basePaper.render(0), baselineImage),
                "frozen layout baseline reproduces the archived image");
        var specimen = R9FontAudit.proseSpecimen(R9Sample.physics());

        R9Images.writePng(R9Images.crop3x4(baselineImage, STANDARD_X, STANDARD_Y,
                STANDARD_WIDTH, STANDARD_SCALE), fonts.resolve("baseline-crop-3x4.png"));
        R9Images.writePng(R9Images.crop3x4(baselineImage, DETAIL_X, DETAIL_Y, DETAIL_WIDTH, 1.0),
                fonts.resolve("baseline-detail-1to1-3x4.png"));
        var panels = new ArrayList<R9Images.Panel>();
        var overview = new ArrayList<R9Images.Panel>();
        panels.add(new R9Images.Panel(YOZAI.label(),
                R9Images.crop3x4(baselineImage, STANDARD_X, STANDARD_Y, STANDARD_WIDTH, STANDARD_SCALE)));
        overview.add(new R9Images.Panel(YOZAI.label(),
                R9Images.crop(baselineImage, 0, 0, baselineImage.getWidth(), baselineImage.getHeight(),
                        0.24, 0.24)));

        var table = new StringBuilder();
        table.append("slug\tlabel\tversion\tjava_family\tpostscript\tfile\tbytes\tsha256\tos2_weight\t")
                .append("java_bold\tjava_italic\tsource\tlicense\tlicense_files\tprose_total\tprose_unique\t")
                .append("missing_occurrences\tunique_missing\tunresolved\tfallbacks\tmissing_codepoints\t")
                .append("line_info_same\tformula_regions_same\tformula_pixels_same\tpages\n");
        var baselineCoverage = R9FontAudit.coverage("Yozai Light", specimen);
        table.append(row(YOZAI, yozai.info(), baselineCoverage, baseLines.size() == baseLines.size(),
                true, true, 1));
        var summary = new StringBuilder();
        summary.append("section: C91 font comparison; frozen Yozai Light layout, only glyph outlines change\n");
        summary.append("comparison_seed: ").append(SEED).append('\n');
        summary.append("layout_family: Yozai Light (baseline 17 lines; page 1240x1754)\n");
        summary.append("formula_tokens: ").append(baseRegions.size()).append("; formula code/pixels unchanged\n");
        summary.append("display_mode: candidate glyph in frozen baseline cell, centered without horizontal scaling\n");
        summary.append("baseline_sha256: ").append(hash(baselineFile)).append('\n');
        summary.append("line_info_same_and_formula_regions_same_required=true\n");
        summary.append("formula_pixels_same_required=true\n");
        for (var skippedItem : skipped) summary.append("skipped: ").append(skippedItem).append('\n');
        for (var candidate : candidates) {
            var paper = R9Paper.compose(R9Sample.physics(), R7Style.wholeLine(SEED),
                    "Yozai Light", candidate.info().family(), R9InkStyle.off(SEED));
            require(paper.count() == 1, "font page count " + candidate.spec().slug());
            boolean lineSame = paper.lineInfo(0).equals(baseLines);
            boolean regionSame = paper.formulaRegions(0).equals(baseRegions);
            require(lineSame, "font frozen line geometry " + candidate.spec().slug());
            require(regionSame, "font frozen formula geometry " + candidate.spec().slug());
            var image = paper.render(0);
            requireFormulaRegions(baselineImage, image, baseRegions, candidate.spec().slug());
            var output = saveSinglePage(fonts.resolve(candidate.spec().slug()), "physics.png",
                    "document.pdf", image);
            R9Images.writePng(R9Images.crop3x4(image, STANDARD_X, STANDARD_Y, STANDARD_WIDTH,
                    STANDARD_SCALE), fonts.resolve(candidate.spec().slug()).resolve("crop-3x4.png"));
            R9Images.writePng(R9Images.crop3x4(image, DETAIL_X, DETAIL_Y, DETAIL_WIDTH, 1.0),
                    fonts.resolve(candidate.spec().slug()).resolve("detail-1to1-3x4.png"));
            panels.add(new R9Images.Panel(candidate.spec().label(),
                    R9Images.crop3x4(image, STANDARD_X, STANDARD_Y, STANDARD_WIDTH, STANDARD_SCALE)));
            overview.add(new R9Images.Panel(candidate.spec().label(),
                    R9Images.crop(image, 0, 0, image.getWidth(), image.getHeight(), 0.24, 0.24)));
            var coverage = R9FontAudit.swappedCoverage("Yozai Light", candidate.info().family(), specimen);
            table.append(row(candidate.spec(), candidate.info(), coverage, lineSame, regionSame, true, 1));
            summary.append("candidate[").append(candidate.spec().slug()).append("]: family=")
                    .append(candidate.info().family()).append(" version=").append(candidate.spec().version())
                    .append(" page=1 line_info_same=true formula_regions_same=true formula_pixels_same=true")
                    .append(" png=").append(display(output.png())).append(" pdf=").append(display(output.pdf()))
                    .append(" png_sha256=").append(output.pngSha256()).append('\n');
        }
        writeText(fonts.resolve("font-audit.tsv"), table.toString());
        if (!candidates.isEmpty()) {
            R9Images.writePng(R9Images.contactSheet(
                    "Round-nine C91 fonts - frozen layout, same 3:4 region", panels, 3),
                    fonts.resolve("compare-3x4.png"));
            R9Images.writePng(R9Images.contactSheet("Round-nine C91 - full pages", overview, 3),
                    fonts.resolve("overview.png"));
        }
        summary.append("candidates_present: ").append(candidates.size()).append('\n');
        summary.append("candidates_skipped: ").append(skipped.size()).append('\n');
        summary.append("status: fonts_complete\n");
        writeText(fonts.resolve("summary.txt"), summary.toString());
        System.out.println("R9_FONTS_OK run=" + display(run) + " candidates=" + candidates.size()
                + " skipped=" + skipped.size() + " frozenLayout=true");
    }

    private static String row(FontSpec spec, R9FontAudit.FileInfo info, R9FontAudit.Coverage coverage,
                              boolean lineSame, boolean regionSame, boolean pixelsSame, int pages) {
        return String.join("\t",
                spec.slug(), spec.label(), spec.version(), info.family(), info.postScriptName(),
                info.fileName(), Long.toString(info.bytes()), info.sha256(),
                Integer.toString(info.os2Weight()), Boolean.toString(info.javaBold()),
                Boolean.toString(info.javaItalic()), spec.source(), spec.license(), spec.licenseFiles(),
                Integer.toString(coverage.total()), Integer.toString(coverage.unique()),
                Integer.toString(coverage.missingOccurrences()), Integer.toString(coverage.uniqueMissing()),
                Integer.toString(coverage.unresolved()), coverageText(coverage), coverage.missingCodepoints(),
                Boolean.toString(lineSame), Boolean.toString(regionSame), Boolean.toString(pixelsSame),
                Integer.toString(pages)) + "\n";
    }

    private static void bank(Path run, Path yozaiPath, Path fontDirectory) throws Exception {
        registerYozai(yozaiPath);
        var skipped = new ArrayList<String>();
        var candidates = registerCandidates(fontDirectory, skipped);
        Path bank = freshDirectory(run.resolve("bank"));
        if (candidates.isEmpty()) {
            writeText(bank.resolve("summary.txt"), "status: skipped; no approved public font candidates\n"
                    + String.join("\n", skipped) + "\n");
            System.out.println("R9_BANK_OK run=" + display(run) + " candidates=0 skipped=" + skipped.size());
            return;
        }
        var variants = new ArrayList<R9BankLab.Variant>();
        for (var candidate : candidates) {
            variants.add(new R9BankLab.Variant(
                    candidate.spec().label() + " / " + candidate.spec().version(),
                    candidate.info().family(), candidate.font()));
        }
        var first = R9BankLab.render(variants, "Yozai Light", SEED);
        var second = R9BankLab.render(variants, "Yozai Light", OTHER_SEED);
        var repeat = R9BankLab.render(variants, "Yozai Light", SEED);
        require(samePixels(first.image(), repeat.image()), "bank same-seed repeat");
        require(!samePixels(first.image(), second.image()), "bank different seeds change selection");
        require(first.hits() > 0, "bank must have real public-font hits");
        require(first.absent() > 0, "bank must demonstrate a missing fallback");
        var out1 = saveSinglePage(bank.resolve("seed-81437"), "page.png", "document.pdf", first.image());
        var out2 = saveSinglePage(bank.resolve("seed-81439"), "page.png", "document.pdf", second.image());
        var crop1 = R9Images.crop3x4(first.image(), 64, 60, 1110, 0.5);
        var crop2 = R9Images.crop3x4(second.image(), 64, 60, 1110, 0.5);
        R9Images.writePng(crop1, bank.resolve("seed-81437").resolve("crop-3x4.png"));
        R9Images.writePng(crop2, bank.resolve("seed-81439").resolve("crop-3x4.png"));
        R9Images.writePng(R9Images.contactSheet(
                "Round-nine C93 public-font glyph bank - two stable seeds",
                List.of(new R9Images.Panel("seed 81437", crop1),
                        new R9Images.Panel("seed 81439", crop2)), 2), bank.resolve("compare-3x4.png"));
        var summary = new StringBuilder();
        summary.append("section: C93 public font glyph bank; real public fonts, NOT same-writer handwriting\n");
        summary.append("layout: Yozai Light frozen 54px cells; candidate glyph centered in baseline cell\n");
        summary.append("base_family: Yozai Light\n");
        summary.append("public_fonts: ").append(variants.size()).append('\n');
        for (var candidate : candidates) {
            summary.append("candidate[").append(candidate.spec().slug()).append("]: file=")
                    .append(candidate.info().fileName()).append(" sha256=").append(candidate.info().sha256())
                    .append(" version=").append(candidate.spec().version()).append('\n');
        }
        summary.append("seed_81437: hits=").append(first.hits()).append(" absent=").append(first.absent())
                .append(" fallback=").append(first.fallback()).append(" variants=").append(first.variantUse())
                .append(" per_codepoint=").append(first.perCodePointHits())
                .append(" missing=").append(first.missingCodepoints()).append('\n');
        summary.append("seed_81439: hits=").append(second.hits()).append(" absent=").append(second.absent())
                .append(" fallback=").append(second.fallback()).append(" variants=").append(second.variantUse())
                .append(" per_codepoint=").append(second.perCodePointHits())
                .append(" missing=").append(second.missingCodepoints()).append('\n');
        summary.append("same_seed_repeat_pixel_identical: true\n");
        summary.append("different_seed_diff_pixels: ").append(diffPixels(first.image(), second.image())).append('\n');
        summary.append("png_81437: ").append(display(out1.png())).append('\n');
        summary.append("pdf_81437: ").append(display(out1.pdf())).append('\n');
        summary.append("png_81439: ").append(display(out2.png())).append('\n');
        summary.append("pdf_81439: ").append(display(out2.pdf())).append('\n');
        summary.append("limitation: this is a bank of different public font styles, not multiple samples "
                + "from one public writer; true public multi-writer samples remain NOT_TESTED\n");
        summary.append("pdf_readback: both generated PDFs exact by project parser\n");
        writeText(bank.resolve("summary.txt"), summary.toString());
        System.out.println("R9_BANK_OK run=" + display(run) + " candidates=" + candidates.size()
                + " hits=" + first.hits() + " fallback=" + first.fallback());
    }

    private static void strokes(Path run, Path yozaiPath, Path fontDirectory, Path hanziDirectory)
            throws Exception {
        registerYozai(yozaiPath);
        var skipped = new ArrayList<String>();
        var candidates = registerCandidates(fontDirectory, skipped);
        var data = R9StrokeLab.load(hanziDirectory);
        var choices = new ArrayList<R9StrokeLab.FontChoice>();
        choices.add(new R9StrokeLab.FontChoice(YOZAI.label(),
                new Font("Yozai Light", Font.PLAIN, 1), true));
        for (var candidate : candidates) {
            choices.add(new R9StrokeLab.FontChoice(candidate.spec().label(), candidate.font(), true));
        }
        var result = R9StrokeLab.render(data, choices);
        Path strokes = freshDirectory(run.resolve("strokes"));
        Path letters = strokes.resolve("letters");
        Path phrases = strokes.resolve("phrases");
        var lettersOut = saveSinglePage(letters, "page.png", "document.pdf", result.mediansPage());
        var phrasesOut = saveSinglePage(phrases, "page.png", "document.pdf", result.phrasePage());
        R9Images.writePng(R9Images.crop3x4(result.mediansPage(), 30, 30, 1170, 0.5),
                letters.resolve("crop-3x4.png"));
        R9Images.writePng(R9Images.crop3x4(result.phrasePage(), 30, 30, 1170, 0.5),
                phrases.resolve("crop-3x4.png"));
        var summary = new StringBuilder();
        summary.append("section: C94 stroke-order medians / controlled pressure local experiment\n");
        summary.append("data_source: Make Me a Hanzi / Hanzi Writer Data commit "
                + "68d10a4b21150cae5e1ebbd223eed289cf32d90c; Arphic Public License\n");
        summary.append("data_scope: only 8 public glyph records; raw JSON kept in temp, not in repository\n");
        summary.append("trust_boundary: stroke order and medians are public; pressure/width profile is our algorithm, "
                + "not measured human pen pressure; no adjacent-stroke or adjacent-character lines invented\n");
        summary.append("characters: ");
        var counts = new ArrayList<String>();
        for (var glyph : data) {
            counts.add(glyph.character() + "=" + glyph.strokeCount());
            summary.append(glyph.character()).append(' ');
        }
        summary.append('\n');
        summary.append("stroke_counts: ").append(String.join(",", counts)).append('\n');
        summary.append("font_rows: ");
        var fontLabels = new ArrayList<String>();
        for (var choice : choices) fontLabels.add(choice.label());
        summary.append(String.join(" | ", fontLabels)).append('\n');
        summary.append("letters_png: ").append(display(lettersOut.png())).append('\n');
        summary.append("letters_pdf: ").append(display(lettersOut.pdf())).append('\n');
        summary.append("letters_crop_3x4: ").append(display(letters.resolve("crop-3x4.png"))).append('\n');
        summary.append("phrases_png: ").append(display(phrasesOut.png())).append('\n');
        summary.append("phrases_pdf: ").append(display(phrasesOut.pdf())).append('\n');
        summary.append("phrases_crop_3x4: ").append(display(phrases.resolve("crop-3x4.png"))).append('\n');
        summary.append("pdf_readback: both generated PDFs exact by project parser\n");
        summary.append("missing_or_unresolved: none for requested 8 characters\n");
        summary.append("recommendation: font-native connected strokes and algorithm pressure are shown separately; "
                + "user must judge phrase legibility\n");
        writeText(strokes.resolve("summary.txt"), summary.toString());
        System.out.println("R9_STROKES_OK run=" + display(run) + " chars=" + data.size()
                + " fonts=" + choices.size());
    }
}
