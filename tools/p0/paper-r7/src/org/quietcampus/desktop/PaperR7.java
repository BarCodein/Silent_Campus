package org.quietcampus.desktop;

import org.quietcampus.desktop.WorkspaceStudy.Draft;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryType;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Round-seven D experiment. All output is synthetic and local.
 */
public final class PaperR7 {
    private static final long SEED = 20261231L;
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-12-31T00:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private static volatile long renderSink;
    private static int checks;

    private record R7Case(String slug, String label, Draft draft, R7Style style,
                          String primaryFamily, boolean official, boolean fontCase) {}
    private interface Rendered {
        int pages();
        BufferedImage render(int page);
    }
    private record OfficialDoc(StudyPaper paper) implements Rendered {
        public int pages() { return paper.count(); }
        public BufferedImage render(int page) { return paper.render(page); }
    }
    private record VariantDoc(R7Paper paper) implements Rendered {
        public int pages() { return paper.count(); }
        public BufferedImage render(int page) { return paper.render(page); }
    }
    private record Export(Path pngDirectory, Path pdfDirectory, List<Path> pngFiles, Path pdfFile) {}
    private record CaseResult(R7Case item, Export export, int pages) {}
    private record Region(int page, int x, int y, int width, int height) {}
    private record Fault(String sample, String official, String candidate) {}

    private PaperR7() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Expected run|repro and an output root");
        Path root = Path.of(args[1]).toAbsolutePath().normalize();
        if (args[0].equals("run")) {
            if (!root.endsWith(Path.of("target-round7", "D"))) {
                throw new IllegalArgumentException("Output must stay in target-round7/D");
            }
            run(root);
        } else if (args[0].equals("repro")) {
            if (!insideRound7D(root)) throw new IllegalArgumentException("Output must stay in target-round7/D");
            runRepro(root);
        } else throw new IllegalArgumentException("Unknown mode: " + args[0]);
    }

    private static void run(Path root) throws Exception {
        long started = System.nanoTime();
        Files.createDirectories(root.resolve("runs"));
        Path runDir = reserveRun(root.resolve("runs"));
        Path samples = runDir.resolve("samples");
        Path metrics = runDir.resolve("metrics");
        Path fontOutput = runDir.resolve("fonts");
        Files.createDirectories(samples);
        Files.createDirectories(metrics);
        Files.createDirectories(fontOutput);
        Draft note = R7Sample.note();
        R7Style baseStyle = R7Style.original(SEED);
        var audit = R7FontAudit.inspect(R7Sample.fontSpecimen().body());
        writeFontAudit(fontOutput, audit);
        check(audit.unresolved() == 0, "the fixed font specimen must resolve through the allowed fallback chain");
        check(!audit.available().isEmpty(), "at least one fixed candidate font must be available");
        List<R7Case> cases = buildCases(note, audit.available());
        writeEnvironment(metrics);
        benchmark(metrics, benchmarkCases(cases, note));

        StudyPaper official = StudyPaper.compose(note);
        R7Paper compatible = R7Paper.compose(note, baseStyle);
        check(official.count() == compatible.count(), "style-off page count must equal the official renderer");
        int styleOffDifferences = 0;
        for (int page = 0; page < official.count(); page++) {
            styleOffDifferences += differentPixels(official.render(page), compatible.render(page));
        }
        check(styleOffDifferences == 0, "style-off rendering must equal the official StudyPaper pixels");

        var results = new LinkedHashMap<String, CaseResult>();
        var repro = new StringBuilder("slug\tpage\thash\n");
        for (var item : cases) {
            Rendered document = compose(item);
            Path parent = samples.resolve(item.slug());
            Files.createDirectories(parent);
            Export exported = export(document, parent);
            List<String> hashes = verifyExport(item.slug(), document, exported, !item.fontCase());
            check(hashes.size() == document.pages(), item.slug() + " preview hash count");
            for (int page = 0; page < hashes.size(); page++) {
                repro.append(item.slug()).append('\t').append(page).append('\t').append(hashes.get(page)).append('\n');
            }
            results.put(item.slug(), new CaseResult(item, exported, document.pages()));
        }
        int overwriteChecks = verifyNoOverwrite(samples.resolve("no-overwrite"));

        List<Fault> faults = faultChecks();
        writeFaults(metrics, faults);

        R7Paper layout = R7Paper.compose(note, baseStyle);
        Region repeated = lineRegion(layout, lineNumber(note, "高频重复字对照"), 22, 8);
        Region mixed = lineRegion(layout, lineNumber(note, "Amplitude 振幅"), 22, 8);
        Region nestedFormula = lineRegion(layout, lineNumber(note, "G(s)="), 24, 24);
        Region pageBreakBottom = pageBreakBottom(layout);
        Region pageBreakTop = pageBreakTop(layout);
        var zoomRegions = new LinkedHashMap<String, Region>();
        zoomRegions.put("repeated-han", repeated);
        zoomRegions.put("mixed-text", mixed);
        zoomRegions.put("nested-formula", nestedFormula);
        zoomRegions.put("page-break-bottom", pageBreakBottom);
        zoomRegions.put("page-break-top", pageBreakTop);
        zoomRegions.put("greek-letters", lineRegion(layout, lineNumber(note, "希腊字母："), 22, 8));
        zoomRegions.put("brackets", lineRegion(layout, lineNumber(note, "括号对照："), 22, 8));
        zoomRegions.put("scripts", lineRegion(layout, lineNumber(note, "上标与下标："), 22, 8));
        zoomRegions.put("integral-sum", lineRegion(layout, lineNumber(note, "\\sum_{i=1}^{n}"), 24, 18));
        var seed = seedCheck(results, repeated, nestedFormula);
        var modified = modifiedPrefixCheck(note);
        var wrap = wrapCheck(note, metrics);
        R7Paper fusion = R7Paper.compose(note, R7Style.fusion(SEED));
        check(fusion.formulaTransforms() > 0, "formula-style case must exercise at least one bounded transform");

        writeVisuals(samples, results, zoomRegions);
        Files.writeString(metrics.resolve("repro-hashes.tsv"), repro, StandardCharsets.UTF_8);

        R7Paper softPaper = R7Paper.compose(
                withBody(note, ParagraphReflow.apply(note.body()).body()), baseStyle);
        check(wrap.softPages() == softPaper.count(), "soft-wrap summary must match its rendered page count");
        String reproToken = spawnRepro(runDir);
        check(reproToken.startsWith("REPRO_OK "), "independent second JVM must reproduce every page");

        long elapsed = System.nanoTime() - started;
        var summary = new LinkedHashMap<String, String>();
        summary.put("base", "0b875f4e7a60105a05ebe8be318b3ca960e9aa07");
        summary.put("seed", Long.toString(SEED));
        summary.put("officialPages", Integer.toString(official.count()));
        summary.put("styleOffPages", Integer.toString(compatible.count()));
        summary.put("styleOffPixelDifferences", Integer.toString(styleOffDifferences));
        summary.put("styleCases", Integer.toString(Math.toIntExact(
                cases.stream().filter(item -> !item.fontCase()).count())));
        summary.put("fontCases", Integer.toString(Math.toIntExact(
                cases.stream().filter(R7Case::fontCase).count())));
        summary.put("fontCandidates", Integer.toString(R7FontAudit.CANDIDATES.size()));
        summary.put("fontsAvailable", Integer.toString(audit.available().size()));
        summary.put("fontUnresolvedGlyphs", Integer.toString(audit.unresolved()));
        summary.put("repeatedFontMissingLocations", Integer.toString(audit.locations().size()));
        summary.put("softWrapPages", Integer.toString(wrap.softPages()));
        summary.put("softWrapProseLines", Integer.toString(wrap.proseLines()));
        summary.put("softWrapJoinedBreaks", Integer.toString(wrap.joinedBreaks()));
        summary.put("seedRepeatedDifferencePixels", Integer.toString(seed.repeatedDifference()));
        summary.put("seedFormulaDifferencePixels", Integer.toString(seed.formulaDifference()));
        summary.put("modifiedPagesOriginal", Integer.toString(modified.originalPages()));
        summary.put("modifiedPagesChanged", Integer.toString(modified.changedPages()));
        summary.put("modifiedChangedPage", Integer.toString(modified.changedPage() + 1));
        summary.put("modifiedPrefixComparedPages", Integer.toString(modified.changedPage()));
        summary.put("modifiedPrefixDifferencePixels", Integer.toString(modified.differencePixels()));
        summary.put("noOverwriteDuplicates", Integer.toString(overwriteChecks));
        summary.put("faultSamples", Integer.toString(faults.size()));
        summary.put("formulaTransforms", Integer.toString(fusion.formulaTransforms()));
        summary.put("formulaFallbacks", Integer.toString(fusion.formulaFallbacks()));
        summary.put("maxFormulaAxisDeviationPx", String.format(Locale.ROOT, "%.3f",
                fusion.maxFormulaAxisDeviation()));
        summary.put("repro", reproToken);
        summary.put("run", runDir.getFileName().toString());
        summary.put("elapsedMs", Long.toString(elapsed / 1_000_000));
        summary.put("checks", Integer.toString(checks));
        writeMap(metrics.resolve("summary.tsv"), summary);
        System.out.println("PAPER_R7_OK checks=" + checks
                + " mainCases=" + summary.get("styleCases")
                + " fontCases=" + summary.get("fontCases")
                + " fonts=" + audit.available().size() + "/" + R7FontAudit.CANDIDATES.size()
                + " pagesA=" + official.count()
                + " pagesSoftWrap=" + wrap.softPages()
                + " styleOffDiff=0"
                + " seedRepeatDiff=" + seed.repeatedDifference()
                + " seedFormulaDiff=" + seed.formulaDifference()
                + " prefixDiff=" + modified.differencePixels()
                + " formulaTransforms=" + fusion.formulaTransforms()
                + " formulaFallbacks=" + fusion.formulaFallbacks()
                + " repro=ok"
                + " samples=target-round7/D/runs/" + runDir.getFileName() + "/samples");
    }

    private static void runRepro(Path root) throws Exception {
        Draft note = R7Sample.note();
        var audit = R7FontAudit.inspect(R7Sample.fontSpecimen().body());
        List<R7Case> cases = buildCases(note, audit.available());
        Path hashFile = root.resolve("metrics/repro-hashes.tsv");
        var expected = new LinkedHashMap<String, List<String>>();
        List<String> lines = Files.readAllLines(hashFile, StandardCharsets.UTF_8);
        for (int index = 1; index < lines.size(); index++) {
            String line = lines.get(index);
            if (line.isBlank()) continue;
            String[] fields = line.split("\t", -1);
            if (fields.length != 3) throw new IllegalStateException("Invalid repro hash row");
            expected.computeIfAbsent(fields[0], key -> new ArrayList<>()).add(fields[2]);
        }
        int pagesCompared = 0;
        for (var item : cases) {
            var wanted = expected.get(item.slug());
            if (wanted == null) throw new IllegalStateException("Missing repro hashes for " + item.slug());
            Rendered document = compose(item);
            if (wanted.size() != document.pages()) {
                throw new IllegalStateException("Page count changed for " + item.slug());
            }
            for (int page = 0; page < document.pages(); page++) {
                String actual = pageHash(document.render(page));
                if (!actual.equals(wanted.get(page))) {
                    throw new IllegalStateException("Pixel hash changed for " + item.slug() + " page " + (page + 1));
                }
                pagesCompared++;
            }
        }
        if (expected.size() != cases.size()) throw new IllegalStateException("Unexpected repro case count");
        System.out.println("REPRO_OK cases=" + cases.size() + " pages=" + pagesCompared);
    }

    private static List<R7Case> buildCases(Draft note, List<String> availableFonts) {
        var cases = new ArrayList<R7Case>();
        cases.add(new R7Case("A-original", "A original", note, R7Style.original(SEED), null, true, false));
        cases.add(new R7Case("B-whole-line", "B glyph + line", note, R7Style.wholeLine(SEED), null, false, false));
        cases.add(new R7Case("C-body", "C body", note, R7Style.bodyOnly(SEED), null, false, false));
        cases.add(new R7Case("C-formula", "C formula", note, R7Style.formulaOnly(SEED), null, false, false));
        cases.add(new R7Case("Fusion", "Fusion", note, R7Style.fusion(SEED), null, false, false));
        cases.add(new R7Case("Seed2", "Seed2 C body", note, R7Style.bodyOnly(SEED + 1), null, false, false));
        cases.add(new R7Case("SoftWrap", "SoftWrap A", withBody(note, ParagraphReflow.apply(note.body()).body()),
                R7Style.original(SEED), null, false, false));
        for (var family : availableFonts) {
            cases.add(new R7Case("fonts/" + R7FontAudit.slug(family), family, R7Sample.fontSpecimen(),
                    R7Style.original(SEED), family, false, true));
        }
        return List.copyOf(cases);
    }

    private static List<R7Case> benchmarkCases(List<R7Case> cases, Draft note) {
        var result = new ArrayList<R7Case>();
        result.add(cases.getFirst());
        result.add(new R7Case("R7-off", "R7 off", note, R7Style.original(SEED), null, false, false));
        result.addAll(cases.subList(1, cases.size()));
        return List.copyOf(result);
    }

    private static Rendered compose(R7Case item) {
        if (item.official()) return new OfficialDoc(StudyPaper.compose(item.draft()));
        return new VariantDoc(R7Paper.compose(item.draft(), item.style(), item.primaryFamily()));
    }

    private static Export export(Rendered document, Path parent) throws IOException {
        if (document instanceof OfficialDoc official) {
            var png = StudyExport.png(official.paper(), parent, CLOCK);
            var pdf = StudyExport.pdf(official.paper(), parent, CLOCK);
            return new Export(png.directory(), pdf.directory(), pngFiles(png.directory()), pdf.directory().resolve("作业.pdf"));
        }
        if (document instanceof VariantDoc variant) {
            var png = R7Export.png(variant.paper(), parent, CLOCK);
            var pdf = R7Export.pdf(variant.paper(), parent, CLOCK);
            return new Export(png.directory(), pdf.directory(), pngFiles(png.directory()), pdf.directory().resolve("作业.pdf"));
        }
        throw new IllegalStateException("Unknown document");
    }

    private static List<Path> pngFiles(Path directory) throws IOException {
        try (var files = Files.list(directory)) {
            return files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().matches("[0-9]{2}\\.png"))
                    .sorted((left, right) -> left.getFileName().toString()
                            .compareTo(right.getFileName().toString()))
                    .toList();
        }
    }

    private static List<String> verifyExport(String slug, Rendered document, Export export, boolean saveReadback)
            throws IOException {
        check(export.pngFiles().size() == document.pages(), slug + " PNG file count");
        check(Files.isRegularFile(export.pdfFile()), slug + " PDF file");
        check(document.pages() > 0, slug + " must have at least one page");
        Path readback = saveReadback ? export.pdfFile().getParent().resolve("readback") : null;
        var pdf = PaperPdfReadback.read(export.pdfFile(), readback);
        check(pdf.pages() == document.pages(), slug + " PDF page count");
        check(pdf.widthPoints().equals("595.275591") && pdf.heightPoints().equals("841.889764"),
                slug + " PDF A4 MediaBox");
        check(pdf.images().size() == document.pages(), slug + " PDF image count");
        var hashes = new ArrayList<String>();
        for (int page = 0; page < document.pages(); page++) {
            BufferedImage png = ImageIO.read(export.pngFiles().get(page).toFile());
            check(png != null, slug + " PNG decode: " + (page + 1));
            check(png.getWidth() == R7Paper.WIDTH && png.getHeight() == R7Paper.HEIGHT,
                    slug + " PNG dimensions: " + (page + 1));
            BufferedImage preview = document.render(page);
            check(samePixels(preview, png), slug + " preview/PNG pixels: " + (page + 1));
            check(marginsClear(png), slug + " page margins: " + (page + 1));
            check(ink(png) > 200, slug + " visible ink: " + (page + 1));
            check(samePixels(pdf.images().get(page), png), slug + " PNG/PDF pixels: " + (page + 1));
            hashes.add(pageHash(preview));
        }
        return List.copyOf(hashes);
    }

    private static int verifyNoOverwrite(Path root) throws IOException {
        Draft specimen = R7Sample.fontSpecimen();
        Path officialParent = root.resolve("official");
        Files.createDirectories(officialParent);
        var official = StudyPaper.compose(specimen);
        var png1 = StudyExport.png(official, officialParent, CLOCK);
        var pdf1 = StudyExport.pdf(official, officialParent, CLOCK);
        byte[] officialPng = Files.readAllBytes(png1.directory().resolve("01.png"));
        byte[] officialPdf = Files.readAllBytes(pdf1.directory().resolve("作业.pdf"));
        var png2 = StudyExport.png(official, officialParent, CLOCK);
        var pdf2 = StudyExport.pdf(official, officialParent, CLOCK);
        check(!png1.directory().equals(png2.directory()), "official PNG duplicate must use a new directory");
        check(!pdf1.directory().equals(pdf2.directory()), "official PDF duplicate must use a new directory");
        check(Arrays.equals(officialPng, Files.readAllBytes(png1.directory().resolve("01.png"))),
                "official duplicate must not overwrite PNG");
        check(Arrays.equals(officialPdf, Files.readAllBytes(pdf1.directory().resolve("作业.pdf"))),
                "official duplicate must not overwrite PDF");

        Path r7Parent = root.resolve("r7");
        Files.createDirectories(r7Parent);
        var r7 = R7Paper.compose(specimen, R7Style.fusion(SEED));
        var png3 = R7Export.png(r7, r7Parent, CLOCK);
        var pdf3 = R7Export.pdf(r7, r7Parent, CLOCK);
        byte[] r7Png = Files.readAllBytes(png3.directory().resolve("01.png"));
        byte[] r7Pdf = Files.readAllBytes(pdf3.directory().resolve("作业.pdf"));
        var png4 = R7Export.png(r7, r7Parent, CLOCK);
        var pdf4 = R7Export.pdf(r7, r7Parent, CLOCK);
        check(!png3.directory().equals(png4.directory()), "variant PNG duplicate must use a new directory");
        check(!pdf3.directory().equals(pdf4.directory()), "variant PDF duplicate must use a new directory");
        check(Arrays.equals(r7Png, Files.readAllBytes(png3.directory().resolve("01.png"))),
                "variant duplicate must not overwrite PNG");
        check(Arrays.equals(r7Pdf, Files.readAllBytes(pdf3.directory().resolve("作业.pdf"))),
                "variant duplicate must not overwrite PDF");
        return 4;
    }

    private static List<Fault> faultChecks() {
        var faults = new ArrayList<Fault>();
        record Sample(String name, Draft draft) {}
        var samples = List.of(
                new Sample("matrix", R7Sample.matrixStress()),
                new Sample("cases", R7Sample.casesStress()),
                new Sample("unsupported-command", R7Sample.unsupportedCommand()),
                new Sample("missing-glyph", R7Sample.missingGlyph()));
        for (var sample : samples) {
            String official = failure(sample.draft(), false);
            String candidate = failure(sample.draft(), true);
            check(official != null && candidate != null, sample.name() + " must fail instead of producing output");
            check(official.equals(candidate), sample.name() + " must report the same source line before/after variation");
            check(official.startsWith("第 2 行"), sample.name() + " must retain its original line number");
            faults.add(new Fault(sample.name(), official, candidate));
        }
        return List.copyOf(faults);
    }

    private static String failure(Draft draft, boolean candidate) {
        try {
            if (candidate) R7Paper.compose(draft, R7Style.fusion(SEED));
            else StudyPaper.compose(draft);
            return null;
        } catch (PaperFormula.LayoutError error) {
            return error.getMessage();
        }
    }

    private static void writeFaults(Path metrics, List<Fault> faults) throws IOException {
        var text = new StringBuilder("sample\tsourceLine\treason\n");
        for (var fault : faults) {
            int split = fault.official().indexOf(" · ");
            text.append(fault.sample()).append('\t')
                    .append(split > 0 ? fault.official().substring(0, split) : fault.official())
                    .append('\t').append(fault.official().replace('\t', ' ').replace('\n', ' ')).append('\n');
        }
        Files.writeString(metrics.resolve("faults.tsv"), text, StandardCharsets.UTF_8);
    }

    private record SeedCheck(int repeatedDifference, int formulaDifference) {}

    private static SeedCheck seedCheck(Map<String, CaseResult> results, Region repeated, Region formula)
            throws IOException {
        var first = results.get("C-body");
        var second = results.get("Seed2");
        if (first == null || second == null) throw new IllegalStateException("Seed comparison cases are missing");
        check(first.pages() == second.pages(), "changing the seed must not change page layout");
        BufferedImage repeatedA = page(first, repeated.page());
        BufferedImage repeatedB = page(second, repeated.page());
        int repeatedDifference = regionDifference(repeatedA, repeatedB, repeated);
        check(repeatedDifference > 0, "changing the seed must visibly change repeated glyphs");
        BufferedImage formulaA = page(first, formula.page());
        BufferedImage formulaB = page(second, formula.page());
        int formulaDifference = regionDifference(formulaA, formulaB, formula);
        check(formulaDifference == 0, "body-only seed changes must not alter formula pixels");
        return new SeedCheck(repeatedDifference, formulaDifference);
    }

    private record ModifiedCheck(int originalPages, int changedPages, int changedPage, int differencePixels) {}

    private static ModifiedCheck modifiedPrefixCheck(Draft note) {
        Draft changed = R7Sample.modifiedLastParagraph(note);
        int line = lineNumber(changed, "## 十一");
        var original = R7Paper.compose(note, R7Style.wholeLine(SEED));
        var modified = R7Paper.compose(changed, R7Style.wholeLine(SEED));
        int changedPage = pageContaining(modified, line);
        check(changedPage > 0, "changed tail must follow at least one unchanged page");
        check(original.count() >= changedPage, "original must have all pages before the changed tail");
        int differences = 0;
        for (int page = 0; page < changedPage; page++) {
            differences += differentOutsidePageNumber(original.render(page), modified.render(page));
        }
        check(differences == 0, "changing the final paragraph must not change earlier page pixels");
        return new ModifiedCheck(original.count(), modified.count(), changedPage, differences);
    }

    private record WrapCheck(int softPages, int proseLines, int joinedBreaks) {}

    private static WrapCheck wrapCheck(Draft note, Path metrics) throws IOException {
        var reflow = ParagraphReflow.apply(note.body());
        var original = R7Paper.compose(note, R7Style.original(SEED));
        var soft = R7Paper.compose(withBody(note, reflow.body()), R7Style.original(SEED));
        check(soft.count() < original.count(), "soft-wrap experiment should remove at least one page");
        var text = new StringBuilder("page\tA-original-last-line\tSoftWrap-last-line\n");
        int pages = Math.max(original.count(), soft.count());
        for (int page = 0; page < pages; page++) {
            text.append(page + 1).append('\t')
                    .append(page < original.count() ? lastSourceLine(note.body(), original, page) : "")
                    .append('\t')
                    .append(page < soft.count() ? lastSourceLine(reflow.body(), soft, page) : "")
                    .append('\n');
        }
        Files.writeString(metrics.resolve("soft-wrap.tsv"), text, StandardCharsets.UTF_8);
        return new WrapCheck(soft.count(), reflow.proseLines(), reflow.joinedBreaks());
    }

    private static String lastSourceLine(String body, R7Paper paper, int page) {
        var infos = paper.lineInfo(page);
        if (infos.isEmpty()) return "";
        String id = infos.getLast().stableId();
        int dot = id.indexOf('.');
        int number = Integer.parseInt(id.substring(1, dot));
        String[] lines = body.split("\n", -1);
        return number >= 1 && number <= lines.length
                ? lines[number - 1].strip().replace('\t', ' ') : "";
    }

    private static void writeVisuals(Path samples, Map<String, CaseResult> results,
                                     Map<String, Region> regions)
            throws IOException {
        var main = List.of("A-original", "B-whole-line", "C-body", "C-formula", "Fusion");
        var columns = new ArrayList<R7Visuals.NamedPages>();
        for (var slug : main) {
            var result = results.get(slug);
            if (result == null) throw new IllegalStateException("Missing main case " + slug);
            columns.add(new R7Visuals.NamedPages(result.item().label(), thumbnails(result, 0.5)));
        }
        R7Visuals.overview("Main variants | A, B, C-body, C-formula, Fusion", columns,
                samples.resolve("overview/main-variants.png"), 0.5);

        var wrapColumns = List.of(
                new R7Visuals.NamedPages("A original", thumbnails(results.get("A-original"), 0.5)),
                new R7Visuals.NamedPages("SoftWrap A", thumbnails(results.get("SoftWrap"), 0.5)));
        R7Visuals.overview("Soft-wrap experiment | no glyph variation", wrapColumns,
                samples.resolve("overview/softwrap.png"), 0.5);

        var labels = Map.of("A-original", "A original", "B-whole-line", "B glyph + line",
                "C-body", "C body", "C-formula", "C formula", "Fusion", "Fusion");
        for (var entry : regions.entrySet()) {
            var panels = new ArrayList<R7Visuals.NamedImage>();
            for (var slug : main) {
                var result = results.get(slug);
                BufferedImage page = page(result, entry.getValue().page());
                BufferedImage cropped = R7Visuals.crop(page, entry.getValue().x(), entry.getValue().y(),
                        entry.getValue().width(), entry.getValue().height(), 1.0);
                panels.add(new R7Visuals.NamedImage(labels.get(slug), cropped));
            }
            double scale = entry.getKey().startsWith("page-break") ? 1.25 : 2.0;
            R7Visuals.zoomSheet(entry.getKey(), panels, scale, samples.resolve("zooms/" + entry.getKey() + ".png"));
        }

        var fontImages = new ArrayList<R7Visuals.NamedImage>();
        for (var result : results.values()) {
            if (!result.item().fontCase()) continue;
            BufferedImage page = page(result, 0);
            fontImages.add(new R7Visuals.NamedImage(result.item().label(),
                    R7Visuals.crop(page, 0, 0, R7Paper.WIDTH, Math.min(1150, R7Paper.HEIGHT), 0.5)));
        }
        R7Visuals.contactSheet("Fixed specimen | top region at 0.5x | installed fonts only",
                fontImages, 4, samples.resolve("fonts/contact-sheet.png"));
    }

    private static List<BufferedImage> thumbnails(CaseResult result, double scale) throws IOException {
        var resultPages = new ArrayList<BufferedImage>();
        for (var file : result.export().pngFiles()) {
            BufferedImage page = R7Visuals.read(file);
            resultPages.add(R7Visuals.crop(page, 0, 0, R7Paper.WIDTH, R7Paper.HEIGHT, scale));
        }
        return List.copyOf(resultPages);
    }

    private static BufferedImage page(CaseResult result, int page) throws IOException {
        return R7Visuals.read(result.export().pngFiles().get(page));
    }

    private static Region lineRegion(R7Paper paper, int sourceLine, int padX, int padY) {
        String prefix = "s" + sourceLine + ".";
        for (int page = 0; page < paper.count(); page++) {
            double left = Double.POSITIVE_INFINITY;
            double right = Double.NEGATIVE_INFINITY;
            double top = Double.POSITIVE_INFINITY;
            double bottom = Double.NEGATIVE_INFINITY;
            boolean found = false;
            for (var line : paper.lineInfo(page)) {
                if (!line.stableId().startsWith(prefix)) continue;
                found = true;
                left = Math.min(left, line.left());
                right = Math.max(right, line.left() + line.width());
                top = Math.min(top, line.baseline() - line.above());
                bottom = Math.max(bottom, line.baseline() + line.below());
            }
            if (found) {
                int x = Math.max(0, (int) Math.floor(left) - padX);
                int rightEdge = Math.min(R7Paper.WIDTH, (int) Math.ceil(right) + padX);
                int y = Math.max(0, (int) Math.floor(top) - padY);
                int bottomEdge = Math.min(R7Paper.HEIGHT, (int) Math.ceil(bottom) + padY);
                if (rightEdge > x && bottomEdge > y) return new Region(page, x, y, rightEdge - x, bottomEdge - y);
            }
        }
        throw new IllegalStateException("No laid-out line for source line " + sourceLine);
    }

    private static Region pageBreakBottom(R7Paper paper) {
        var lines = paper.lineInfo(0);
        if (lines.isEmpty()) throw new IllegalStateException("First page is empty");
        var last = lines.getLast();
        int y = Math.max(0, (int) Math.floor(last.baseline() - last.above()) - 22);
        return new Region(0, 70, y, R7Paper.WIDTH - 140, R7Paper.HEIGHT - y);
    }

    private static Region pageBreakTop(R7Paper paper) {
        if (paper.count() < 2) throw new IllegalStateException("Second page is missing");
        var lines = paper.lineInfo(1);
        if (lines.isEmpty()) throw new IllegalStateException("Second page is empty");
        var first = lines.getFirst();
        int bottom = Math.min(R7Paper.HEIGHT, (int) Math.ceil(first.baseline() + first.below()) + 24);
        return new Region(1, 60, 0, R7Paper.WIDTH - 120, bottom);
    }

    private static int lineNumber(Draft draft, String needle) {
        String[] lines = draft.body().split("\n", -1);
        for (int index = 0; index < lines.length; index++) {
            if (lines[index].contains(needle)) return index + 1;
        }
        throw new IllegalStateException("Synthetic source line is missing: " + needle);
    }

    private static int pageContaining(R7Paper paper, int sourceLine) {
        String prefix = "s" + sourceLine + ".";
        for (int page = 0; page < paper.count(); page++) {
            for (var line : paper.lineInfo(page)) {
                if (line.stableId().startsWith(prefix)) return page;
            }
        }
        throw new IllegalStateException("Changed tail is not laid out");
    }

    private static int regionDifference(BufferedImage left, BufferedImage right, Region region) {
        int count = 0;
        for (int y = region.y(); y < region.y() + region.height(); y++) {
            for (int x = region.x(); x < region.x() + region.width(); x++) {
                if (left.getRGB(x, y) != right.getRGB(x, y)) count++;
            }
        }
        return count;
    }

    private static int differentOutsidePageNumber(BufferedImage left, BufferedImage right) {
        int width = left.getWidth();
        int[] a = new int[width];
        int[] b = new int[width];
        int count = 0;
        for (int y = 0; y < left.getHeight(); y++) {
            left.getRGB(0, y, width, 1, a, 0, width);
            right.getRGB(0, y, width, 1, b, 0, width);
            int limit = y >= 70 && y < 130 ? Math.min(width, 1000) : width;
            for (int x = 0; x < limit; x++) if (a[x] != b[x]) count++;
        }
        return count;
    }

    private static boolean samePixels(BufferedImage left, BufferedImage right) {
        if (left.getWidth() != right.getWidth() || left.getHeight() != right.getHeight()) return false;
        int width = left.getWidth();
        int[] a = new int[width];
        int[] b = new int[width];
        for (int y = 0; y < left.getHeight(); y++) {
            left.getRGB(0, y, width, 1, a, 0, width);
            right.getRGB(0, y, width, 1, b, 0, width);
            if (!Arrays.equals(a, b)) return false;
        }
        return true;
    }

    private static int differentPixels(BufferedImage left, BufferedImage right) {
        int count = 0;
        int width = left.getWidth();
        int[] a = new int[width];
        int[] b = new int[width];
        for (int y = 0; y < left.getHeight(); y++) {
            left.getRGB(0, y, width, 1, a, 0, width);
            right.getRGB(0, y, width, 1, b, 0, width);
            for (int x = 0; x < width; x++) if (a[x] != b[x]) count++;
        }
        return count;
    }

    private static boolean marginsClear(BufferedImage page) {
        int background = page.getRGB(0, 0);
        for (int x = 0; x < 75; x++) {
            for (int y = 0; y < page.getHeight(); y++) {
                if (page.getRGB(x, y) != background) return false;
            }
        }
        for (int x = 1160; x < page.getWidth(); x++) {
            for (int y = 0; y < page.getHeight(); y++) {
                if (page.getRGB(x, y) != background) return false;
            }
        }
        for (int y = 1670; y < page.getHeight(); y++) {
            for (int x = 0; x < page.getWidth(); x++) {
                if (page.getRGB(x, y) != background) return false;
            }
        }
        return true;
    }

    private static int ink(BufferedImage page) {
        int count = 0;
        for (int y = 166; y < page.getHeight(); y++) {
            for (int x = 0; x < page.getWidth(); x++) {
                if (((page.getRGB(x, y) >> 16) & 255) < 150) count++;
            }
        }
        return count;
    }

    private static String pageHash(BufferedImage page) {
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("Missing standard SHA-256", unavailable);
        }
        digest.update((byte) (page.getWidth() >>> 24));
        digest.update((byte) (page.getWidth() >>> 16));
        digest.update((byte) (page.getWidth() >>> 8));
        digest.update((byte) page.getWidth());
        digest.update((byte) (page.getHeight() >>> 24));
        digest.update((byte) (page.getHeight() >>> 16));
        digest.update((byte) (page.getHeight() >>> 8));
        digest.update((byte) page.getHeight());
        int width = page.getWidth();
        int[] row = new int[width];
        for (int y = 0; y < page.getHeight(); y++) {
            page.getRGB(0, y, width, 1, row, 0, width);
            for (int value : row) {
                digest.update((byte) (value >>> 24));
                digest.update((byte) (value >>> 16));
                digest.update((byte) (value >>> 8));
                digest.update((byte) value);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void benchmark(Path metrics, List<R7Case> cases) throws IOException {
        var text = new StringBuilder("case\tpages\tfirstMs\twarm1Ms\twarm2Ms\twarm3Ms\twarmMedianMs\tpeakHeapMB\n");
        var heapPools = ManagementFactory.getMemoryPoolMXBeans().stream()
                .filter(pool -> pool.getType() == MemoryType.HEAP && pool.isValid()).toList();
        for (var item : cases) {
            long first = time(item);
            long[] warm = new long[3];
            long peak = 0;
            int pages = 0;
            for (int index = 0; index < warm.length; index++) {
                // The pool peak is a sampled heap-watermark sum, not process RSS.
                System.gc();
                for (var pool : heapPools) pool.resetPeakUsage();
                long started = System.nanoTime();
                Rendered document = compose(item);
                pages = document.pages();
                for (int page = 0; page < pages; page++) {
                    renderSink ^= document.render(page).getRGB(0, 0);
                }
                warm[index] = (System.nanoTime() - started) / 1_000_000;
                long peakNow = heapPools.stream().mapToLong(pool -> pool.getPeakUsage().getUsed()).sum();
                peak = Math.max(peak, peakNow);
            }
            long median = Arrays.stream(warm).sorted().toArray()[1];
            text.append(item.slug()).append('\t').append(pages).append('\t').append(first)
                    .append('\t').append(warm[0]).append('\t').append(warm[1]).append('\t').append(warm[2])
                    .append('\t').append(median).append('\t')
                    .append(String.format(Locale.ROOT, "%.1f", peak / 1048576.0)).append('\n');
        }
        Files.writeString(metrics.resolve("performance.tsv"), text, StandardCharsets.UTF_8);
    }

    private static long time(R7Case item) {
        long started = System.nanoTime();
        Rendered document = compose(item);
        for (int page = 0; page < document.pages(); page++) {
            renderSink ^= document.render(page).getRGB(0, 0);
        }
        return (System.nanoTime() - started) / 1_000_000;
    }

    private static void writeEnvironment(Path metrics) throws IOException {
        var lines = List.of(
                "java.version=" + System.getProperty("java.version"),
                "java.vm.name=" + System.getProperty("java.vm.name"),
                "os.name=" + System.getProperty("os.name"),
                "os.arch=" + System.getProperty("os.arch"),
                "processors=" + Runtime.getRuntime().availableProcessors(),
                "maxHeapMB=" + Runtime.getRuntime().maxMemory() / 1048576,
                "headless=" + System.getProperty("java.awt.headless"),
                "seed=" + SEED,
                "note=round7 synthetic note; fixed clock; no network");
        Files.writeString(metrics.resolve("environment.txt"), String.join("\n", lines) + "\n",
                StandardCharsets.UTF_8);
    }

    private static void writeFontAudit(Path directory, R7FontAudit.Audit audit) throws IOException {
        var availability = new StringBuilder("family\tavailable\n");
        for (var item : audit.availability()) {
            availability.append(item.family()).append('\t').append(item.available()).append('\n');
        }
        Files.writeString(directory.resolve("availability.tsv"), availability, StandardCharsets.UTF_8);
        var coverage = new StringBuilder(
                "family\tcategory\tprimaryMissingOccurrences\tuniqueMissing\tunresolvedOccurrences\tfallbackFamilies\n");
        for (var item : audit.coverage()) {
            for (var category : item.classes()) {
                coverage.append(item.family()).append('\t').append(category.category()).append('\t')
                        .append(category.missingOccurrences()).append('\t')
                        .append(category.uniqueMissing()).append('\t')
                        .append(category.unresolvedOccurrences()).append('\t')
                        .append(category.fallbackFamilies()).append('\n');
            }
        }
        Files.writeString(directory.resolve("coverage-summary.tsv"), coverage, StandardCharsets.UTF_8);
        var locations = new StringBuilder("family\tcategory\tline\tcolumn\tcodePoint\tfallback\n");
        for (var item : audit.locations()) {
            locations.append(item.family()).append('\t').append(item.category()).append('\t')
                    .append(item.line()).append('\t').append(item.column()).append('\t')
                    .append(String.format(Locale.ROOT, "U+%04X", item.codePoint())).append('\t')
                    .append(item.fallback()).append('\n');
        }
        Files.writeString(directory.resolve("fallback-locations.tsv"), locations, StandardCharsets.UTF_8);
    }

    private static void writeMap(Path file, Map<String, String> values) throws IOException {
        var text = new StringBuilder();
        for (var entry : values.entrySet()) text.append(entry.getKey()).append('\t').append(entry.getValue()).append('\n');
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private static Path reserveRun(Path runs) throws IOException {
        for (int index = 1; index <= 999; index++) {
            Path candidate = runs.resolve(String.format(Locale.ROOT, "run-%03d", index));
            try {
                Files.createDirectory(candidate);
                return candidate;
            } catch (FileAlreadyExistsException occupied) {
                // Previous runs stay untouched.
            }
        }
        throw new IOException("Too many paper-r7 runs");
    }

    private static boolean insideRound7D(Path path) {
        for (Path part = path; part != null; part = part.getParent()) {
            if (part.getFileName() != null && part.getFileName().toString().equals("D")
                    && part.getParent() != null && part.getParent().getFileName() != null
                    && part.getParent().getFileName().toString().equals("target-round7")) return true;
        }
        return false;
    }

    private static String spawnRepro(Path runDirectory) throws Exception {
        String executable = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win") ? "java.exe" : "java").toString();
        var command = List.of(executable, "-Djava.awt.headless=true", "-Xms512m", "-Xmx1g",
                "-cp", System.getProperty("java.class.path"), PaperR7.class.getName(), "repro",
                runDirectory.toString());
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        boolean done = process.waitFor(240, TimeUnit.SECONDS);
        if (!done) {
            process.destroyForcibly();
            throw new IllegalStateException("Independent repro process timed out");
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        if (process.exitValue() != 0 || !output.startsWith("REPRO_OK ")) {
            throw new IllegalStateException("Independent repro process failed: " + output);
        }
        return output.lines().findFirst().orElse(output);
    }

    private static Draft withBody(Draft source, String body) {
        return new Draft(source.title(), body, source.paper(), source.handwriting(), source.questions(),
                source.answers(), source.requirements(), source.reviewed(), source.quizFingerprint());
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
        checks++;
    }
}
