package org.quietcampus.desktop;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class StudyPaperTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T02:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private static final PaperFormula.Fonts FONTS = new PaperFormula.Fonts(true);
    @TempDir Path work;

    private static Draft draft(String content) {
        return new Draft("", content, Paper.PLAIN, true, "", List.of());
    }

    @Test void penUsesTheFirstAvailableKaiFamilyForChineseProse() {
        var available = java.util.Arrays.asList(java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getAvailableFontFamilyNames(java.util.Locale.ENGLISH));
        var expected = List.of("STKaiti", "KaiTi").stream().filter(available::contains).limit(1).toList();
        var source = new Draft("相位", "振动、频率与周期。", Paper.RULED, true, "", List.of());
        assertSamePixels(StudyPaper.compose(source, expected), StudyPaper.compose(source));
    }

    @Test void penChoiceLeavesPrintMathAndLatinTextAlone() {
        var print = new Draft("物理笔记", "位移和振幅。\n$\\sqrt{2}$", Paper.RULED, false, "", List.of());
        var notation = draft("Energy and velocity\n$$\nE=\\frac{1}{2}m\\omega^2 A^2\n$$");
        for (var source : List.of(print, notation)) {
            assertSamePixels(StudyPaper.compose(source, List.of()), StudyPaper.compose(source));
        }
    }

    @Test void unavailableHandwritingFaceFallsBackWithoutChangingLayout() {
        var source = draft("一、振幅与相位\n在平衡位置，速度达到最大值。".repeat(26));
        var original = StudyPaper.compose(source, List.of());
        assertSamePixels(original, StudyPaper.compose(source, List.of("Unavailable_Test_Font_123")));
        assertSamePixels(StudyPaper.compose(source), StudyPaper.compose(source));
    }

    @Test void laterParagraphDoesNotChangeAnEarlierPageOfPenText() {
        var prose = "平衡位置的速度与位移。\n".repeat(30);
        var a = StudyPaper.compose(draft(prose));
        var b = StudyPaper.compose(draft(prose + "补记：振幅保持不变。"));
        assertTrue(a.count() > 1);
        assertEquals(a.count(), b.count());
        assertArrayEquals(pixels(a.render(0)), pixels(b.render(0)));
    }

    private static void assertSamePixels(StudyPaper left, StudyPaper right) {
        assertEquals(left.count(), right.count());
        for (int i = 0; i < left.count(); i++) {
            assertArrayEquals(pixels(left.render(i)), pixels(right.render(i)));
        }
    }

    private static int[] pixels(BufferedImage image) {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    @Test void pdfPublishesOneFileWithoutOverwritingAnExistingDocument() throws Exception {
        var paper = StudyPaper.compose(draft("多页练习\n".repeat(32)));
        var export = StudyExport.pdf(paper, work, CLOCK);
        var file = export.directory().resolve("作业.pdf");
        assertTrue(export.pages() > 1);
        var content = Files.readAllBytes(file);
        assertTrue(new String(content, java.nio.charset.StandardCharsets.ISO_8859_1).startsWith("%PDF-"));
        var duplicate = StudyExport.pdf(paper, work, CLOCK);
        assertNotEquals(export.directory(), duplicate.directory());
        assertArrayEquals(content, Files.readAllBytes(file));
        try (var files = Files.list(duplicate.directory())) {
            assertEquals(List.of(duplicate.directory().resolve("作业.pdf")), files.toList());
        }
        Thread.currentThread().interrupt();
        try {
            assertThrows(CancellationException.class, () -> StudyExport.pdf(paper, work, CLOCK));
        } finally {
            Thread.interrupted();
        }
        try (var files = Files.list(work)) { assertEquals(2, files.count()); }
    }

    private static PaperFormula.Box formula(String text) { return PaperFormula.parse(text, FONTS, 38); }

    @Test void sameBaseSharesScriptColumnWithoutLosingEitherScript() {
        var base = formula("x");
        var lower = formula("x_2");
        var raised = formula("x^2");
        var both = formula("x_2^2");
        assertEquals(raised.width(), both.width(), .01);
        assertEquals(lower.below(), both.below(), .01);
        assertTrue(both.above() > base.above() && both.below() > base.below());
        assertEquals(both.width(), formula("x^2_2").width(), .01);
        assertTrue(formula("x^2y^2").width() > both.width() * 1.8);
    }

    @Test void adjacentRadicalsAndFractionsKeepClearance() {
        var x = formula("x");
        var radical = formula("\\sqrt{x}");
        assertTrue(radical.above() > x.above());
        assertEquals(2 * radical.width(), formula("\\sqrt{x}\\sqrt{x}").width(), .01);
        var fraction = formula("\\frac{a}{b}");
        assertTrue(fraction.above() > x.above() && fraction.below() > x.below());
        var nested = formula("\\sqrt{\\frac{a}{b}}");
        assertTrue(nested.above() > fraction.above());
        assertTrue(nested.width() > fraction.width());
    }

    @Test void unsupportedMarkupFailsAtTheSourceLineAndNeverInvokesTeX() {
        for (String math : List.of("\\input{private}", "\\write18{nothing}", "a^", "x_1_2",
                "x^2^3", "\\frac{1}", "\\sqrt{}", "x}", "{x", "x & y", "\\unknown", "\\text{a\\b}",
                "x".repeat(601), "{".repeat(20) + "2" + "}".repeat(20))) {
            var failure = assertThrows(PaperFormula.LayoutError.class,
                    () -> StudyPaper.compose(draft("safe\n$" + math + "$")));
            assertTrue(failure.getMessage().startsWith("第 2 行"));
            assertFalse(failure.getMessage().contains("private"));
        }
        assertThrows(PaperFormula.LayoutError.class, () -> StudyPaper.compose(draft("missing $x")));
        assertThrows(PaperFormula.LayoutError.class, () -> StudyPaper.compose(draft("$$\nx=1")));
    }

    @Test void supportsLiteralDollarsMarkdownInlineAndDisplayMath() {
        var content = """
                ## Sample
                cost \\$12.00, $x_1^2+y_1^2$ and \\(\\alpha\\leq\\beta\\)
                \\[
                \\frac{a+b}{\\sqrt{c}}
                \\]
                - $\\sum_{i=1}^{n}i$
                """;
        assertEquals(1, StudyPaper.compose(draft(content)).count());
    }

    @Test void longDisplayCannotSilentlyDisappearAtRightMarginOrClip() {
        assertThrows(PaperFormula.LayoutError.class, () -> StudyPaper.compose(draft("$$" + "x".repeat(150) + "$$")));
        assertThrows(PaperFormula.LayoutError.class, () -> StudyPaper.compose(draft("line\n".repeat(1000))));
        assertThrows(PaperFormula.LayoutError.class, () -> StudyPaper.compose(draft(" \n ")));
        assertThrows(IllegalArgumentException.class, () -> draft("\ud800"));
        assertThrows(IllegalArgumentException.class, () -> draft("z".repeat(20001)));
    }

    @Test void pageBreakBeforeFractionKeepsNumeratorAndDenominatorTogether() {
        var page = StudyPaper.compose(draft("short\n".repeat(20) + "$$\\frac{a}{b}$$"));
        assertEquals(2, page.count());
        var isolated = StudyPaper.compose(draft("$$\\frac{a}{b}$$"));
        var actual = page.render(1);
        var expected = isolated.render(0);
        assertArrayEquals(expected.getRGB(0, 160, StudyPaper.WIDTH, 170, null, 0, StudyPaper.WIDTH),
                actual.getRGB(0, 160, StudyPaper.WIDTH, 170, null, 0, StudyPaper.WIDTH));
        assertTrue(ink(actual, 166, 213) > 10);
        assertTrue(ink(actual, 236, 302) > 10);
        assertEquals(0, ink(actual, 1658, 1754));
    }

    private static int ink(BufferedImage page, int startY, int endY) {
        int count = 0;
        for (int y = startY; y < endY; y++) {
            for (int x = 0; x < page.getWidth(); x++) {
                if ((page.getRGB(x, y) >> 16 & 255) < 150) count++;
            }
        }
        return count;
    }

    @Test void exportedPagesAreIdenticalToPreviewAndDoNotOverwriteEarlierWork() throws Exception {
        var paper = StudyPaper.compose(draft("line\n".repeat(23)));
        var first = StudyExport.png(paper, work, CLOCK);
        assertEquals(2, first.pages());
        var existing = Files.readAllBytes(first.directory().resolve("01.png"));
        var again = StudyExport.png(paper, work, CLOCK);
        assertNotEquals(first.directory(), again.directory());
        assertArrayEquals(existing, Files.readAllBytes(first.directory().resolve("01.png")));
        var result = ImageIO.read(again.directory().resolve("02.png").toFile());
        assertEquals(1240, result.getWidth());
        assertEquals(1754, result.getHeight());
        assertArrayEquals(paper.render(1).getRGB(0, 0, 1240, 1754, null, 0, 1240),
                result.getRGB(0, 0, 1240, 1754, null, 0, 1240));
    }

    @Test void noPartialDirectoryAfterDiskFailureOrCancellation() throws IOException {
        var reserved = Files.writeString(work.resolve("existing"), "intact");
        var paper = StudyPaper.compose(draft("line\n".repeat(23)));
        var calls = new AtomicInteger();
        assertThrows(IOException.class, () -> StudyExport.write(paper, work, CLOCK, (image, output) -> {
            output.write(1);
            if (calls.incrementAndGet() == 2) throw new IOException();
        }));
        assertThrows(CancellationException.class, () -> StudyExport.write(paper, work, CLOCK, (image, output) -> {
            throw new CancellationException();
        }));
        assertThrows(IOException.class, () -> StudyExport.png(paper, reserved, CLOCK));
        assertEquals("intact", Files.readString(reserved));
        try (var entries = Files.list(work)) { assertEquals(List.of(reserved), entries.toList()); }
    }

    @Test void draftCannotRevealAllContentsFromDiagnosticStrings() {
        var sample = draft("private-example");
        assertFalse(sample.toString().contains("private-example"));
        assertFalse(new WorkspaceStudy.Snapshot(1, java.util.Optional.of(sample)).toString().contains("private-example"));
        assertThrows(IllegalArgumentException.class, () ->
                new WorkspaceStudy.Snapshot(0, java.util.Optional.of(sample)));
    }
}
