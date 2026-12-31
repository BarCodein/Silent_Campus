package org.quietcampus.desktop;

import org.quietcampus.desktop.WorkspaceStudy.Draft;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Round-eleven C: incremental parameter selection for the two existing
 * hard-pen candidates. The corrected dual-scale split detector and the glyph
 * filter are compiled read-only from round ten; this entry only supplies new
 * parameter sets and the final comparison packaging.
 */
public final class PaperR11 {
    static final long SEED = 81437L;
    static final int WIDTH = 1240;
    static final int HEIGHT = 1754;
    private static final Path REPO_ROOT = Path.of("").toAbsolutePath().normalize();
    private static final Path TARGET = REPO_ROOT.resolve("target-round11/C");
    private static final String YOZAI_FAMILY = "Yozai Light";
    private static final String YOZAI_SHA =
            "0EFC843308810C04EC394D8AF27D0871ADA3A9CC4860A226ABDE88A1BC67B3BD";
    private static final String LONGCANG_SHA =
            "E5BF2C3F24EF2327C6F136D8F73E2F9DFDF44896FDBEB35A9515F44777BB91BC";
    private static final String ZHIMANGXING_SHA =
            "644E0CAE9B40F0B10AB729A01BD32032E3973BAC22BE3DCCAE01BF6AE7FDE969";
    private static final Path ROUND10_RUN = REPO_ROOT.resolve("target-round10/C/runs/run-006");
    private static final String ROUND10_LONG_ORIGINAL_PNG =
            "6246C6BF9BB5B17A2371143534DBB0EF4E375EC57AA24BEDF5864F9A4E89981A";
    private static final String ROUND10_LONG_REFERENCE_PNG =
            "B97E133BC4D81DF4805F06DB8E15B58F8C5DC04AF7D4454002563ACDF5AFA71E";
    private static final String ROUND10_ZHI_ORIGINAL_PNG =
            "B7BDEC386BFC4A0E6A3C7FA9A1C945E44B380CBB546EFF68D07EEE6247E65C66";
    private static final String ROUND10_ZHI_REFERENCE_PNG =
            "1B6438FE03A1C296F6BC68E4FBEB5041A7EA3588DFE6C88CF45D9D821F1529E7";
    private static final int FOCUS_ZHI = 0x7F6E;
    private static final int FOCUS_DONG = 0x52A8;
    private static final int STANDARD_X = 40;
    private static final int STANDARD_Y = 40;
    private static final int STANDARD_WIDTH = 1110;
    private static final double STANDARD_SCALE = 0.4;
    private static final int DETAIL_X = 86;
    private static final int DETAIL_Y = 300;
    private static final int DETAIL_WIDTH = 1008;
    private static final double DETAIL_SCALE = 1.0;
    private static final R10GlyphStyle R11_LONG =
            new R10GlyphStyle("lc-r", "LC-R", 0.08, 0.20, 1.02, 0.88);
    private static final R10GlyphStyle R11_ZHI =
            new R10GlyphStyle("zm-ae", "ZM-AE", 0.14, 0.05, 1.05, 0.86);

    private PaperR11() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 3 && args[0].equals("sweep")) {
            sweep(Path.of(args[1]).toAbsolutePath().normalize(),
                    Path.of(args[2]).toAbsolutePath().normalize());
            return;
        }
        if (args.length == 3 && args[0].equals("render")) {
            render(Path.of(args[1]).toAbsolutePath().normalize(),
                    Path.of(args[2]).toAbsolutePath().normalize());
            return;
        }
        throw new IllegalArgumentException("Usage: PaperR11 <sweep|render> <fresh-run-dir> <font-dir>");
    }

    private record Font(String slug, String fileName, String family, String sha256) {
    }

    private record Glyph(int codePoint, String character, PaperFormula.Box box,
                         R10GlyphFilter.Raster base) {
    }

    private record PageOut(Path directory, Path png, Path pdf, Path readback,
                           String pngSha256, String pdfSha256) {
    }

    private record FontCase(Font font, R10GlyphStyle style, String referenceStyle,
                            String referenceLabel, String originalPng, String referencePng) {
    }

    private static final Font YOZAI = new Font("yozai-light", "Yozai-Light.ttf",
            "Yozai Light", YOZAI_SHA);
    private static final Font LONGCANG = new Font("long-cang", "LongCang-Regular.ttf",
            "Long Cang", LONGCANG_SHA);
    private static final Font ZHIMANGXING = new Font("zhi-mang-xing", "ZhiMangXing-Regular.ttf",
            "Zhi Mang Xing", ZHIMANGXING_SHA);

    private static final List<FontCase> FINAL_CASES = List.of(
            new FontCase(LONGCANG, R11_LONG, "combined-mild", "上轮代表·组合轻",
                    ROUND10_LONG_ORIGINAL_PNG, ROUND10_LONG_REFERENCE_PNG),
            new FontCase(ZHIMANGXING, R11_ZHI, "combined-moderate", "上轮代表·组合中（风险对照）",
                    ROUND10_ZHI_ORIGINAL_PNG, ROUND10_ZHI_REFERENCE_PNG));

    private static final List<R10GlyphStyle> LONG_STYLES = List.of(
            original(),
            new R10GlyphStyle("r10-mild", "上轮代表·轻", 0.08, 0.30, 1.05, 0.70),
            R11_LONG);

    private static final List<R10GlyphStyle> ZHI_STYLES = List.of(
            original(),
            new R10GlyphStyle("r10-thin", "上轮·仅细化", 0.16, 0.00, 1.05, 0.70),
            new R10GlyphStyle("r10-mild", "上轮·轻", 0.08, 0.30, 1.05, 0.70),
            new R10GlyphStyle("r10-moderate", "上轮代表·中", 0.18, 0.55, 0.95, 0.70),
            R11_ZHI,
            new R10GlyphStyle("zm-ah", "ZM-AH", 0.14, 0.05, 1.05, 0.88),
            new R10GlyphStyle("zm-ai", "ZM-AI", 0.16, 0.05, 1.05, 0.88),
            new R10GlyphStyle("zm-aj", "ZM-AJ", 0.18, 0.05, 1.05, 0.88),
            new R10GlyphStyle("zm-ak", "ZM-AK", 0.20, 0.05, 1.05, 0.88),
            new R10GlyphStyle("zm-al", "ZM-AL", 0.16, 0.03, 1.05, 0.88),
            new R10GlyphStyle("zm-am", "ZM-AM", 0.18, 0.03, 1.05, 0.88),
            new R10GlyphStyle("zm-an", "ZM-AN", 0.18, 0.05, 1.05, 0.90),
            new R10GlyphStyle("zm-ao", "ZM-AO", 0.20, 0.03, 1.05, 0.90),
            new R10GlyphStyle("zm-ap", "ZM-AP", 0.16, 0.08, 1.05, 0.88),
            new R10GlyphStyle("zm-aq", "ZM-AQ", 0.18, 0.08, 1.05, 0.88));

    private static R10GlyphStyle original() {
        return new R10GlyphStyle("original", "原样", 0.0, 0.0, 0.0, 0.70);
    }

    private static void sweep(Path run, Path fontDir) throws Exception {
        require(Files.isDirectory(run), "prepared run directory");
        require(!Files.exists(run.resolve("sweep.tsv")), "fresh sweep output");
        registerFonts(fontDir);
        var draft = R9Sample.physics();
        var rows = new StringBuilder();
        rows.append(SWEEP_HEADER).append('\n');
        for (var item : List.of(new Font[] { LONGCANG, ZHIMANGXING })) {
            var font = item;
            var glyphs = measurementGlyphs(font);
            for (var style : font.slug().equals("long-cang") ? LONG_STYLES : ZHI_STYLES) {
                long started = System.nanoTime();
                var row = measure(font, glyphs, style);
                long elapsed = System.nanoTime() - started;
                rows.append(row).append('\t').append(millis(elapsed)).append('\n');
                System.out.println("R11_SWEEP font=" + font.slug() + " style=" + style.slug()
                        + " " + shortStats(row));
            }
        }
        Files.writeString(run.resolve("sweep.tsv"), rows.toString(), StandardCharsets.UTF_8);
        Files.writeString(run.resolve("sweep-summary.txt"),
                "round: 11\nlane: C\nseed: " + SEED
                        + "\nmeasurement: canonical unjittered Han glyphs at 38px; alpha>=128\n"
                        + "scales: corrected split_components (4x) and out_split_components (38px)\n"
                        + "sources: round-ten R10GlyphFilter/R10StrokeMetrics/R10TextFonts/R10Paper/R10GlyphStyle compiled read-only\n"
                        + "glyph_count: " + measurementGlyphs(LONGCANG).size() + "\n"
                        + "focus_glyphs: 置 U+7F6E; 动 U+52A8\n",
                StandardCharsets.UTF_8);
        System.out.println("R11_SWEEP_OK run=" + run.toString().replace('\\', '/'));
    }

    private static List<Glyph> measurementGlyphs(Font font) throws IOException {
        String prose = R9FontAudit.proseSpecimen(R9Sample.physics());
        var points = new LinkedHashSet<Integer>();
        for (int i = 0; i < prose.length(); ) {
            int cp = prose.codePointAt(i);
            if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN) points.add(cp);
            i += Character.charCount(cp);
        }
        for (int cp : "衡置振速度".codePoints().toArray()) points.add(cp);
        var fonts = new R10TextFonts(true, YOZAI_FAMILY, font.family(), original());
        var glyphs = new ArrayList<Glyph>();
        for (int cp : points) {
            var box = fonts.rawGlyphBox(cp, 38.0);
            glyphs.add(new Glyph(cp, new String(Character.toChars(cp)), box,
                    R10GlyphFilter.rasterize(box, 38.0, original())));
        }
        require(glyphs.size() == 112, "112 measurement glyphs for " + font.slug());
        return List.copyOf(glyphs);
    }

    private static String measure(Font font, List<Glyph> glyphs, R10GlyphStyle style) {
        return measure(font, glyphs, style, null);
    }

    private static String measure(Font font, List<Glyph> glyphs, R10GlyphStyle style,
                                  List<String> glyphRows) {
        var widths = new ArrayList<Double>();
        int baseComponents = 0;
        int components = 0;
        int baseHoles = 0;
        int holes = 0;
        int newComponents = 0;
        int lostComponents = 0;
        int mergedComponents = 0;
        int splitComponents = 0;
        int holesClosed = 0;
        int holesOpened = 0;
        int newHoles = 0;
        int clipped = 0;
        int outNew = 0;
        int outLost = 0;
        int outMerged = 0;
        int outSplit = 0;
        int outClosed = 0;
        int outOpened = 0;
        int outNewHoles = 0;
        int splitZ = 0;
        int outSplitZ = 0;
        int splitDong = 0;
        int outSplitDong = 0;
        var splitGlyphs = new StringBuilder();
        var outSplitGlyphs = new StringBuilder();
        for (var glyph : glyphs) {
            var raster = style.enabled() ? R10GlyphFilter.rasterize(glyph.box(), 38.0, style)
                    : glyph.base();
            var high = R10StrokeMetrics.measure(raster, glyph.base());
            var low = R10StrokeMetrics.measureOutput(raster, glyph.base());
            var baseMeasure = R10StrokeMetrics.measure(glyph.base(), null);
            if (glyphRows != null) {
                glyphRows.add(glyphRow(font, style, glyph, high, low, baseMeasure));
            }
            for (double value : high.widthSamples()) widths.add(value);
            baseComponents += baseMeasure.components();
            components += high.components();
            baseHoles += baseMeasure.holes();
            holes += high.holes();
            newComponents += high.newComponents();
            lostComponents += high.lostComponents();
            mergedComponents += high.mergedComponents();
            splitComponents += high.splitComponents();
            holesClosed += high.holesClosed();
            holesOpened += high.holesOpened();
            newHoles += high.newHoles();
            if (high.clipped()) clipped++;
            outNew += low.newComponents();
            outLost += low.lostComponents();
            outMerged += low.mergedComponents();
            outSplit += low.splitComponents();
            outClosed += low.holesClosed();
            outOpened += low.holesOpened();
            outNewHoles += low.newHoles();
            if (high.splitComponents() > 0) splitGlyphs.append(glyph.character());
            if (low.splitComponents() > 0) outSplitGlyphs.append(glyph.character());
            if (glyph.codePoint() == FOCUS_ZHI) {
                splitZ = high.splitComponents();
                outSplitZ = low.splitComponents();
            }
            if (glyph.codePoint() == FOCUS_DONG) {
                splitDong = high.splitComponents();
                outSplitDong = low.splitComponents();
            }
        }
        double[] values = widths.stream().mapToDouble(Double::doubleValue).toArray();
        Arrays.sort(values);
        var w = R10StrokeMetrics.WidthStats.of(values);
        return String.join("\t",
                font.slug(), style.slug(), style.label(), n(style.thinPx()), n(style.balance()),
                n(style.targetRadiusPx()), n(style.floorRadiusPx()), Integer.toString(glyphs.size()),
                n(w.p05()), n(w.p25()), n(w.p50()), n(w.p75()), n(w.p95()), n(w.mean()),
                n(w.p95() - w.p05()), n(w.thinPercent()), n(w.thickPercent()),
                Integer.toString(baseComponents), Integer.toString(components),
                Integer.toString(newComponents), Integer.toString(lostComponents),
                Integer.toString(mergedComponents), Integer.toString(splitComponents),
                Integer.toString(holesClosed), Integer.toString(holesOpened),
                Integer.toString(newHoles), Integer.toString(clipped),
                Integer.toString(outNew), Integer.toString(outLost), Integer.toString(outMerged),
                Integer.toString(outSplit), Integer.toString(outClosed), Integer.toString(outOpened),
                Integer.toString(outNewHoles), Integer.toString(splitZ), Integer.toString(outSplitZ),
                Integer.toString(splitDong), Integer.toString(outSplitDong),
                splitGlyphs.toString(), outSplitGlyphs.toString());
    }

    private static String glyphRow(Font font, R10GlyphStyle style, Glyph glyph,
                                   R10StrokeMetrics.Result high, R10StrokeMetrics.OutputTopology low,
                                   R10StrokeMetrics.Result base) {
        var w = high.widths();
        return String.join("\t",
                font.slug(), font.family(), style.slug(), glyph.character(),
                String.format(Locale.ROOT, "U+%04X", glyph.codePoint()),
                Integer.toString(high.widthSamples().length),
                n(w.p05()), n(w.p25()), n(w.p50()), n(w.p75()), n(w.p95()), n(w.mean()),
                n(w.min()), n(w.max()),
                Integer.toString(base.components()), Integer.toString(high.components()),
                Integer.toString(base.holes()), Integer.toString(high.holes()),
                Integer.toString(high.newComponents()), Integer.toString(high.lostComponents()),
                Integer.toString(high.mergedComponents()), Integer.toString(high.holesClosed()),
                Integer.toString(high.holesOpened()), Integer.toString(high.newHoles()),
                Boolean.toString(high.clipped()), Integer.toString(high.splitComponents()),
                Integer.toString(low.splitComponents()), Integer.toString(low.newComponents()),
                Integer.toString(low.lostComponents()), Integer.toString(low.mergedComponents()),
                Integer.toString(low.holesClosed()), Integer.toString(low.holesOpened()),
                Integer.toString(low.newHoles()));
    }

    private static final String GLYPH_HEADER =
            "font\tfamily\tstyle\tglyph\tcodepoint\twidth_samples\twidth_p05_px\twidth_p25_px"
                    + "\twidth_p50_px\twidth_p75_px\twidth_p95_px\twidth_mean_px\twidth_min_px"
                    + "\twidth_max_px\tbase_components\tcomponents\tbase_holes\tholes"
                    + "\tnew_components\tlost_components\tmerged_components\tholes_closed"
                    + "\tholes_opened\tnew_holes\tclipped\tsplit_components\tout_split_components"
                    + "\tout_new_components\tout_lost_components\tout_merged_components"
                    + "\tout_holes_closed\tout_holes_opened\tout_new_holes";

    private static void render(Path run, Path fontDir) throws Exception {
        require(Files.isDirectory(run), "prepared run directory");
        require(run.startsWith(TARGET) && !run.equals(TARGET),
                "run must stay below target-round11/C");
        for (String existing : List.of("fonts", "comparisons", "candidate-metrics.tsv",
                "candidate-glyph-metrics.tsv", "summary.txt")) {
            require(!Files.exists(run.resolve(existing)), "fresh render output: " + existing);
        }
        registerFonts(fontDir);
        Files.createDirectories(run.resolve("fonts"));
        Files.createDirectories(run.resolve("comparisons"));
        Files.createDirectories(run.resolve("audit"));

        var draft = R9Sample.physics();
        var metricRows = new ArrayList<String>();
        metricRows.add(SWEEP_HEADER);
        var glyphRows = new ArrayList<String>();
        glyphRows.add(GLYPH_HEADER);
        var summary = new StringBuilder();
        summary.append("round: 11\nlane: C\nseed: ").append(SEED)
                .append("\npage_px: 1240x1754\n")
                .append("source_of_measurement: R10GlyphFilter/R10StrokeMetrics/R10TextFonts/R10Paper/R10GlyphStyle (current corrected round-ten sources, read-only)\n")
                .append("measurement_set: 112 unique Han glyphs from the fixed synthesised physics draft, canonical 38px, alpha>=128\n")
                .append("scales: 4x construction mask and final 38px area-downsampled output mask; split columns come from the corrected original-component detector\n")
                .append("reference_evidence: target-round10/C/runs/run-006/ (same manuscript; original and round-ten representative)\n")
                .append("generated_images_follow_the_reference_evidence_not_copied: true\n\n");
        var references = new StringBuilder();
        references.append("Round-eleven references to sealed round-ten evidence\n")
                .append("round10_run: target-round10/C/runs/run-006\n")
                .append("base_and_head: eed85ca3cc53eeb429797cef6c29ef9f72452a60\n")
                .append("round-ten corrected detector is compiled read-only; no source or old output was edited\n\n");

        for (var job : FINAL_CASES) {
            var font = job.font();
            var oldRoot = ROUND10_RUN.resolve("fonts").resolve(font.slug());
            var oldOriginalDir = oldRoot.resolve("original");
            var oldReferenceDir = oldRoot.resolve(job.referenceStyle());
            var oldOriginalPage = oldOriginalDir.resolve("physics.png");
            var oldReferencePage = oldReferenceDir.resolve("physics.png");
            var oldOriginalCrop = oldOriginalDir.resolve("crop-3x4.png");
            var oldReferenceCrop = oldReferenceDir.resolve("crop-3x4.png");
            var oldOriginalDetail = oldOriginalDir.resolve("detail-1to1-3x4.png");
            var oldReferenceDetail = oldReferenceDir.resolve("detail-1to1-3x4.png");
            for (var file : List.of(oldOriginalPage, oldReferencePage, oldOriginalCrop,
                    oldReferenceCrop, oldOriginalDetail, oldReferenceDetail)) {
                require(Files.isRegularFile(file), "round-ten reference file " + file);
            }
            var oldOriginalPageSha = sha(oldOriginalPage);
            var oldReferencePageSha = sha(oldReferencePage);
            require(oldOriginalPageSha.equals(job.originalPng()),
                    "round-ten original PNG hash " + font.slug());
            require(oldReferencePageSha.equals(job.referencePng()),
                    "round-ten representative PNG hash " + font.slug());
            var oldOriginalImage = R9Images.read(oldOriginalPage);
            var oldReferenceImage = R9Images.read(oldReferencePage);
            var oldOriginalCropImage = R9Images.read(oldOriginalCrop);
            var oldReferenceCropImage = R9Images.read(oldReferenceCrop);
            var oldOriginalDetailImage = R9Images.read(oldOriginalDetail);
            var oldReferenceDetailImage = R9Images.read(oldReferenceDetail);
            require(size(oldOriginalImage, WIDTH, HEIGHT), "round-ten original page dimensions");
            require(size(oldReferenceImage, WIDTH, HEIGHT), "round-ten reference page dimensions");
            require(size(oldOriginalCropImage, 444, 592), "round-ten original 3:4 dimensions");
            require(size(oldReferenceCropImage, 444, 592), "round-ten reference 3:4 dimensions");
            require(size(oldOriginalDetailImage, 1008, 1344), "round-ten original detail dimensions");
            require(size(oldReferenceDetailImage, 1008, 1344), "round-ten reference detail dimensions");

            var style = R7Style.wholeLine(SEED);
            var basePaper = R10Paper.compose(draft, style, YOZAI_FAMILY, font.family(), original());
            require(basePaper.count() == 1 && basePaper.lineInfo(0).size() == 17
                    && basePaper.formulaRegions(0).size() == 14, "fixed original layout");
            var baseLines = basePaper.lineInfo(0);
            var baseRegions = basePaper.formulaRegions(0);
            var baseImage = basePaper.render(0);
            require(samePixels(baseImage, oldOriginalImage),
                    "current original must equal round-ten original page " + font.slug());

            long composeStart = System.nanoTime();
            var candidatePaper = R10Paper.compose(draft, style, YOZAI_FAMILY, font.family(),
                    job.style());
            long composeEnd = System.nanoTime();
            require(candidatePaper.count() == 1, "candidate page count " + font.slug());
            require(candidatePaper.lineInfo(0).equals(baseLines),
                    "candidate line geometry " + font.slug());
            require(candidatePaper.formulaRegions(0).equals(baseRegions),
                    "candidate formula geometry " + font.slug());
            var candidateImage = candidatePaper.render(0);
            long renderEnd = System.nanoTime();
            require(!samePixels(baseImage, candidateImage), "candidate changes page pixels");
            requireFormulaRegions(baseImage, candidateImage, baseRegions, font.slug());

            var repeatPaper = R10Paper.compose(draft, style, YOZAI_FAMILY, font.family(),
                    job.style());
            var repeatImage = repeatPaper.render(0);
            require(samePixels(candidateImage, repeatImage), "same-process fixed-seed repeat");

            var outputDirectory = run.resolve("fonts").resolve(font.slug());
            var page = savePage(outputDirectory, candidateImage);
            var candidateCrop = R9Images.crop3x4(candidateImage, STANDARD_X, STANDARD_Y,
                    STANDARD_WIDTH, STANDARD_SCALE);
            var candidateDetail = R9Images.crop3x4(candidateImage, DETAIL_X, DETAIL_Y,
                    DETAIL_WIDTH, DETAIL_SCALE);
            R9Images.writePng(candidateCrop, outputDirectory.resolve("crop-3x4.png"));
            R9Images.writePng(candidateDetail, outputDirectory.resolve("detail-1to1-3x4.png"));

            var glyphs = measurementGlyphs(font);
            var singleGlyphRows = new ArrayList<String>();
            long measureStart = System.nanoTime();
            var metricRow = measure(font, glyphs, job.style(), singleGlyphRows);
            long measureEnd = System.nanoTime();
            var rowWithTime = metricRow + "\t" + millis(measureEnd - measureStart);
            metricRows.add(rowWithTime);
            glyphRows.addAll(singleGlyphRows);

            require(cell(metricRow, 19).equals("0") && cell(metricRow, 20).equals("0")
                            && cell(metricRow, 21).equals("0") && cell(metricRow, 22).equals("0")
                            && cell(metricRow, 23).equals("0") && cell(metricRow, 26).equals("0"),
                    "selected candidate 4x new/lost/merged/split/closed/clipped zero");
            require(cell(metricRow, 27).equals("0") && cell(metricRow, 28).equals("0")
                            && cell(metricRow, 34).equals("0") && cell(metricRow, 35).equals("0")
                            && cell(metricRow, 36).equals("0") && cell(metricRow, 37).equals("0"),
                    "selected candidate 38px new/lost/focus splits zero");

            var cropPanels = List.of(
                    new R9Images.Panel("上轮原样", oldOriginalCropImage),
                    new R9Images.Panel(job.referenceLabel(), oldReferenceCropImage),
                    new R9Images.Panel("本轮候选 " + job.style().label(), candidateCrop));
            R9Images.writePng(R9Images.contactSheet(
                            "Round 11 C · " + font.slug() + " · same 3:4", cropPanels, 3),
                    run.resolve("comparisons").resolve(font.slug() + "-3x4.png"));
            var pagePanels = List.of(
                    new R9Images.Panel("上轮原样", R9Images.crop(oldOriginalImage, 0, 0,
                            WIDTH, HEIGHT, 0.24, 0.24)),
                    new R9Images.Panel(job.referenceLabel(), R9Images.crop(oldReferenceImage, 0, 0,
                            WIDTH, HEIGHT, 0.24, 0.24)),
                    new R9Images.Panel("本轮候选 " + job.style().label(),
                            R9Images.crop(candidateImage, 0, 0, WIDTH, HEIGHT, 0.24, 0.24)));
            R9Images.writePng(R9Images.contactSheet(
                            "Round 11 C · " + font.slug() + " · full pages", pagePanels, 3),
                    run.resolve("comparisons").resolve(font.slug() + "-fullpages.png"));

            var fontSummary = new StringBuilder();
            fontSummary.append("font: ").append(font.family()).append('\n')
                    .append("font_file: ").append(font.fileName()).append('\n')
                    .append("font_sha256: ").append(font.sha256()).append('\n')
                    .append("candidate_style: ").append(job.style().label()).append('\n')
                    .append("candidate_slug: ").append(job.style().slug()).append('\n')
                    .append("parameters_38px: ").append(job.style().parameters()).append('\n')
                    .append("seed: ").append(SEED).append('\n')
                    .append("page_px: 1240x1754\n")
                    .append("round10_reference_style: ").append(job.referenceStyle()).append('\n')
                    .append("round10_reference_label: ").append(job.referenceLabel()).append('\n')
                    .append("round10_original_page_sha256: ").append(oldOriginalPageSha).append('\n')
                    .append("round10_reference_page_sha256: ").append(oldReferencePageSha).append('\n')
                    .append("current_original_pixel_equal_to_round10: true\n")
                    .append("same_process_fixed_seed_repeat_pixels_equal: true\n")
                    .append("line_geometry_equal_to_original: true\n")
                    .append("formula_geometry_equal_to_original: true\n")
                    .append("formula_pixels_equal_to_original: true\n")
                    .append("pdf_readback_pixels_equal: true\n")
                    .append("compose_ms: ").append(millis(composeEnd - composeStart)).append('\n')
                    .append("render_ms: ").append(millis(renderEnd - composeEnd)).append('\n')
                    .append("measure_ms: ").append(millis(measureEnd - measureStart)).append('\n')
                    .append("png_sha256: ").append(page.pngSha256()).append('\n')
                    .append("pdf_sha256: ").append(page.pdfSha256()).append('\n')
                    .append("width_p05_px: ").append(cell(metricRow, 8)).append('\n')
                    .append("width_p25_px: ").append(cell(metricRow, 9)).append('\n')
                    .append("width_p50_px: ").append(cell(metricRow, 10)).append('\n')
                    .append("width_p75_px: ").append(cell(metricRow, 11)).append('\n')
                    .append("width_p95_px: ").append(cell(metricRow, 12)).append('\n')
                    .append("width_mean_px: ").append(cell(metricRow, 13)).append('\n')
                    .append("width_lt_1px_pct: ").append(cell(metricRow, 15)).append('\n')
                    .append("width_gt_2px_pct: ").append(cell(metricRow, 16)).append('\n')
                    .append("split_components_4x: ").append(cell(metricRow, 22)).append('\n')
                    .append("out_split_components_38px: ").append(cell(metricRow, 30)).append('\n')
                    .append("focus_U7F6E_split_4x: ").append(cell(metricRow, 34)).append('\n')
                    .append("focus_U7F6E_out_split: ").append(cell(metricRow, 35)).append('\n')
                    .append("focus_U52A8_split_4x: ").append(cell(metricRow, 36)).append('\n')
                    .append("focus_U52A8_out_split: ").append(cell(metricRow, 37)).append('\n')
                    .append("out_split_glyphs: ").append(cell(metricRow, 39)).append('\n')
                    .append("out_holes_closed_38px: ").append(cell(metricRow, 31)).append('\n')
                    .append("metrics_row: ").append(metricRow).append('\n');
            writeText(outputDirectory.resolve("summary.txt"), fontSummary.toString());

            summary.append("font[").append(font.slug()).append("]: family=")
                    .append(font.family()).append(" candidate=").append(job.style().slug())
                    .append(" parameters=").append(job.style().parameters())
                    .append(" compose_ms=").append(millis(composeEnd - composeStart))
                    .append(" render_ms=").append(millis(renderEnd - composeEnd))
                    .append(" measure_ms=").append(millis(measureEnd - measureStart))
                    .append(" p50=").append(cell(metricRow, 10))
                    .append(" p95=").append(cell(metricRow, 12))
                    .append(" mean=").append(cell(metricRow, 13))
                    .append(" split4=").append(cell(metricRow, 22))
                    .append(" outSplit=").append(cell(metricRow, 30))
                    .append(" focusZ=").append(cell(metricRow, 34)).append('/')
                    .append(cell(metricRow, 35))
                    .append(" focusDong=").append(cell(metricRow, 36)).append('/')
                    .append(cell(metricRow, 37))
                    .append(" png=").append(display(page.png()))
                    .append(" pdf=").append(display(page.pdf())).append('\n');

            references.append("font=").append(font.slug()).append('\n')
                    .append("original_style=original png=target-round10/C/runs/run-006/fonts/")
                    .append(font.slug()).append("/original/physics.png sha256=")
                    .append(oldOriginalPageSha).append('\n')
                    .append("reference_style=").append(job.referenceStyle())
                    .append(" png=target-round10/C/runs/run-006/fonts/").append(font.slug())
                    .append('/').append(job.referenceStyle()).append("/physics.png sha256=")
                    .append(oldReferencePageSha).append('\n');
            System.out.println("R11_FONT_OK font=" + font.slug() + " style="
                    + job.style().slug() + " renderMs=" + millis(renderEnd - composeEnd)
                    + " png=" + page.pngSha256() + " split4=" + cell(metricRow, 22)
                    + " outSplit=" + cell(metricRow, 30) + " focusZ="
                    + cell(metricRow, 34) + "/" + cell(metricRow, 35));
        }
        writeText(run.resolve("candidate-metrics.tsv"), String.join("\n", metricRows) + "\n");
        writeText(run.resolve("candidate-glyph-metrics.tsv"), String.join("\n", glyphRows) + "\n");
        writeText(run.resolve("summary.txt"), summary.toString());
        writeText(run.resolve("audit").resolve("reference-sha256.txt"), references.toString());
        System.out.println("R11_RENDER_OK run=" + display(run) + " fonts=2");
    }

    private static PageOut savePage(Path directory, BufferedImage image) throws IOException {
        require(!Files.exists(directory), "fresh candidate font directory " + directory);
        Files.createDirectories(directory);
        var png = directory.resolve("physics.png");
        var pdf = directory.resolve("document.pdf");
        R9Images.writePng(image, png);
        try (var out = Files.newOutputStream(pdf, StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE)) {
            R9Pdf.write(List.of(image), out);
        }
        var readback = directory.resolve("readback");
        var document = PaperPdfReadback.read(pdf, readback);
        require(document.pages() == 1, "candidate PDF is one page " + directory);
        require(size(image, WIDTH, HEIGHT), "candidate page dimensions");
        require(samePixels(image, document.images().getFirst()), "candidate PDF readback");
        return new PageOut(directory, png, pdf, readback.resolve("01.png"), sha(png), sha(pdf));
    }

    private static void requireFormulaRegions(BufferedImage base, BufferedImage candidate,
                                              List<R10Paper.Rect> regions, String name) {
        for (var rect : regions) {
            int x0 = Math.max(0, (int) Math.floor(rect.x()));
            int y0 = Math.max(0, (int) Math.floor(rect.y()));
            int x1 = Math.min(WIDTH, (int) Math.ceil(rect.x() + rect.width()));
            int y1 = Math.min(HEIGHT, (int) Math.ceil(rect.y() + rect.height()));
            for (int y = y0; y < y1; y++) {
                for (int x = x0; x < x1; x++) {
                    if (base.getRGB(x, y) != candidate.getRGB(x, y)) {
                        throw new IllegalStateException("Formula region changed: " + name);
                    }
                }
            }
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

    private static boolean size(BufferedImage image, int width, int height) {
        return image.getWidth() == width && image.getHeight() == height;
    }

    private static String sha(Path file) throws IOException {
        return R9FontAudit.sha256(Files.readAllBytes(file));
    }

    private static String cell(String row, int index) {
        return row.split("\t", -1)[index];
    }

    private static String display(Path path) {
        return REPO_ROOT.relativize(path.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    private static void writeText(Path file, String text) throws IOException {
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private static final String SWEEP_HEADER =
            "font\tstyle\tlabel\tthin_px\tbalance\ttarget_radius_px\tfloor_radius_px\tglyphs"
                    + "\twidth_p05_px\twidth_p25_px\twidth_p50_px\twidth_p75_px\twidth_p95_px"
                    + "\twidth_mean_px\twidth_p95_minus_p05_px\twidth_lt_1px_pct\twidth_gt_2px_pct"
                    + "\tbase_components\tcomponents\tnew_components\tlost_components"
                    + "\tmerged_components\tsplit_components\tholes_closed\tholes_opened\tnew_holes"
                    + "\tclipped_glyphs\tout_new_components\tout_lost_components"
                    + "\tout_merged_components\tout_split_components\tout_holes_closed"
                    + "\tout_holes_opened\tout_new_holes\tfocus_7F6E_split_4x"
                    + "\tfocus_7F6E_out_split\tfocus_52A8_split_4x\tfocus_52A8_out_split"
                    + "\tsplit_glyphs_4x\tout_split_glyphs\tmeasure_ms";

    private static String shortStats(String row) {
        String[] cells = row.split("\t", -1);
        return "p50=" + cells[10] + " mean=" + cells[13] + " p95=" + cells[12]
                + " split4=" + cells[22] + " split38=" + cells[30]
                + " 置=" + cells[34] + "/" + cells[35] + " 动=" + cells[36] + "/" + cells[37]
                + " splitGlyphs=[" + cells[38] + "] out=[" + cells[39] + "]";
    }

    private static void registerFonts(Path dir) throws IOException {
        for (var font : List.of(YOZAI, LONGCANG, ZHIMANGXING)) {
            if (!Files.isDirectory(dir)) throw new IOException("Font directory is missing");
            Path file = dir.resolve(font.fileName());
            if (!Files.isRegularFile(file)) {
                throw new IOException("Missing approved font " + font.fileName()
                        + "; no download or substitution is attempted");
            }
            var info = R9FontAudit.inspect(file);
            require(info.sha256().equals(font.sha256()), "approved SHA-256 for " + font.fileName());
            require(info.family().equals(font.family()), "font family for " + font.fileName());
            require(!info.javaBold() && !info.javaItalic(), "no faux bold/italic " + font.fileName());
            R9FontAudit.register(info.path());
            require(R9FontAudit.available(font.family()), "registered " + font.family());
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException("Check failed: " + message);
    }

    private static String n(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static String millis(long nanos) {
        return String.format(Locale.ROOT, "%.1f", nanos / 1_000_000.0);
    }
}
