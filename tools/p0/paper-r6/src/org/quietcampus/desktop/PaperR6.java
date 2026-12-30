package org.quietcampus.desktop;

import org.quietcampus.desktop.WorkspaceStudy.Draft;
import org.quietcampus.desktop.WorkspaceStudy.Paper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Round-six D experiment. It compares the unchanged StudyPaper renderer with
 * a source-side soft-line-break reflow candidate and verifies both exports.
 */
public final class PaperR6 {
    private static final Clock FIXED = Clock.fixed(
            Instant.parse("2026-12-31T00:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private static final Path SAMPLES = Path.of("target-round6", "D", "samples");
    private static int checks;

    private record Export(Path pngDirectory, Path pdfDirectory, List<Path> pngFiles, Path pdfFile) {}

    private PaperR6() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Specify target-round6/D");
        Path root = Path.of(args[0]).toAbsolutePath().normalize();
        if (!root.endsWith(Path.of("target-round6", "D"))) {
            throw new IllegalArgumentException("Output must stay in target-round6/D");
        }
        Path samples = root.resolve("samples");
        reflowChecks();
        Draft original = sample();
        ParagraphReflow.Result reflow = ParagraphReflow.apply(original.body());
        check(reflow.joinedBreaks() >= 20, "sample must exercise many soft line breaks");
        check(nonspace(original.body()).equals(nonspace(reflow.body())),
                "reflow must not remove or reorder visible characters");
        check(original.body().contains("\\frac") && original.body().contains("\\sqrt")
                && original.body().contains("^{2}") && original.body().contains("_{"),
                "sample must contain fractions, radicals, superscripts and subscripts");
        check(original.body().contains("English") && original.body().contains("中文"),
                "sample must mix Chinese and English");
        Draft reflowed = withBody(original, reflow.body());

        StudyPaper baseline = StudyPaper.compose(original);
        StudyPaper candidate = StudyPaper.compose(reflowed);
        check(baseline.count() >= 2, "baseline sample must cross a page boundary");
        check(candidate.count() >= 2, "candidate sample must cross a page boundary");
        check(candidate.count() < baseline.count(),
                "candidate should remove at least one page in the synthetic sample");

        Export baselineExport = export(baseline, samples.resolve("baseline"));
        Export candidateExport = export(candidate, samples.resolve("candidate"));
        verifyExport("baseline", baselineExport, baseline);
        verifyExport("candidate", candidateExport, candidate);

        int duplicateExports = verifyNoOverwrite("baseline", baseline, samples.resolve("repeat-baseline"));
        duplicateExports += verifyNoOverwrite("candidate", candidate, samples.resolve("repeat-candidate"));
        String missingGlyph = faultChecks();

        System.out.println("PAPER_R6_OK checks=" + checks
                + " baselinePages=" + baseline.count()
                + " candidatePages=" + candidate.count()
                + " paragraphs=" + reflow.paragraphs()
                + " proseLines=" + reflow.proseLines()
                + " softBreaksJoined=" + reflow.joinedBreaks()
                + " duplicateExports=" + duplicateExports
                + " faults=2 missingGlyph=U+" + missingGlyph
                + " samples=" + SAMPLES.toString().replace('\\', '/'));
    }

    private static void reflowChecks() {
        String source = "普通第一行\n普通第二行\n\nalpha\nbeta\n\n## 标题\n- 列表一\n- 列表二\n"
                + "$$\n\\frac{a}{b}\n$$\n结尾中文\n继续中文\n";
        String expected = "普通第一行普通第二行\n\nalpha beta\n\n## 标题\n- 列表一\n- 列表二\n"
                + "$$\n\\frac{a}{b}\n$$\n结尾中文继续中文\n";
        ParagraphReflow.Result result = ParagraphReflow.apply(source);
        check(result.body().equals(expected), "reflow must keep block boundaries and join prose only");
        check(result.paragraphs() == 3 && result.proseLines() == 6 && result.joinedBreaks() == 3,
                "reflow counters must match the synthetic source");
        ParagraphReflow.Result hardBreak = ParagraphReflow.apply("第一行  \n第二行\n");
        check(hardBreak.body().equals("第一行\n第二行\n") && hardBreak.joinedBreaks() == 0,
                "two trailing spaces must keep an explicit line break");
        ParagraphReflow.Result oneLine = ParagraphReflow.apply("文字\n$$x=1$$\n下一行\n");
        check(oneLine.body().equals("文字\n$$x=1$$\n下一行\n") && oneLine.joinedBreaks() == 0,
                "a single-line display formula must stay a block boundary");
        ParagraphReflow.Result mixed = ParagraphReflow.apply("continues.\n这一段\n中文\nEnglish\n");
        check(mixed.body().equals("continues. 这一段中文 English\n"),
                "joining must keep spaces at Latin/CJK boundaries and inside English");
    }

    private static void verifyExport(String label, Export exported, StudyPaper paper) throws IOException {
        check(exported.pngFiles().size() == paper.count(), label + " PNG file count");
        check(Files.isRegularFile(exported.pdfFile()), label + " PDF file");
        var extracted = new ArrayList<BufferedImage>();
        for (int index = 0; index < paper.count(); index++) {
            BufferedImage png = ImageIO.read(exported.pngFiles().get(index).toFile());
            check(png != null, label + " PNG must decode: " + (index + 1));
            check(png.getWidth() == StudyPaper.WIDTH && png.getHeight() == StudyPaper.HEIGHT,
                    label + " PNG dimensions: " + (index + 1));
            BufferedImage expected = paper.render(index);
            check(samePixels(png, expected), label + " PNG must equal the rendered page: " + (index + 1));
            check(marginsClear(png), label + " content must stay inside the page margins: " + (index + 1));
            check(ink(png) > 200, label + " body must contain visible ink: " + (index + 1));
            extracted.add(png);
        }
        Path readbackDirectory = exported.pdfFile().getParent().resolve("readback");
        PaperPdfReadback.Document pdf = PaperPdfReadback.read(exported.pdfFile(), readbackDirectory);
        check(pdf.pages() == paper.count(), label + " PDF page count");
        check(pdf.widthPoints().equals("595.275591") && pdf.heightPoints().equals("841.889764"),
                label + " PDF A4 MediaBox");
        check(pdf.images().size() == paper.count(), label + " PDF image count");
        for (int index = 0; index < paper.count(); index++) {
            BufferedImage decoded = pdf.images().get(index);
            check(decoded.getWidth() == StudyPaper.WIDTH && decoded.getHeight() == StudyPaper.HEIGHT,
                    label + " PDF image dimensions: " + (index + 1));
            check(samePixels(decoded, extracted.get(index)),
                    label + " PDF pixels must equal the PNG: " + (index + 1));
            Path extractedPage = readbackDirectory.resolve(String.format(java.util.Locale.ROOT, "%02d.png",
                    index + 1));
            check(Files.isRegularFile(extractedPage), label + " extracted PDF page image: " + (index + 1));
        }
    }

    private static int verifyNoOverwrite(String label, StudyPaper paper, Path parent) throws IOException {
        Export first = export(paper, parent);
        byte[] pngBefore = Files.readAllBytes(first.pngFiles().getFirst());
        byte[] pdfBefore = Files.readAllBytes(first.pdfFile());
        Export second = export(paper, parent);
        check(!first.pngDirectory().equals(second.pngDirectory()), label + " second PNG must use a new directory");
        check(!first.pdfDirectory().equals(second.pdfDirectory()), label + " second PDF must use a new directory");
        check(Arrays.equals(pngBefore, Files.readAllBytes(first.pngFiles().getFirst())),
                label + " second PNG export must not overwrite the first");
        check(Arrays.equals(pdfBefore, Files.readAllBytes(first.pdfFile())),
                label + " second PDF export must not overwrite the first");
        check(second.pngFiles().size() == paper.count(), label + " second PNG export must be complete");
        check(Files.isRegularFile(second.pdfFile()), label + " second PDF export must be complete");
        return 2;
    }

    private static String faultChecks() {
        Draft badCommand = new Draft("合成公式故障", "第一行正常\n第二行含 $\\unknown{x}$。\n第三行正常",
                Paper.RULED, true, "", List.of());
        String commandBaseline = failure(badCommand, false);
        String commandCandidate = failure(badCommand, true);
        check(commandBaseline != null && commandBaseline.equals(commandCandidate),
                "unsupported command must fail before and after reflow with the same source line");
        check(commandBaseline.startsWith("第 2 行 · ") && commandBaseline.contains("暂不支持的命令"),
                "unsupported command must identify the line and reason");

        String missing = missingGlyph();
        int codePoint = missing.codePointAt(0);
        Draft badGlyph = new Draft("合成缺字故障", "第一行正常\n第二行含 " + missing + " 标记\n第三行正常",
                Paper.RULED, true, "", List.of());
        String glyphBaseline = failure(badGlyph, false);
        String glyphCandidate = failure(badGlyph, true);
        check(glyphBaseline != null && glyphBaseline.equals(glyphCandidate),
                "missing glyph must fail before and after reflow with the same source line");
        check(glyphBaseline.startsWith("第 2 行 · ") && glyphBaseline.contains("缺少所需字形")
                        && glyphBaseline.contains("U+" + Integer.toHexString(codePoint).toUpperCase(
                        java.util.Locale.ROOT)),
                "missing glyph must identify the line, code point and font remedy");
        return Integer.toHexString(codePoint).toUpperCase(java.util.Locale.ROOT);
    }

    private static String failure(Draft draft, boolean candidate) {
        try {
            if (candidate) {
                StudyPaper.compose(draft);
                ParagraphReflow.Result reflow = ParagraphReflow.apply(draft.body());
                StudyPaper.compose(withBody(draft, reflow.body()));
            } else {
                StudyPaper.compose(draft);
            }
            return null;
        } catch (PaperFormula.LayoutError error) {
            return error.getMessage();
        }
    }

    private static String missingGlyph() {
        for (String candidate : List.of("🧿", "🪿", "𓀀",
                new String(Character.toChars(0x10FFFF)))) {
            try {
                new PaperFormula.Fonts(true).text(candidate, 38);
            } catch (PaperFormula.LayoutError missing) {
                return candidate;
            }
        }
        throw new IllegalStateException("No synthetic missing-glyph candidate was found in the installed fonts");
    }

    private static Export export(StudyPaper paper, Path parent) throws IOException {
        Files.createDirectories(parent);
        var png = StudyExport.png(paper, parent, FIXED);
        var pdf = StudyExport.pdf(paper, parent, FIXED);
        List<Path> pngFiles;
        try (var files = Files.list(png.directory())) {
            pngFiles = files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().matches("[0-9]{2}\\.png"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
        }
        return new Export(png.directory(), pdf.directory(), List.copyOf(pngFiles),
                pdf.directory().resolve("作业.pdf"));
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

    private static Draft withBody(Draft source, String body) {
        return new Draft(source.title(), body, source.paper(), source.handwriting(), source.questions(),
                source.answers(), source.requirements(), source.reviewed(), source.quizFingerprint());
    }

    private static String nonspace(String text) {
        var result = new StringBuilder();
        text.codePoints().filter(codePoint -> !Character.isWhitespace(codePoint)).forEach(result::appendCodePoint);
        return result.toString();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
        checks++;
    }

    private static Draft sample() {
        return new Draft("合成排版实验   ·   简谐运动", """
                ## 一   位移与相位
                一质点沿水平直线做简谐振动。
                为了对照段落重排，这里把同一段中文
                在较短的源码列宽处预先换行。
                基线会保留每一次源码换行，
                候选会先合并连续普通行，
                再按纸张宽度重新排版。
                位移随时间的变化规律为
                $$x(t)=A\\cos(\\omega t+\\varphi), \\quad A=0.08\\,\\mathrm{m}$$
                已知角频率为 $\\omega=4\\pi\\,\\mathrm{rad/s}$，
                初相位为 $\\varphi=0$。
                一次完整振动对应的相位变化是 $2\\pi$，
                所以周期为
                $$T=\\frac{2\\pi}{\\omega}=\\frac{2\\pi}{4\\pi}=0.5\\,\\mathrm{s}$$

                ## 二   Velocity and energy
                The synthetic particle reaches maximum speed
                at the equilibrium position. 速度大小为
                $$v(t)=-A\\omega\\sin(\\omega t), \\quad v_{\\max}=A\\omega=0.32\\pi\\,\\mathrm{m/s}$$
                若质点质量为 $m$，则总能量为
                $$E=\\frac{1}{2}mv_{\\max}^{2}=\\frac{1}{2}m\\omega^{2}A^{2}$$
                This English paragraph is deliberately
                hard wrapped at several ordinary source lines.
                The baseline shows each fragment separately.
                The candidate joins those lines and lets
                the page width decide where to wrap.

                ## 三   根式与弹簧振子
                对弹簧振子，周期可以写成
                $$T=2\\pi\\sqrt{\\frac{m}{k}}$$
                在劲度系数保持不变时，
                若质量变为原来的四倍，
                周期变为原来的两倍。
                这段说明在两种样张中都保留，
                只改变普通段落的软换行处理。

                ## 四   上下标与导数
                位移对时间的导数为速度，
                速度对时间的导数为加速度：
                $$v=\\frac{\\mathrm{d}x}{\\mathrm{d}t}, \\quad a=\\frac{\\mathrm{d}v}{\\mathrm{d}t}=-\\omega^{2}x$$
                其中 $x_{\\max}=A$，$v_{\\max}=\\omega A$，
                且 $a_{\\max}=\\omega^{2}A$。
                这些上下标都是合成材料，
                不来自任何真实作业或真实账号。

                ## 五   相位与初值
                当 $t=0$ 时，由 $x_0=A\\cos\\varphi$
                和 $v_0=-A\\omega\\sin\\varphi$ 可确定振幅
                与初相位。以下两式只用于检查
                分式、根式和上下标是否仍然完整：
                $$A=\\sqrt{x_0^{2}+\\frac{v_0^{2}}{\\omega^{2}}}$$
                $$\\tan\\varphi=-\\frac{v_0}{\\omega x_0}$$

                ## 六   版面观察
                第一页应包含标题和第一部分，
                后续小节跨越页边界继续输出。
                如果候选合并有效，同样内容所需的
                普通文本行应当更少，阅读更连贯。
                本段英文用于观察词间空格：
                A soft line break in Markdown is not
                a paragraph boundary; it is a source
                formatting convenience. The next line
                continues the same paragraph.
                这一段没有新增 Markdown 语法，
                只是把普通行连接起来再由现有
                排版器按纸宽换行。

                ## 七   保留与限制
                候选不解析加粗、表格或 HTML，
                这些语法仍按既有实现原样处理。
                公式行、列表和标题不会被合并，
                空白检查与严格公式错误保持不变。
                这份材料只用于离线比较，
                不包含真实姓名、题号或答案。
                """.strip(), Paper.RULED, true, "", List.of());
    }
}
