package org.quietcampus.desktop;

import org.quietcampus.desktop.WorkspaceStudy.Draft;

import java.awt.Color;
import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Round-ten C synthetic hard-pen experiment.
 *
 * <p>Only Long Cang and Zhi Mang Xing are compared. The fixed layout, formulas,
 * seed, paper guide, ink and visible sizes are inherited from round nine. Each
 * candidate has original, thin-only, balance-only, combined mild, combined
 * moderate and an optional over-thin stress case.</p>
 */
public final class PaperR10 {
    static final long SEED = 81437L;
    static final int WIDTH = 1240;
    static final int HEIGHT = 1754;
    private static final Path REPO_ROOT = Path.of("").toAbsolutePath().normalize();
    private static final Path TARGET = REPO_ROOT.resolve("target-round10/C");
    private static final String YOZAI_FAMILY = "Yozai Light";
    private static final String YOZAI_SHA256 =
            "0EFC843308810C04EC394D8AF27D0871ADA3A9CC4860A226ABDE88A1BC67B3BD";
    private static final String LONGCANG_SHA256 =
            "E5BF2C3F24EF2327C6F136D8F73E2F9DFDF44896FDBEB35A9515F44777BB91BC";
    private static final String ZHIMANGXING_SHA256 =
            "644E0CAE9B40F0B10AB729A01BD32032E3973BAC22BE3DCCAE01BF6AE7FDE969";
    private static final String LONGCANG_ROUND9_PNG =
            "6246C6BF9BB5B17A2371143534DBB0EF4E375EC57AA24BEDF5864F9A4E89981A";
    private static final String ZHIMANGXING_ROUND9_PNG =
            "B7BDEC386BFC4A0E6A3C7FA9A1C945E44B380CBB546EFF68D07EEE6247E65C66";
    private static final int STANDARD_X = 40;
    private static final int STANDARD_Y = 40;
    private static final int STANDARD_WIDTH = 1110;
    private static final double STANDARD_SCALE = 0.4;
    private static final int DETAIL_X = 86;
    private static final int DETAIL_Y = 300;
    private static final int DETAIL_WIDTH = 1008;
    private static final double DETAIL_SCALE = 1.0;
    private static final double MEASURE_SIZE = 38.0;
    private static final double FOCUS_SIZE = 70.0;
    private static final Color PAPER = new Color(0xfffefa);
    private static final Color INK = new Color(0x1c3963);
    private static final Color HEAD = new Color(0x142f57);
    private static final Color LABEL = new Color(0x41556b);

    record FontSpec(String role, String slug, String label, String fileName, String family,
                    String version, String sha256, int os2Weight, String source, String license,
                    String licenseFiles, String round9PngSha256) {
    }

    record RegisteredFont(FontSpec spec, R9FontAudit.FileInfo info) {
    }

    record PageOutput(Path directory, Path png, Path pdf, Path readback,
                      String pngSha256, String pdfSha256) {
    }

    record StyleRender(R10GlyphStyle style, BufferedImage image, PageOutput page,
                       long composeNanos, long renderNanos, long diffPixelsFromOriginal) {
    }

    record SampleGlyph(int codePoint, String character, PaperFormula.Box box,
                       R10GlyphFilter.Raster baseline, R10StrokeMetrics.Result baselineMetrics) {
    }

    record StyleMetrics(R10GlyphStyle style, R10StrokeMetrics.WidthStats widths, int glyphCount,
                        int baselineComponents, int components, int baselineHoles, int holes,
                        int newComponents, int lostComponents, int mergedComponents,
                        int holesClosed, int holesOpened, int newHoles, int clippedGlyphs,
                        int outputNewComponents, int outputLostComponents,
                        int outputMergedComponents, int outputHolesClosed,
                        int outputHolesOpened, int outputNewHoles,
                        int splitComponents, int outputSplitComponents) {
    }

    private static final FontSpec YOZAI = new FontSpec(
            "layout-fallback", "yozai-light", "Yozai Light（版式/回退）", "Yozai-Light.ttf",
            "Yozai Light", "0.868; September 12, 2025", YOZAI_SHA256, 300,
            "lxgw/yozai-font release v0.868; approved round-8 cache",
            "SIL OFL 1.1", "yozai-font-OFL.txt (round-8 temp cache)", "");

    private static final List<FontSpec> FONTS = List.of(
            new FontSpec("candidate", "long-cang", "Long Cang（龙藏体）",
                    "LongCang-Regular.ttf", "Long Cang", "2.001", LONGCANG_SHA256, 400,
                    "google/fonts commit d50d12f162efc7bde4ce60f64b03949c56c9f317 ofl/longcang",
                    "SIL OFL 1.1", "LongCang-OFL.txt", LONGCANG_ROUND9_PNG),
            new FontSpec("candidate", "zhi-mang-xing", "Zhi Mang Xing（志莽行书）",
                    "ZhiMangXing-Regular.ttf", "Zhi Mang Xing", "2.001",
                    ZHIMANGXING_SHA256, 400,
                    "google/fonts commit d50d12f162efc7bde4ce60f64b03949c56c9f317 ofl/zhimangxing",
                    "SIL OFL 1.1", "ZhiMangXing-OFL.txt", ZHIMANGXING_ROUND9_PNG));

    private PaperR10() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            throw new IllegalArgumentException("Usage: PaperR10 <fresh-run-dir> <font-dir>");
        }
        checkSplits();
        render(normalizeRun(Path.of(args[0])), normalizeFontDirectory(Path.of(args[1])));
    }

    private static void checkSplits() {
        checkMask("#####", "#.#.#", 1, 0, 0, 0);
        checkMask("###.#.#", "#.#.###", 1, 1, 0, 0);
        checkMask("..###", "###..", 0, 0, 0, 0);
        checkMask("##..#", "##..#", 0, 0, 0, 0);
        checkMask("##...", "...##", 0, 0, 1, 1);
    }

    private static void checkMask(String original, String changed, int split, int merged, int lost, int created) {
        var base = strip(original);
        var candidate = strip(changed);
        var high = R10StrokeMetrics.measure(candidate, base);
        var low = R10StrokeMetrics.measureOutput(candidate, base);
        if (high.splitComponents() != split || high.mergedComponents() != merged
                || high.lostComponents() != lost || high.newComponents() != created
                || low.splitComponents() != split || low.mergedComponents() != merged
                || low.lostComponents() != lost || low.newComponents() != created) {
            throw new AssertionError("Ink overlap counts differ for " + original + " -> " + changed);
        }
    }

    private static R10GlyphFilter.Raster strip(String pattern) {
        int scale = R10GlyphFilter.SUPERSAMPLE;
        int w = pattern.length() + 2;
        byte[] alpha = new byte[w * 3 * scale * scale];
        for (int x = 0; x < pattern.length(); x++) {
            if (pattern.charAt(x) != '#') continue;
            for (int y = scale; y < 2 * scale; y++) {
                int start = (y * w + x + 1) * scale;
                Arrays.fill(alpha, start, start + scale, (byte) 255);
            }
        }
        return new R10GlyphFilter.Raster(w * scale, 3 * scale, w, 3, alpha);
    }

    private static Path normalizeRun(Path requested) throws IOException {
        Path absolute = requested.toAbsolutePath().normalize();
        if (!absolute.startsWith(TARGET) || absolute.equals(TARGET)
                || !Files.isDirectory(absolute, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("Output must be a prepared fresh directory below target-round10/C");
        }
        for (String existing : List.of("fonts", "inputs", "audit", "summary.txt",
                "stroke-metrics.tsv", "glyph-metrics.tsv")) {
            if (Files.exists(absolute.resolve(existing), LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalStateException("Refusing to overwrite an existing run output: "
                        + existing + " in " + display(absolute));
            }
        }
        return absolute;
    }

    private static Path normalizeFontDirectory(Path requested) throws IOException {
        Path real = requested.toRealPath();
        Path repo = REPO_ROOT.toRealPath();
        if (!Files.isDirectory(real)) throw new IOException("Font directory is not a directory");
        if (real.startsWith(repo)) {
            throw new IllegalArgumentException("Approved external fonts must stay outside the repository");
        }
        return real;
    }

    private static RegisteredFont loadFont(FontSpec spec, Path fontDir) throws IOException {
        Path file = fontDir.resolve(spec.fileName());
        if (!Files.isRegularFile(file)) {
            throw new IOException("Missing approved font " + spec.fileName()
                    + " in the supplied font directory; no download or substitution is attempted");
        }
        var info = R9FontAudit.inspect(file);
        require(info.sha256().equals(spec.sha256()), "approved SHA-256 for " + spec.slug());
        require(info.os2Weight() == spec.os2Weight(), "true OS/2 weight for " + spec.slug());
        require(info.family().equals(spec.family()), "font family for " + spec.slug());
        require(!info.javaBold() && !info.javaItalic(), "no faux bold/italic for " + spec.slug());
        R9FontAudit.register(info.path());
        require(R9FontAudit.available(spec.family()), "JVM registered " + spec.family());
        return new RegisteredFont(spec, info);
    }

    private static void render(Path run, Path fontDir) throws Exception {
        var draft = R9Sample.physics();
        var yozai = loadFont(YOZAI, fontDir);
        var candidates = new ArrayList<RegisteredFont>();
        for (var spec : FONTS) candidates.add(loadFont(spec, fontDir));
        DirectoryGuard.ensureFresh(run.resolve("audit"));
        DirectoryGuard.ensureFresh(run.resolve("inputs"));
        DirectoryGuard.ensureFresh(run.resolve("fonts"));

        String specimen = R9FontAudit.proseSpecimen(draft);
        var coverage = new java.util.LinkedHashMap<String, R9FontAudit.Coverage>();
        for (var font : candidates) {
            var value = R9FontAudit.swappedCoverage(YOZAI_FAMILY, font.info.family(), specimen);
            require(value.total() == 208 && value.unique() == 121,
                    "round-nine prose specimen count for " + font.spec().slug());
            require(value.unresolved() == 0, "no unresolved glyphs for " + font.spec().slug());
            require(value.missingOccurrences() == 1 && value.uniqueMissing() == 1
                            && value.missingCodepoints().equals("U+00B7"),
                    "expected single middle-dot fallback for " + font.spec().slug());
            coverage.put(font.spec().slug(), value);
        }

        Path inputs = run.resolve("inputs");
        Path physics = inputs.resolve("physics.txt");
        writeText(physics, R9Sample.physicsText());
        writeText(inputs.resolve("summary.txt"),
                "physics.txt sha256: " + sha(physics) + "\n"
                        + "encoding: UTF-8 without BOM\n"
                        + "source: archived PenSample.java synthetic spring-oscillator draft, reproduced by round-nine R9Sample\n"
                        + "seed: " + SEED + "\n");

        writeFontAudit(run.resolve("audit").resolve("font-audit.tsv"), yozai, candidates, coverage);
        writeSourceManifest(run.resolve("audit").resolve("source-manifest.txt"), yozai, candidates,
                coverage);

        var aggregate = new ArrayList<String>();
        aggregate.add(METRIC_HEADER);
        var glyphRows = new ArrayList<String>();
        glyphRows.add(GLYPH_HEADER);
        var runSummary = new StringBuilder();
        runSummary.append("round: 10\nlane: C\nseed: ").append(SEED).append('\n')
                .append("page_px: ").append(WIDTH).append('x').append(HEIGHT).append('\n')
                .append("layout_family: Yozai Light (fixed round-nine metrics)\n")
                .append("display_fonts: Long Cang 2.001, Zhi Mang Xing 2.001\n")
                .append("style_count_per_font: ").append(stylesFor("").size()).append('\n')
                .append("measurement_frame: canonical unjittered Han glyphs at 38px, alpha>=128, 4x supersampling\n")
                .append("width_proxy: 2 * EDT centre distance at distance ridges, divided by supersampling\n")
                .append("topology_columns: unprefixed=4x construction mask; out_=final 38px area-downsampled output mask\n")
                .append("pdf_readback: project PaperPdfReadback only, not an independent viewer\n")
                .append("page_count: 1 per case; formula tokens: 14\n\n");

        for (var font : candidates) {
            var fontCoverage = coverage.get(font.spec().slug());
            Path fontRoot = run.resolve("fonts").resolve(font.spec().slug());
            DirectoryGuard.ensureFresh(fontRoot);
            var styles = stylesFor(font.spec().slug());
            var renders = renderFont(font, styles, draft, fontRoot, fontCoverage);
            var measurements = measureFont(font, styles, renders, aggregate, glyphRows, fontCoverage);
            writeFontOutputs(font, styles, renders, measurements, draft, fontRoot, runSummary, fontCoverage);
        }

        writeText(run.resolve("stroke-metrics.tsv"), String.join("\n", aggregate) + "\n");
        writeText(run.resolve("glyph-metrics.tsv"), String.join("\n", glyphRows) + "\n");
        writeText(run.resolve("summary.txt"), runSummary.toString());
        System.out.println("R10_RENDER_OK run=" + display(run) + " fonts=" + candidates.size()
                + " styles=" + stylesFor("").size() + " pages="
                + (candidates.size() * stylesFor("").size()));
    }

    private static List<StyleRender> renderFont(RegisteredFont font, List<R10GlyphStyle> styles,
                                                Draft draft, Path fontRoot,
                                                R9FontAudit.Coverage coverage)
            throws IOException {
        var style = R7Style.wholeLine(SEED);
        var reference = R9Paper.compose(draft, style, YOZAI_FAMILY, font.spec().family(),
                R9InkStyle.off(SEED));
        require(reference.count() == 1, "round-nine reference page count");
        require(reference.lineInfo(0).size() == 17, "round-nine reference line count");
        require(reference.formulaRegions(0).size() == 14, "round-nine reference formula count");
        var referenceImage = reference.render(0);

        var renders = new ArrayList<StyleRender>();
        R10Paper basePaper = null;
        BufferedImage baseImage = null;
        List<R10Paper.LineInfo> baseLines = null;
        List<R10Paper.Rect> baseRegions = null;
        for (var glyphStyle : styles) {
            long composeStart = System.nanoTime();
            var paper = R10Paper.compose(draft, style, YOZAI_FAMILY, font.spec().family(), glyphStyle);
            long composeEnd = System.nanoTime();
            require(paper.count() == 1, "page count for " + font.spec().slug() + "/" + glyphStyle.slug());
            var image = paper.render(0);
            long renderEnd = System.nanoTime();
            require(image.getWidth() == WIDTH && image.getHeight() == HEIGHT, "page dimensions");
            var lines = paper.lineInfo(0);
            var regions = paper.formulaRegions(0);
            require(regions.size() == 14, "formula token count for " + glyphStyle.slug());
            if (glyphStyle.slug().equals("original")) {
                require(samePixels(image, referenceImage),
                        "round-nine off state restored for " + font.spec().slug());
                require(lines.size() == 17, "round-ten original line count");
                basePaper = paper;
                baseImage = image;
                baseLines = lines;
                baseRegions = regions;
            } else {
                require(baseImage != null, "original must be the first style");
                require(lines.equals(baseLines), "line geometry for " + glyphStyle.slug());
                require(regions.equals(baseRegions), "formula geometry for " + glyphStyle.slug());
                requireFormulaRegions(baseImage, image, baseRegions, glyphStyle.slug());
                require(!samePixels(baseImage, image), "style changes no pixels: " + glyphStyle.slug());
            }
            Path styleDir = fontRoot.resolve(glyphStyle.slug());
            var page = savePage(styleDir, "physics.png", "document.pdf", image);
            R9Images.writePng(R9Images.crop3x4(image, STANDARD_X, STANDARD_Y,
                    STANDARD_WIDTH, STANDARD_SCALE), styleDir.resolve("crop-3x4.png"));
            R9Images.writePng(R9Images.crop3x4(image, DETAIL_X, DETAIL_Y,
                    DETAIL_WIDTH, DETAIL_SCALE), styleDir.resolve("detail-1to1-3x4.png"));
            if (glyphStyle.slug().equals("original")) {
                require(page.pngSha256().equals(font.spec().round9PngSha256()),
                        "round-nine original page PNG bytes for " + font.spec().slug());
            }
            long diff = glyphStyle.slug().equals("original") ? 0 : diffPixels(baseImage, image);
            renders.add(new StyleRender(glyphStyle, image, page, composeEnd - composeStart,
                    renderEnd - composeEnd, diff));
            writeText(styleDir.resolve("style.txt"),
                    "font: " + font.spec().label() + "\n"
                            + "font_family: " + font.spec().family() + "\n"
                            + "style: " + glyphStyle.slug() + "\n"
                            + "label: " + glyphStyle.label() + "\n"
                            + "parameters_38px: " + glyphStyle.parameters() + "\n"
                            + "page_size_scale: glyph_size/38\n"
                            + "seed: " + SEED + "\n"
                            + "page_count: 1\n"
                            + "line_count: " + lines.size() + "\n"
                            + "formula_regions: " + regions.size() + "\n"
                            + "formula_pixels_equal_to_original: true\n"
                            + "pdf_readback: exact pixels via project image-only PDF parser\n"
                            + "compose_ms: " + millis(composeEnd - composeStart) + "\n"
                            + "render_ms: " + millis(renderEnd - composeEnd) + "\n"
                            + "diff_pixels_from_original: " + diff + "\n"
                            + "crop_3x4: x=" + STANDARD_X + " y=" + STANDARD_Y + " w="
                            + STANDARD_WIDTH + " h=" + (STANDARD_WIDTH * 4 / 3)
                            + " scale=" + STANDARD_SCALE + "\n"
                            + "detail_1to1_3x4: x=" + DETAIL_X + " y=" + DETAIL_Y + " w="
                            + DETAIL_WIDTH + " h=" + (DETAIL_WIDTH * 4 / 3)
                            + " scale=" + DETAIL_SCALE + "\n"
                            + "png_sha256: " + page.pngSha256() + "\n"
                            + "pdf_sha256: " + page.pdfSha256() + "\n"
                            + "missing_occurrences: " + coverage.missingOccurrences() + "\n"
                            + "unresolved: " + coverage.unresolved() + "\n"
                            + "fallbacks: " + fallbackText(coverage) + "\n");
        }
        if (basePaper == null) throw new IllegalStateException("No original rendered");
        return renders;
    }

    private static List<StyleMetrics> measureFont(RegisteredFont font, List<R10GlyphStyle> styles,
                                                  List<StyleRender> renders,
                                                  List<String> aggregate, List<String> glyphRows,
                                                  R9FontAudit.Coverage coverage)
            throws IOException {
        var characters = measurementCharacters(R9Sample.physics());
        var layout = new R10TextFonts(true, YOZAI_FAMILY, font.spec().family(), R10GlyphStyle.original());
        var samples = new ArrayList<SampleGlyph>();
        var original = R10GlyphStyle.original();
        for (int cp : characters) {
            var box = layout.rawGlyphBox(cp, MEASURE_SIZE);
            var baseline = R10GlyphFilter.rasterize(box, MEASURE_SIZE, original);
            samples.add(new SampleGlyph(cp, new String(Character.toChars(cp)), box, baseline,
                    R10StrokeMetrics.measure(baseline, null)));
        }
        var resultList = new ArrayList<StyleMetrics>();
        for (var render : renders) {
            var widths = new ArrayList<Double>();
            int baselineComponents = 0;
            int components = 0;
            int baselineHoles = 0;
            int holes = 0;
            int newComponents = 0;
            int lostComponents = 0;
            int mergedComponents = 0;
            int holesClosed = 0;
            int holesOpened = 0;
            int newHoles = 0;
            int clipped = 0;
            int outputNewComponents = 0;
            int outputLostComponents = 0;
            int outputMergedComponents = 0;
            int outputHolesClosed = 0;
            int outputHolesOpened = 0;
            int outputNewHoles = 0;
            int splits = 0, outputSplits = 0;
            for (var sample : samples) {
                var raster = render.style().slug().equals("original") ? sample.baseline()
                        : R10GlyphFilter.rasterize(sample.box(), MEASURE_SIZE, render.style());
                var result = R10StrokeMetrics.measure(raster, sample.baseline());
                for (double value : result.widthSamples()) widths.add(value);
                baselineComponents += sample.baselineMetrics().components();
                components += result.components();
                baselineHoles += sample.baselineMetrics().holes();
                holes += result.holes();
                newComponents += result.newComponents();
                lostComponents += result.lostComponents();
                mergedComponents += result.mergedComponents();
                holesClosed += result.holesClosed();
                holesOpened += result.holesOpened();
                newHoles += result.newHoles();
                if (result.clipped()) clipped++;
                var output = R10StrokeMetrics.measureOutput(raster, sample.baseline());
                outputNewComponents += output.newComponents();
                outputLostComponents += output.lostComponents();
                outputMergedComponents += output.mergedComponents();
                outputHolesClosed += output.holesClosed();
                outputHolesOpened += output.holesOpened();
                outputNewHoles += output.newHoles();
                splits += result.splitComponents();
                outputSplits += output.splitComponents();
                glyphRows.add(glyphRow(font, render.style(), sample, result, output));
            }
            double[] sorted = widths.stream().mapToDouble(Double::doubleValue).toArray();
            Arrays.sort(sorted);
            var stats = R10StrokeMetrics.WidthStats.of(sorted);
            var metrics = new StyleMetrics(render.style(), stats, samples.size(),
                    baselineComponents, components, baselineHoles, holes, newComponents,
                    lostComponents, mergedComponents, holesClosed, holesOpened, newHoles, clipped,
                    outputNewComponents, outputLostComponents, outputMergedComponents,
                    outputHolesClosed, outputHolesOpened, outputNewHoles, splits, outputSplits);
            resultList.add(metrics);
            aggregate.add(metricRow(font, render, metrics, coverage));
        }
        return resultList;
    }

    private static void writeFontOutputs(RegisteredFont font, List<R10GlyphStyle> styles,
                                         List<StyleRender> renders, List<StyleMetrics> metrics,
                                         Draft draft, Path fontRoot, StringBuilder runSummary,
                                         R9FontAudit.Coverage coverage) throws IOException {
        var cropPanels = new ArrayList<R9Images.Panel>();
        var overviewPanels = new ArrayList<R9Images.Panel>();
        for (var render : renders) {
            var image = render.image();
            cropPanels.add(new R9Images.Panel(render.style().label(),
                    R9Images.crop3x4(image, STANDARD_X, STANDARD_Y, STANDARD_WIDTH, STANDARD_SCALE)));
            overviewPanels.add(new R9Images.Panel(render.style().label(),
                    R9Images.crop(image, 0, 0, WIDTH, HEIGHT, 0.24, 0.24)));
        }
        R9Images.writePng(R9Images.contactSheet("Round-ten C · " + font.spec().family()
                + " · same manuscript, same 3:4 region", cropPanels, 3),
                fontRoot.resolve("compare-3x4.png"));
        R9Images.writePng(R9Images.contactSheet("Round-ten C · " + font.spec().family()
                + " · full pages", overviewPanels, 3), fontRoot.resolve("overview.png"));

        var focus = focusSheet(font, styles);
        var focusPage = savePage(fontRoot.resolve("focus-sheet"), "focus-sheet.png",
                "focus-sheet.pdf", focus);
        var focusRepeat = focusSheet(font, styles);
        require(samePixels(focus, focusRepeat), "focus sheet deterministic repeat");

        var summary = new StringBuilder();
        summary.append("font: ").append(font.spec().label()).append('\n')
                .append("font_family: ").append(font.info().family()).append('\n')
                .append("version: ").append(font.spec().version()).append('\n')
                .append("file: ").append(font.info().fileName()).append('\n')
                .append("bytes: ").append(font.info().bytes()).append('\n')
                .append("sha256: ").append(font.info().sha256()).append('\n')
                .append("os2_weight: ").append(font.info().os2Weight()).append('\n')
                .append("java_bold: ").append(font.info().javaBold()).append('\n')
                .append("java_italic: ").append(font.info().javaItalic()).append('\n')
                .append("source: ").append(font.spec().source()).append('\n')
                .append("license: ").append(font.spec().license()).append('\n')
                .append("license_files: ").append(font.spec().licenseFiles()).append('\n')
                .append("layout_family: ").append(YOZAI_FAMILY).append('\n')
                .append("seed: ").append(SEED).append('\n')
                .append("page_px: 1240x1754\n")
                .append("prose_total: ").append(coverage.total()).append('\n')
                .append("prose_unique: ").append(coverage.unique()).append('\n')
                .append("missing_occurrences: ").append(coverage.missingOccurrences()).append('\n')
                .append("unique_missing: ").append(coverage.uniqueMissing()).append('\n')
                .append("unresolved: ").append(coverage.unresolved()).append('\n')
                .append("fallbacks: ").append(fallbackText(coverage)).append('\n')
                .append("missing_codepoints: ").append(coverage.missingCodepoints()).append('\n')
                .append("reference: round-nine R9Paper with ink disabled, pixel-equal original style\n")
                .append("round9_expected_original_png_sha256: ")
                .append(font.spec().round9PngSha256()).append('\n')
                .append("original_png_matches_round9_bytes: ")
                .append(renders.getFirst().page().pngSha256().equals(font.spec().round9PngSha256()))
                .append('\n')
                .append("original_png_sha256: ").append(renders.getFirst().page().pngSha256()).append('\n')
                .append("original_pdf_sha256: ").append(renders.getFirst().page().pdfSha256()).append('\n')
                .append("all_styles_formula_pixels_equal: true\n")
                .append("all_styles_line_geometry_equal: true\n")
                .append("all_styles_formula_geometry_equal: true\n")
                .append("all_pdfs_readback_exact_by_project_parser: true\n")
                .append("focus_sheet_png: ").append(display(focusPage.png())).append('\n')
                .append("focus_sheet_pdf: ").append(display(focusPage.pdf())).append('\n')
                .append("focus_sheet_seed: ").append(SEED).append('\n')
                .append("focus_sheet_text: 衡置振速度 / 平衡位置　振动　速度\n")
                .append("focus_sheet_layout: R7Style.original (no whole-glyph or line jitter), 70px, same style filters\n");
        for (int i = 0; i < renders.size(); i++) {
            var r = renders.get(i);
            var m = metrics.get(i);
            writeText(fontRoot.resolve(r.style().slug()).resolve("metrics.txt"),
                    "font: " + font.spec().label() + "\n"
                            + "style: " + r.style().slug() + "\n"
                            + "label: " + r.style().label() + "\n"
                            + "parameters_38px: " + r.style().parameters() + "\n"
                            + "measurement_frame: canonical unjittered Han glyphs at 38px, alpha>=128, 4x supersampling\n"
                            + "width_method: 2 * EDT centre distance at distance ridges / supersampling; linear-interpolation quantiles\n"
                            + "width_stats: " + metricText(m.widths()) + "\n"
                            + "topology_4x: " + topologyText(m) + "\n"
                            + "weighted_glyph_count: " + m.glyphCount() + "\n"
                            + "render_ms: " + millis(r.renderNanos()) + "\n"
                            + "compose_ms: " + millis(r.composeNanos()) + "\n"
                            + "png_sha256: " + r.page().pngSha256() + "\n"
                            + "pdf_sha256: " + r.page().pdfSha256() + "\n"
                            + "coverage: " + String.join("; ", summarizeCoverage(coverage)) + "\n");
            summary.append("style[").append(r.style().slug()).append("]: label=").append(r.style().label())
                    .append(" thinPx=").append(r.style().thinPx())
                    .append(" balance=").append(r.style().balance())
                    .append(" targetRadiusPx=").append(r.style().targetRadiusPx())
                    .append(" floorRadiusPx=").append(r.style().floorRadiusPx())
                    .append(" renderMs=").append(millis(r.renderNanos()))
                    .append(" composeMs=").append(millis(r.composeNanos()))
                    .append(" diffPixels=").append(r.diffPixelsFromOriginal())
                    .append(" png=").append(display(r.page().png()))
                    .append(" pdf=").append(display(r.page().pdf()))
                    .append(" png_sha256=").append(r.page().pngSha256())
                    .append(" pdf_sha256=").append(r.page().pdfSha256())
                    .append(" widths=").append(metricText(m.widths()))
                    .append(" topology=").append(topologyText(m)).append('\n');
        }
        writeText(fontRoot.resolve("summary.txt"), summary.toString());

        runSummary.append("font[").append(font.spec().slug()).append("]: family=")
                .append(font.info().family()).append(" version=").append(font.spec().version())
                .append(" sha256=").append(font.info().sha256())
                .append(" original_png_sha256=").append(renders.getFirst().page().pngSha256())
                .append(" original_png_matches_round9_bytes=")
                .append(renders.getFirst().page().pngSha256().equals(font.spec().round9PngSha256()))
                .append(" styles=").append(renders.size())
                .append(" coverage=").append(coverage.total()).append('/').append(coverage.unique())
                .append(" missing=").append(coverage.missingOccurrences())
                .append(" unresolved=").append(coverage.unresolved())
                .append(" fallbacks=").append(fallbackText(coverage)).append('\n');
        System.out.println("R10_FONT_OK font=" + font.spec().slug() + " styles=" + renders.size()
                + " originalPng=" + (renders.getFirst().page().pngSha256()
                .equals(font.spec().round9PngSha256()) ? "round9" : "pixel-equal"));
    }

    private static BufferedImage focusSheet(RegisteredFont font, List<R10GlyphStyle> styles) {
        var image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(PAPER);
            g.fillRect(0, 0, WIDTH, HEIGHT);
            g.setColor(new Color(0xe3edf2));
            for (int y = 250; y < 1510; y += 195) g.drawLine(70, y, WIDTH - 70, y);
            g.setColor(HEAD);
            g.setFont(new Font("SansSerif", Font.BOLD, 26));
            g.drawString("第十轮 C · " + font.info().family() + " · 70px 局部放大样张", 80, 82);
            g.setColor(LABEL);
            g.setFont(new Font("SansSerif", Font.PLAIN, 19));
            g.drawString("无整字/行随机扰动；字号、纸色和墨色相同；只测试笔画细化与均衡。", 80, 122);
            g.drawString("上：衡置振速度　下：平衡位置　振动　速度；公式不参与此页。", 80, 154);
            for (int i = 0; i < styles.size(); i++) {
                var style = styles.get(i);
                int baseline = 300 + i * 195;
                g.setColor(HEAD);
                g.setFont(new Font("SansSerif", Font.BOLD, 23));
                g.drawString(style.label(), 80, baseline - 30);
                g.setColor(LABEL);
                g.setFont(new Font("SansSerif", Font.PLAIN, 15));
                g.drawString(String.format(Locale.ROOT, "thin=%.2f  balance=%.2f", style.thinPx(),
                        style.balance()), 80, baseline - 4);
                var fonts = new R10TextFonts(true, YOZAI_FAMILY, font.info().family(), style);
                var first = fonts.jittered("衡置振速度", FOCUS_SIZE, R7Style.original(SEED),
                        "focus-first", 0);
                var second = fonts.jittered("平衡位置　振动　速度", FOCUS_SIZE,
                        R7Style.original(SEED), "focus-second", 0);
                first.paint(g, 330, baseline);
                second.paint(g, 330, baseline + 88);
            }
            g.setColor(LABEL);
            g.setFont(new Font("SansSerif", Font.PLAIN, 18));
            g.drawString("独立诊断页，不是物理稿正文，不是个人笔迹；不能代替整页验收。", 80, 1548);
            g.drawString("各档为强度对照；推荐以整页与局部目检共同判断，过细反例用于检查断笔与细线损伤。", 80, 1580);
            g.drawString("所有汉字均为字体真实轮廓的局部栅格处理，未添加连接线。", 80, 1612);
        } finally {
            g.dispose();
        }
        return image;
    }

    private static List<R10GlyphStyle> stylesFor(String fontSlug) {
        return List.of(
                new R10GlyphStyle("original", "原样", 0.0, 0.0, 0.0, 0.70),
                new R10GlyphStyle("thin-only", "仅细化", 0.16, 0.0, 1.05, 0.70),
                new R10GlyphStyle("balance-only", "仅均衡", 0.0, 0.40, 1.05, 0.70),
                new R10GlyphStyle("combined-mild", "组合·轻", 0.08, 0.30, 1.05, 0.70),
                new R10GlyphStyle("combined-moderate", "组合·中", 0.18, 0.55, 0.95, 0.70),
                new R10GlyphStyle("over-thin", "过细反例", 0.36, 0.70, 0.80, 0.60));
    }

    private static List<Integer> measurementCharacters(Draft draft) {
        String prose = R9FontAudit.proseSpecimen(draft);
        var chars = new LinkedHashSet<Integer>();
        for (int i = 0; i < prose.length(); ) {
            int cp = prose.codePointAt(i);
            if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN) chars.add(cp);
            i += Character.charCount(cp);
        }
        for (int cp : "衡置振速度".codePoints().toArray()) chars.add(cp);
        return List.copyOf(chars);
    }

    private static List<String> summarizeCoverage(R9FontAudit.Coverage coverage) {
        return List.of("prose_total=" + coverage.total(), "prose_unique=" + coverage.unique(),
                "missing_occurrences=" + coverage.missingOccurrences(),
                "unique_missing=" + coverage.uniqueMissing(), "unresolved=" + coverage.unresolved(),
                "fallbacks=" + fallbackText(coverage), "missing=" + coverage.missingCodepoints());
    }

    private static String fallbackText(R9FontAudit.Coverage coverage) {
        var parts = new ArrayList<String>();
        coverage.fallbacks().forEach((family, count) -> parts.add(family + "=" + count));
        return String.join("; ", parts);
    }

    private static String topologyText(StyleMetrics metric) {
        return "baseComponents=" + metric.baselineComponents()
                + ",components=" + metric.components()
                + ",baseHoles=" + metric.baselineHoles()
                + ",holes=" + metric.holes()
                + ",splitComponents=" + metric.splitComponents()
                + ",outputSplitComponents=" + metric.outputSplitComponents()
                + ",newComponents=" + metric.newComponents()
                + ",lostComponents=" + metric.lostComponents()
                + ",mergedComponents=" + metric.mergedComponents()
                + ",holesClosed=" + metric.holesClosed()
                + ",holesOpened=" + metric.holesOpened()
                + ",newHoles=" + metric.newHoles()
                + ",clippedGlyphs=" + metric.clippedGlyphs()
                + ",outputNewComponents=" + metric.outputNewComponents()
                + ",outputLostComponents=" + metric.outputLostComponents()
                + ",outputMergedComponents=" + metric.outputMergedComponents()
                + ",outputHolesClosed=" + metric.outputHolesClosed()
                + ",outputHolesOpened=" + metric.outputHolesOpened()
                + ",outputNewHoles=" + metric.outputNewHoles();
    }

    private static String metricText(R10StrokeMetrics.WidthStats w) {
        return String.format(Locale.ROOT,
                "samples=%d,p05=%.3f,p25=%.3f,p50=%.3f,p75=%.3f,p95=%.3f,mean=%.3f,min=%.3f,max=%.3f,lt1px=%.2f%%,gt2px=%.2f%%",
                w.samples(), w.p05(), w.p25(), w.p50(), w.p75(), w.p95(), w.mean(), w.min(),
                w.max(), w.thinPercent(), w.thickPercent());
    }

    private static final String METRIC_HEADER =
            "font\tfamily\tstyle\tlabel\tthin_px\tbalance\ttarget_radius_px\tfloor_radius_px"
                    + "\tglyph_count\twidth_samples\twidth_p05_px\twidth_p25_px\twidth_p50_px"
                    + "\twidth_p75_px\twidth_p95_px\twidth_mean_px\twidth_min_px\twidth_max_px"
                    + "\twidth_lt_1px_pct\twidth_gt_2px_pct\tbase_components\tcomponents"
                    + "\tbase_holes\tholes\tnew_components\tlost_components\tmerged_components"
                    + "\tholes_closed\tholes_opened\tnew_holes\tclipped_glyphs\trender_ms"
                    + "\tout_new_components\tout_lost_components\tout_merged_components"
                    + "\tout_holes_closed\tout_holes_opened\tout_new_holes"
                    + "\tcompose_ms\tdiff_pixels\tprose_total\tprose_unique\tmissing_occurrences"
                    + "\tunique_missing\tunresolved\tfallbacks\tmissing_codepoints\tpng_sha256\tpdf_sha256\tsplit_components\tout_split_components";

    private static String metricRow(RegisteredFont font, StyleRender render, StyleMetrics m,
                                    R9FontAudit.Coverage coverage) {
        var w = m.widths();
        var style = render.style();
        return String.join("\t",
                font.spec().slug(), font.spec().family(), style.slug(), style.label(),
                number(style.thinPx()), number(style.balance()), number(style.targetRadiusPx()),
                number(style.floorRadiusPx()), Integer.toString(m.glyphCount()),
                Integer.toString(w.samples()), number(w.p05()), number(w.p25()), number(w.p50()),
                number(w.p75()), number(w.p95()), number(w.mean()), number(w.min()), number(w.max()),
                number(w.thinPercent()), number(w.thickPercent()),
                Integer.toString(m.baselineComponents()), Integer.toString(m.components()),
                Integer.toString(m.baselineHoles()), Integer.toString(m.holes()),
                Integer.toString(m.newComponents()), Integer.toString(m.lostComponents()),
                Integer.toString(m.mergedComponents()), Integer.toString(m.holesClosed()),
                Integer.toString(m.holesOpened()), Integer.toString(m.newHoles()),
                Integer.toString(m.clippedGlyphs()), millis(render.renderNanos()),
                Integer.toString(m.outputNewComponents()),
                Integer.toString(m.outputLostComponents()),
                Integer.toString(m.outputMergedComponents()),
                Integer.toString(m.outputHolesClosed()),
                Integer.toString(m.outputHolesOpened()),
                Integer.toString(m.outputNewHoles()),
                millis(render.composeNanos()), Long.toString(render.diffPixelsFromOriginal()),
                Integer.toString(coverage.total()), Integer.toString(coverage.unique()),
                Integer.toString(coverage.missingOccurrences()),
                Integer.toString(coverage.uniqueMissing()), Integer.toString(coverage.unresolved()),
                fallbackText(coverage), coverage.missingCodepoints(),
                render.page().pngSha256(), render.page().pdfSha256(),
                Integer.toString(m.splitComponents()), Integer.toString(m.outputSplitComponents()));
    }

    private static final String GLYPH_HEADER =
            "font\tfamily\tstyle\tglyph\tcodepoint\twidth_samples\twidth_p05_px\twidth_p25_px"
                    + "\twidth_p50_px\twidth_p75_px\twidth_p95_px\twidth_mean_px\twidth_min_px"
                    + "\twidth_max_px\tbase_components\tcomponents\tbase_holes\tholes"
                    + "\tnew_components\tlost_components\tmerged_components\tholes_closed"
                    + "\tholes_opened\tnew_holes\tclipped\tsplit_components\tout_split_components";

    private static String glyphRow(RegisteredFont font, R10GlyphStyle style, SampleGlyph sample,
                                   R10StrokeMetrics.Result result, R10StrokeMetrics.OutputTopology output) {
        var baseline = sample.baselineMetrics();
        var w = result.widths();
        return String.join("\t",
                font.spec().slug(), font.spec().family(), style.slug(), sample.character(),
                String.format(Locale.ROOT, "U+%04X", sample.codePoint()),
                Integer.toString(w.samples()), number(w.p05()), number(w.p25()), number(w.p50()),
                number(w.p75()), number(w.p95()), number(w.mean()), number(w.min()), number(w.max()),
                Integer.toString(baseline.components()), Integer.toString(result.components()),
                Integer.toString(baseline.holes()), Integer.toString(result.holes()),
                Integer.toString(result.newComponents()), Integer.toString(result.lostComponents()),
                Integer.toString(result.mergedComponents()), Integer.toString(result.holesClosed()),
                Integer.toString(result.holesOpened()), Integer.toString(result.newHoles()),
                Boolean.toString(result.clipped()), Integer.toString(result.splitComponents()),
                Integer.toString(output.splitComponents()));
    }

    private static void writeFontAudit(Path file, RegisteredFont yozai,
                                       List<RegisteredFont> fonts,
                                       Map<String, R9FontAudit.Coverage> coverage)
            throws IOException {
        var text = new StringBuilder();
        text.append("role\tslug\tlabel\tfamily\tfile\tbytes\tsha256\tversion\tos2_weight"
                + "\tjava_bold\tjava_italic\tsource\tlicense\tlicense_files"
                + "\tprose_total\tprose_unique\tmissing_occurrences\tunique_missing"
                + "\tunresolved\tfallbacks\tmissing_codepoints\n");
        appendFontAuditRow(text, yozai, null);
        for (var font : fonts) appendFontAuditRow(text, font, coverage.get(font.spec().slug()));
        writeText(file, text.toString());
    }

    private static void appendFontAuditRow(StringBuilder text, RegisteredFont font,
                                           R9FontAudit.Coverage coverage) {
        var s = font.spec();
        var i = font.info();
        text.append(s.role()).append('\t').append(s.slug()).append('\t').append(s.label())
                .append('\t').append(i.family()).append('\t').append(i.fileName()).append('\t')
                .append(i.bytes()).append('\t').append(i.sha256()).append('\t').append(s.version())
                .append('\t').append(i.os2Weight()).append('\t').append(i.javaBold()).append('\t')
                .append(i.javaItalic()).append('\t').append(s.source()).append('\t')
                .append(s.license()).append('\t').append(s.licenseFiles());
        if (coverage != null) {
            text.append('\t').append(coverage.total()).append('\t').append(coverage.unique())
                    .append('\t').append(coverage.missingOccurrences()).append('\t')
                    .append(coverage.uniqueMissing()).append('\t').append(coverage.unresolved())
                    .append('\t').append(fallbackText(coverage)).append('\t')
                    .append(coverage.missingCodepoints());
        } else {
            text.append("\t\t\t\t\t\t\t");
        }
        text.append('\n');
    }

    private static void writeSourceManifest(Path file, RegisteredFont yozai,
                                            List<RegisteredFont> fonts,
                                            Map<String, R9FontAudit.Coverage> coverage)
            throws IOException {
        var text = new StringBuilder();
        text.append("Round-ten lane C source and font manifest\n")
                .append("base_and_head: 3592803ba01a6a6017f8444ffbd23af460355d5d\n")
                .append("round10_state: RUNNING\n")
                .append("resource_policy: only approved existing caches; no downloads, installs, system font changes, personal writing or model calls\n")
                .append("font_input: provided explicitly via Test-Paper.ps1 -FontDir outside the repository\n")
                .append("baseline: round-nine R9Paper with ink disabled; round-nine original PNG bytes are recorded by SHA-256\n")
                .append("seed: ").append(SEED).append("\n")
                .append("layout_family: Yozai Light (fixed metrics; only Han glyph outlines from the selected display font are filtered)\n")
                .append("stroke_filter: 4x supersampled local mask, exact Euclidean distance transform, distance-ridge radius, signed-distance contour shift\n")
                .append("thinning: local radius reduction with minimum-radius guard\n")
                .append("balancing: local radius interpolation toward the configured target\n")
                .append("formula_policy: PaperFormula faces and boxes unchanged; formula pixels checked equal to the original style\n")
                .append("no_font_file_is_modified: true\n\n");
        for (var font : List.of(yozai)) appendManifestFont(text, font, null);
        for (var font : fonts) appendManifestFont(text, font, coverage.get(font.spec().slug()));
        writeText(file, text.toString());
    }

    private static void appendManifestFont(StringBuilder text, RegisteredFont font,
                                           R9FontAudit.Coverage coverage) {
        var s = font.spec();
        text.append("font=").append(s.slug()).append(" role=").append(s.role())
                .append(" family=").append(font.info().family())
                .append(" file=").append(font.info().fileName())
                .append(" version=").append(s.version())
                .append(" bytes=").append(font.info().bytes())
                .append(" sha256=").append(font.info().sha256())
                .append(" os2_weight=").append(font.info().os2Weight())
                .append(" license=").append(s.license())
                .append(" source=").append(s.source());
        if (coverage != null) {
            text.append(" prose=").append(coverage.total()).append('/').append(coverage.unique())
                    .append(" missing=").append(coverage.missingOccurrences())
                    .append(" fallback=").append(fallbackText(coverage))
                    .append(" unresolved=").append(coverage.unresolved());
        }
        text.append('\n');
    }

    private static PageOutput savePage(Path directory, String pngName, String pdfName,
                                       BufferedImage image) throws IOException {
        if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("Refusing to overwrite " + display(directory));
        }
        Files.createDirectories(directory);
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
        require(image.getWidth() == WIDTH && image.getHeight() == HEIGHT,
                "page dimensions " + display(directory));
        require(samePixels(image, document.images().getFirst()),
                "PDF readback pixels " + display(directory));
        return new PageOutput(directory, png, pdf, readback.resolve("01.png"), sha(png), sha(pdf));
    }

    private static String sha(Path file) throws IOException {
        return R9FontAudit.sha256(Files.readAllBytes(file));
    }

    private static void writeText(Path file, String text) throws IOException {
        Files.writeString(file, text, StandardCharsets.UTF_8);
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
        if (left.getWidth() != right.getWidth() || left.getHeight() != right.getHeight()) {
            throw new IllegalArgumentException("Image dimensions differ");
        }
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

    private static void requireFormulaRegions(BufferedImage base, BufferedImage candidate,
                                              List<R10Paper.Rect> regions, String name) {
        for (var rect : regions) {
            int x0 = Math.max(0, (int) Math.floor(rect.x()));
            int y0 = Math.max(0, (int) Math.floor(rect.y()));
            int x1 = Math.min(base.getWidth(), (int) Math.ceil(rect.x() + rect.width()));
            int y1 = Math.min(base.getHeight(), (int) Math.ceil(rect.y() + rect.height()));
            for (int y = y0; y < y1; y++) {
                for (int x = x0; x < x1; x++) {
                    if (base.getRGB(x, y) != candidate.getRGB(x, y)) {
                        throw new IllegalStateException("Formula region changed: " + name);
                    }
                }
            }
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException("Check failed: " + message);
    }

    private static String display(Path path) {
        Path absolute = path.toAbsolutePath().normalize();
        return (absolute.startsWith(REPO_ROOT) ? REPO_ROOT.relativize(absolute) : absolute)
                .toString().replace('\\', '/');
    }

    private static String number(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static String millis(long nanos) {
        return String.format(Locale.ROOT, "%.1f", nanos / 1_000_000.0);
    }

    private static final class DirectoryGuard {
        private DirectoryGuard() {
        }

        static void ensureFresh(Path directory) throws IOException {
            if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalStateException("Refusing to overwrite " + display(directory));
            }
            Files.createDirectories(directory);
        }
    }
}
