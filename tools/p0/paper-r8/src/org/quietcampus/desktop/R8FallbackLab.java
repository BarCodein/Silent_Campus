package org.quietcampus.desktop;

import org.quietcampus.desktop.PaperFormula.Box;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A fixed, synthetic page for the optional-glyph-bank experiment. Text baseline positions and
 * page geometry do not depend on bank hits, and formulas always use the existing PaperFormula.
 */
final class R8FallbackLab {
    static final int WIDTH = 1240;
    static final int HEIGHT = 1754;
    static final int LEFT = 128;
    static final int TOP = 166;
    static final int STEP = 70;
    static final int BODY = 38;
    static final int FORMULA_SIZE = 40;
    static final Color INK = new Color(0x1c3963);
    static final Color HEAD = new Color(0x142f57);
    static final Color GUIDE = new Color(0xc8d9e3);
    private static final int RIGHT = WIDTH - 86;
    private static final int BOTTOM = HEIGHT - 96;

    record Rect(int x, int y, int width, int height) {
    }

    record Stats(int hits, int absent, int blank, int corrupt,
                 Map<String, Integer> variantUse, double maxMetricDelta) {
    }

    record Result(BufferedImage image, Stats stats, List<Rect> formulaRegions) {
    }

    private R8FallbackLab() {
    }

    static Result render(R8GlyphBank bank, long seed, List<String> hanFamilies) {
        var prose = new PaperFormula.Fonts(true, List.copyOf(hanFamilies));
        var formulas = new PaperFormula.Fonts(true);
        var image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        var metrics = new Metrics();
        var formulaRegions = new ArrayList<Rect>();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,
                    RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            drawPaper(g);

            g.setColor(HEAD);
            prose.text("合成字形回退实验", 50).paint(g, LEFT, 113);
            g.setColor(INK);
            drawText(g, prose, "振振振振，平平平平，量量量量，声声声声。", 236, "line-1", bank, seed, metrics);
            drawText(g, prose, "振动、平衡、重复、位移、速度、能量。", 306, "line-2", bank, seed, metrics);
            drawText(g, prose, "振振平平，振振平平；量量声声，重复平衡。", 376, "line-3", bank, seed, metrics);
            drawText(g, prose, "The quick brown fox. 0123456789 m/s、Hz。", 446, "line-4", bank, seed, metrics);
            drawFormula(g, formulas, "x(t)=A\\cos(\\omega t+\\varphi)", 570, formulaRegions);
            drawFormula(g, formulas, "T=2\\pi\\sqrt{\\frac{m}{k}}", 710, formulaRegions);
            g.setColor(INK);
            drawText(g, prose, "字形替换不应移动正文行或公式。", 850, "line-5", bank, seed, metrics);
        } finally {
            g.dispose();
        }
        return new Result(image, metrics.finish(), List.copyOf(formulaRegions));
    }

    private static void drawText(Graphics2D graphics, PaperFormula.Fonts fonts, String text, int baseline,
                                 String lineKey, R8GlyphBank bank, long seed, Metrics metrics) {
        double x = LEFT;
        for (int at = 0; at < text.length(); ) {
            int codePoint = text.codePointAt(at);
            String piece = new String(Character.toChars(codePoint));
            Box base = fonts.text(piece, BODY);
            Box used = base;
            if (bank != null) {
                var pick = bank.pick(codePoint, seed, lineKey, at);
                switch (pick.state()) {
                    case HIT -> {
                        used = glyphBox(base, pick.image());
                        metrics.hit(codePoint, pick.variant(), base, used);
                    }
                    case ABSENT -> metrics.absent++;
                    case BLANK -> metrics.blank++;
                    case CORRUPT -> metrics.corrupt++;
                    case UNTRACKED -> {
                    }
                }
            }
            used.paint(graphics, x, baseline);
            x += used.width();
            at += Character.charCount(codePoint);
        }
        if (x > RIGHT + .5) {
            metrics.overflow = true;
            metrics.overflowLine = lineKey;
            metrics.overflowX = x;
        }
    }

    private static Box glyphBox(Box base, BufferedImage tile) {
        return new Box(base.width(), base.above(), base.below(), (g, x, baseline) -> {
            var copy = (Graphics2D) g.create();
            try {
                copy.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                double cellWidth = base.width();
                double cellHeight = base.above() + base.below();
                double scale = Math.min(cellWidth / tile.getWidth(), cellHeight / tile.getHeight());
                double width = tile.getWidth() * scale;
                double height = tile.getHeight() * scale;
                double dx = x + (cellWidth - width) / 2;
                double dy = baseline - base.above() + (cellHeight - height) / 2;
                copy.drawImage(tile, (int) Math.round(dx), (int) Math.round(dy),
                        (int) Math.round(width), (int) Math.round(height), null);
            } finally {
                copy.dispose();
            }
        });
    }

    private static void drawFormula(Graphics2D graphics, PaperFormula.Fonts fonts, String source,
                                    int baseline, List<Rect> regions) {
        Box box = PaperFormula.parse(source, fonts, FORMULA_SIZE);
        double x = Math.max(LEFT, (WIDTH - box.width()) / 2);
        graphics.setColor(INK);
        box.paint(graphics, x, baseline);
        int rx = (int) Math.max(0, Math.floor(x - 6));
        int ry = (int) Math.max(0, Math.floor(baseline - box.above() - 6));
        int right = (int) Math.min(WIDTH, Math.ceil(x + box.width() + 6));
        int bottom = (int) Math.min(HEIGHT, Math.ceil(baseline + box.below() + 6));
        regions.add(new Rect(rx, ry, right - rx, bottom - ry));
    }

    private static void drawPaper(Graphics2D graphics) {
        graphics.setColor(new Color(0xfffefa));
        graphics.fillRect(0, 0, WIDTH, HEIGHT);
        graphics.setStroke(new BasicStroke(1.6f));
        graphics.setColor(GUIDE);
        graphics.drawLine(79, TOP - 26, RIGHT + 4, TOP - 26);
        for (int y = TOP + STEP; y < BOTTOM; y += STEP) graphics.drawLine(82, y, RIGHT, y);
        graphics.setColor(new Color(0xe8b6b0));
        graphics.drawLine(101, TOP - 26, 101, BOTTOM - STEP);
    }

    private static final class Metrics {
        private int hits;
        private int absent;
        private int blank;
        private int corrupt;
        private double maxMetricDelta;
        private boolean overflow;
        private String overflowLine = "";
        private double overflowX;
        private final Map<String, Integer> variantUse = new TreeMap<>();

        private void hit(int codePoint, int variant, Box base, Box used) {
            hits++;
            maxMetricDelta = Math.max(maxMetricDelta, Math.abs(base.width() - used.width()));
            maxMetricDelta = Math.max(maxMetricDelta, Math.abs(base.above() - used.above()));
            maxMetricDelta = Math.max(maxMetricDelta, Math.abs(base.below() - used.below()));
            variantUse.merge(String.format("U+%04X#%d", codePoint, variant), 1, Integer::sum);
        }

        private Stats finish() {
            if (overflow) {
                throw new IllegalStateException("Synthetic line overflow " + overflowLine
                        + " right=" + String.format(java.util.Locale.ROOT, "%.1f", overflowX));
            }
            return new Stats(hits, absent, blank, corrupt, Map.copyOf(variantUse), maxMetricDelta);
        }
    }
}
