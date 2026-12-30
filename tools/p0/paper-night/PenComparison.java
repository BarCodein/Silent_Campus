package org.quietcampus.desktop;

import org.quietcampus.desktop.WorkspaceStudy.Draft;
import org.quietcampus.desktop.WorkspaceStudy.Paper;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** Local synthetic text only. Exports with the same page and PDF code as the application. */
public final class PenComparison {
    private static final String BODY = """
            ## 一　位移与相位
            质点沿水平方向做简谐振动。
            经过平衡位置时，速度的大小达到最大值。
            设振幅为 $A$，初相位为 $\\phi$，位移为
            $$
            x(t)=A\\cos(\\omega t+\\phi)
            $$
            取 $A=0.08$ m，角频率为 $4\\pi$ rad/s。
            相位每增加 $2\\pi$，质点完成一次完整振动。

            ## 二　速度与能量
            The speed is greatest at equilibrium.
            速度与位移之间相差四分之一周期。
            $$
            v(t)=-A\\omega\\sin(\\omega t+\\phi)
            $$
            若忽略阻力，系统的机械能保持不变。
            $$
            E=\\frac{1}{2}m\\omega^2 A^2
            $$
            ## 三　笔画细节
            振动、频率、静止、弹簧、能量与摩擦。
            重复字样　平衡　平衡　平衡　轻重　轻重
            """;
    private record Sample(String id, String face, StudyPaper paper) {}

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected a new output directory");
        Path out = Files.createDirectory(Path.of(args[0]));
        var fonts = Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getAvailableFontFamilyNames(Locale.ENGLISH));
        for (var name : List.of("STXingkai", "STKaiti", "KaiTi", "STFangsong")) {
            if (!fonts.contains(name)) throw new IllegalStateException("Missing comparison font " + name);
            var face = new Font(name, Font.PLAIN, 38);
            if (BODY.codePoints().filter(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN)
                    .anyMatch(c -> !face.canDisplay(c))) throw new IllegalStateException("Missing Han glyph");
        }
        var draft = new Draft("简谐振动　随堂笔记", BODY, Paper.RULED, true, "", List.of());
        var samples = List.of(
                new Sample("A", "STXingkai", StudyPaper.compose(draft, List.of())),
                new Sample("B", "STKaiti", StudyPaper.compose(draft)),
                new Sample("C", "KaiTi", StudyPaper.compose(draft, List.of("KaiTi"))),
                new Sample("D", "STFangsong", StudyPaper.compose(draft, List.of("STFangsong"))));
        var sheet = new BufferedImage(1200, 1600, BufferedImage.TYPE_INT_RGB);
        var g = sheet.createGraphics();
        try {
            g.setColor(new Color(0xeff2f5));
            g.fillRect(0, 0, 1200, 1600);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            int y = 0;
            long baseline = 0;
            for (var s : samples) {
                var page = s.paper.render(0);
                if (s.paper.count() != 1) throw new AssertionError("Unexpected page count");
                try (var stream = Files.newOutputStream(out.resolve(s.id + ".pdf"), CREATE_NEW)) {
                    StudyPdf.write(s.paper, stream);
                }
                try (var stream = Files.newOutputStream(out.resolve(s.id + ".png"), CREATE_NEW)) {
                    ImageIO.write(page, "png", stream);
                }
                var pdf = PaperPdfReadback.read(out.resolve(s.id + ".pdf"), null);
                var png = ImageIO.read(out.resolve(s.id + ".png").toFile());
                if (pdf.pages() != 1 || !Arrays.equals(pixels(page), pixels(pdf.images().getFirst()))
                        || !Arrays.equals(pixels(page), pixels(png))) throw new AssertionError("Export mismatch");
                long weight = ink(page);
                if (baseline == 0) baseline = weight;
                System.out.printf(Locale.ROOT, "%s inkRatio=%.3f pages=%d readback=OK%n", s.id,
                        weight / (double) baseline, s.paper.count());
                label(g, s, y);
                g.drawImage(page, 24, y + 60, 1176, y + 396, 80, 50, 1232, 386, null);
                y += 400;
            }
        } finally {
            g.dispose();
        }
        try (var stream = Files.newOutputStream(out.resolve("compare.png"), CREATE_NEW)) {
            ImageIO.write(sheet, "png", stream);
        }
    }

    private static int[] pixels(BufferedImage page) {
        return page.getRGB(0, 0, page.getWidth(), page.getHeight(), null, 0, page.getWidth());
    }

    private static void label(Graphics2D g, Sample sample, int y) {
        g.setColor(new Color(0x263f5d));
        g.setFont(new Font("SansSerif", Font.BOLD, 24));
        g.drawString(sample.id + "   " + sample.face, 46, y + 40);
    }

    private static long ink(BufferedImage page) {
        // The two pure Chinese lines. Ignore rules and paper, integrate darkness rather than bounding boxes.
        long weight = 0;
        for (int y = 236; y < 376; y++) {
            for (int x = 123; x < 1160; x++) {
                int red = (page.getRGB(x, y) >>> 16) & 255;
                weight += Math.max(0, 195 - red);
            }
        }
        return weight;
    }
}
