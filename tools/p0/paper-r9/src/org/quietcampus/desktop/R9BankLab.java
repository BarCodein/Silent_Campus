package org.quietcampus.desktop;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Small public-font glyph bank. Each variant is a real glyph from a public
 * licensed font, not a synthetic tile and not a personal handwriting sample.
 * The frozen layout uses Yozai Light metrics; selected glyphs are centered in
 * the same character cell and missing variants fall back to Yozai Light.
 */
final class R9BankLab {
    private static final int WIDTH = R9Paper.WIDTH;
    private static final int HEIGHT = R9Paper.HEIGHT;
    private static final double SIZE = 54.0;
    private static final Color PAPER = new Color(0xfffefa);
    private static final Color INK = new Color(0x1c3963);
    private static final Color HEAD = new Color(0x142f57);
    private static final Color LABEL = new Color(0x41556b);
    private static final FontRenderContext METRICS = new FontRenderContext(null, true, true);

    record Variant(String slug, String family, Font font) {
    }

    record Result(BufferedImage image, int hits, int absent, int fallback,
                  Map<String, Integer> variantUse, Map<String, Integer> perCodePointHits,
                  String missingCodepoints) {
    }

    private R9BankLab() {
    }

    static Result render(List<Variant> candidates, String baseFamily, long seed) {
        var image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        int hits = 0;
        int absent = 0;
        var usage = new TreeMap<String, Integer>();
        var perPoint = new TreeMap<String, Integer>();
        var missing = new TreeMap<Integer, Integer>();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,
                    RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setColor(PAPER);
            g.fillRect(0, 0, WIDTH, HEIGHT);

            g.setColor(HEAD);
            g.setFont(new Font("SansSerif", Font.BOLD, 34));
            g.drawString("公开字体字形库 · 重复字机制样例", 96, 112);
            g.setColor(LABEL);
            g.setFont(new Font("SansSerif", Font.PLAIN, 20));
            g.drawString("真实公开字体字形，不是个人笔迹；固定 Yozai Light 字格与基线，只换格内字形。", 96, 154);
            g.drawString("种子 " + seed + " · 54px · 缺字回退基线；候选字体风格不完全一致。", 96, 184);

            var baseFonts = new R9TextFonts(true, baseFamily);
            String[] lines = R9Sample.bankText().split("\n", -1);
            int baseline = 300;
            int lineIndex = 0;
            for (String line : lines) {
                g.setColor(LABEL);
                g.setFont(new Font("SansSerif", Font.BOLD, 19));
                g.drawString("行 " + (lineIndex + 1), 96, baseline - 68);
                g.setColor(INK);
                double x = 134;
                int column = 0;
                for (int at = 0; at < line.length(); ) {
                    int point = line.codePointAt(at);
                    int width = Character.charCount(point);
                    String piece = line.substring(at, at + width);
                    var baseBox = baseFonts.text(piece, SIZE);
                    boolean han = Character.UnicodeScript.of(point) == Character.UnicodeScript.HAN;
                    R9VariantChoice choice = han ? choose(candidates, point, seed, "bank-" + lineIndex, column)
                            : new R9VariantChoice(null, -1);
                    PaperFormula.Box box = baseBox;
                    if (han) {
                        perPoint.merge(String.format(Locale.ROOT, "U+%04X", point), 1, Integer::sum);
                        if (choice.variant() == null) {
                            absent++;
                            missing.merge(point, 1, Integer::sum);
                        } else {
                            hits++;
                            String key = choice.variant().slug();
                            usage.merge(key, 1, Integer::sum);
                            box = variantBox(baseBox, baseFonts, choice.variant(), piece, SIZE);
                        }
                    }
                    box.paint(g, x, baseline);
                    x += baseBox.width();
                    column += width;
                    at += width;
                }
                if (x > WIDTH - 60) throw new IllegalStateException("Bank line exceeds page: " + lineIndex);
                baseline += 132;
                lineIndex++;
            }

            g.setColor(LABEL);
            g.setFont(new Font("SansSerif", Font.PLAIN, 19));
            int y = 930;
            g.drawString("候选字体（真实文件、各自许可）：", 96, y);
            for (var candidate : candidates) {
                g.drawString("· " + candidate.slug() + " / " + candidate.family() + " / OS/2 400 / SIL OFL 1.1",
                        110, y + 30);
                y += 30;
            }
            g.drawString("命中 " + hits + "，无可用公开字体变体 " + absent + "（回退 Yozai Light）。", 96, y + 26);
            g.drawString("同字不同位置按稳定键选字形；同一种子可复现，换种子会换选择。", 96, y + 58);
            g.drawString("限制：多字体拼合会混入不同书写风格，不能替代同一书写者的多变体字库。", 96, y + 90);
        } finally {
            g.dispose();
        }
        var missingText = new ArrayList<String>();
        for (var entry : missing.entrySet()) {
            missingText.add(String.format(Locale.ROOT, "U+%04X", entry.getKey()) + "x" + entry.getValue());
        }
        return new Result(image, hits, absent, absent, Map.copyOf(usage), Map.copyOf(perPoint),
                String.join(",", missingText));
    }

    private record R9VariantChoice(Variant variant, int index) {
    }

    private static R9VariantChoice choose(List<Variant> candidates, int point, long seed,
                                          String lineKey, int column) {
        var available = new ArrayList<Variant>();
        for (var candidate : candidates) {
            if (candidate.font().canDisplay(point)) available.add(candidate);
        }
        if (available.isEmpty()) return new R9VariantChoice(null, -1);
        long mixed = R7Seed.mix(seed, "public-font-bank", lineKey, column, point);
        int index = (int) Math.floorMod(mixed, (long) available.size());
        return new R9VariantChoice(available.get(index), index);
    }

    private static PaperFormula.Box variantBox(PaperFormula.Box baseBox, R9TextFonts baseFonts,
                                               Variant variant, String piece, double size) {
        if (!variant.font().canDisplay(piece.codePointAt(0))) return baseBox;
        var layout = new TextLayout(piece, variant.font().deriveFont((float) size), METRICS);
        var bounds = layout.getBounds();
        double pad = Math.max(0, -bounds.getMinX());
        double width = Math.max(layout.getAdvance(), bounds.getMaxX()) + pad;
        final double shift = (baseBox.width() - width) / 2;
        return new PaperFormula.Box(baseBox.width(), baseBox.above(), baseBox.below(),
                (g, x, baseline) -> layout.draw(g, (float) (x + shift + pad), (float) baseline));
    }
}
