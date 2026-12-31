package org.quietcampus.desktop;

import org.quietcampus.desktop.PaperFormula.Box;
import org.quietcampus.desktop.WorkspaceStudy.Draft;
import org.quietcampus.desktop.WorkspaceStudy.Paper;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;

/**
 * Round-ten fork of the round-nine frozen-layout paper. Layout, whole-glyph
 * random keys, line random keys, paper guides and formula typesetting are
 * unchanged. Only the optional per-glyph width filter exposed by R10TextFonts
 * differs from the round-nine off state.
 */
final class R10Paper {
    static final int WIDTH = 1240;
    static final int HEIGHT = 1754;
    static final int PAGE_LIMIT = 32;
    private static final int LEFT = 128;
    private static final int RIGHT = WIDTH - 86;
    private static final int TOP = 166;
    private static final int BOTTOM = HEIGHT - 96;
    private static final int STEP = 70;
    private static final int BODY = 38;
    private static final Color INK = new Color(0x1c3963);
    private static final Color HEAD = new Color(0x142f57);
    private static final Color GUIDE = new Color(0xc8d9e3);
    private final Paper paper;
    private final Box heading;
    private final List<List<Line>> pages;
    private final R7Style style;
    private final R10GlyphStyle glyphStyle;
    private final int formulaTransforms;
    private final int formulaFallbacks;
    private final double maxFormulaAxisDeviation;

    private record Token(Box box, boolean gap, boolean closing, boolean opening, boolean formula,
                         double formulaInset) {}
    private record Line(List<Token> tokens, double left, double baseline, int rule, boolean heading,
                        boolean formulaOnly, String stableId) {}
    record LineInfo(String stableId, double left, double width, double above, double below,
                    double baseline, boolean heading, boolean formulaOnly, int rule) {}
    record Rect(double x, double y, double width, double height) {}

    private R10Paper(Paper paper, Box heading, List<List<Line>> pages, R7Style style,
                    R10GlyphStyle glyphStyle, int formulaTransforms, int formulaFallbacks,
                    double maxFormulaAxisDeviation) {
        this.paper = paper;
        this.heading = heading;
        this.pages = pages.stream().map(List::copyOf).toList();
        this.style = style;
        this.glyphStyle = glyphStyle;
        this.formulaTransforms = formulaTransforms;
        this.formulaFallbacks = formulaFallbacks;
        this.maxFormulaAxisDeviation = maxFormulaAxisDeviation;
    }

    static R10Paper compose(Draft draft, R7Style style, String primaryFamily,
                            R10GlyphStyle glyphStyle) {
        return compose(draft, style, primaryFamily, null, glyphStyle);
    }

    static R10Paper compose(Draft draft, R7Style style, String layoutFamily, String displayFamily,
                           R10GlyphStyle glyphStyle) {
        return new Builder(draft.handwriting(), style, layoutFamily, displayFamily, glyphStyle)
                .compose(draft);
    }

    int count() {
        return pages.size();
    }

    int formulaTransforms() {
        return formulaTransforms;
    }

    int formulaFallbacks() {
        return formulaFallbacks;
    }

    double maxFormulaAxisDeviation() {
        return maxFormulaAxisDeviation;
    }

    List<LineInfo> lineInfo(int page) {
        var result = new ArrayList<LineInfo>();
        for (var line : pages.get(page)) {
            double width = line.tokens.stream().mapToDouble(token -> token.box().width()).sum();
            double above = line.tokens.stream().mapToDouble(token -> token.box().above()).max().orElse(0);
            double below = line.tokens.stream().mapToDouble(token -> token.box().below()).max().orElse(0);
            result.add(new LineInfo(line.stableId(), line.left(), width, above, below, line.baseline(),
                    line.heading(), line.formulaOnly(), line.rule()));
        }
        return List.copyOf(result);
    }

    /** Formula-token rectangles in final page coordinates, including the fixed line shift. */
    List<Rect> formulaRegions(int page) {
        var result = new ArrayList<Rect>();
        for (var line : pages.get(page)) {
            double xShift = 0;
            double yShift = 0;
            double slope = 0;
            if (style.lineJitter()) {
                var random = R7Seed.random(style.seed(), "line", line.stableId());
                xShift = R7Seed.signed(random, R7Style.LINE_DX);
                yShift = R7Seed.signed(random, R7Style.LINE_DY);
                slope = Math.toRadians(R7Seed.signed(random, R7Style.LINE_SLOPE_DEGREES));
            }
            double startX = line.left() + xShift;
            double base = line.baseline() + yShift;
            double pen = startX;
            for (var token : line.tokens()) {
                if (token.formula()) {
                    double inset = token.formulaInset();
                    double innerX = pen + inset;
                    double innerWidth = token.box().width() - 2 * inset;
                    double tokenBase = base + Math.tan(slope) * (innerX - startX);
                    double pad = 0.5;
                    result.add(new Rect(innerX - pad, tokenBase - token.box().above() - pad,
                            innerWidth + 2 * pad,
                            token.box().above() + token.box().below() + 2 * pad));
                }
                pen += token.box().width();
            }
        }
        return List.copyOf(result);
    }

    BufferedImage render(int page) {
        var lines = pages.get(page);
        var image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            drawGuides(g, lines);
            g.setColor(HEAD);
            if (heading != null) heading.paint(g, LEFT, 113);
            String number = String.format(Locale.ROOT, "%02d  /  %02d", page + 1, count());
            g.setFont(new java.awt.Font("SansSerif", java.awt.Font.PLAIN, 22));
            g.setColor(new Color(0x677e91));
            g.drawString(number, RIGHT - g.getFontMetrics().stringWidth(number), 112);
            for (var line : lines) {
                checkInterrupted();
                double xShift = 0;
                double yShift = 0;
                double slope = 0;
                if (style.lineJitter()) {
                    var random = R7Seed.random(style.seed(), "line", line.stableId());
                    xShift = R7Seed.signed(random, R7Style.LINE_DX);
                    yShift = R7Seed.signed(random, R7Style.LINE_DY);
                    slope = Math.toRadians(R7Seed.signed(random, R7Style.LINE_SLOPE_DEGREES));
                }
                double startX = line.left() + xShift;
                double base = line.baseline() + yShift;
                double pen = startX;
                g.setColor(line.heading() ? HEAD : INK);
                for (var token : line.tokens()) {
                    token.box().paint(g, pen, base + Math.tan(slope) * (pen - startX));
                    pen += token.box().width();
                }
                if (line.heading()) {
                    g.setStroke(new BasicStroke(3.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.setColor(new Color(0x4775a1));
                    double barX = LEFT - 17 + xShift;
                    double barBase = base + Math.tan(slope) * (barX - startX);
                    g.drawLine((int) barX, (int) barBase - 30, (int) barX, (int) barBase + 1);
                }
            }
        } finally {
            g.dispose();
        }
        return image;
    }

    private void drawGuides(Graphics2D g, List<Line> lines) {
        g.setColor(paper == Paper.PLAIN ? Color.WHITE : new Color(0xfffefa));
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setStroke(new BasicStroke(1.6f));
        g.setColor(GUIDE);
        g.drawLine(79, TOP - 26, RIGHT + 4, TOP - 26);
        if (paper == Paper.PLAIN) return;
        if (paper == Paper.GRID) {
            g.setColor(new Color(0xe1e9ed));
            for (int x = 96; x < RIGHT + 12; x += STEP / 2) g.drawLine(x, TOP, x, BOTTOM - 22);
            for (int y = TOP; y <= BOTTOM; y += STEP / 2) g.drawLine(96, y, RIGHT + 12, y);
        } else {
            int next = TOP + STEP;
            for (var line : lines) {
                while (next <= line.rule()) {
                    if (next == line.rule() || next < line.baseline() - tallest(line.tokens()) - 6) {
                        g.drawLine(82, next, RIGHT, next);
                    }
                    next += STEP;
                }
            }
            for (; next < BOTTOM; next += STEP) g.drawLine(82, next, RIGHT, next);
            g.setColor(new Color(0xe8b6b0));
            g.drawLine(101, TOP - 26, 101, next - STEP);
        }
    }

    private static void checkInterrupted() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
    }

    private static double tallest(List<Token> row) {
        return row.stream().mapToDouble(token -> token.box().above()).max().orElse(0);
    }

    private static Box fit(Box original, double width, double minimum) {
        if (original.width() <= width) return original;
        double scale = width / original.width();
        if (scale < minimum) throw new PaperFormula.LayoutError("内容过宽，请缩短标题或将长公式拆成两行。");
        return new Box(width, original.above() * scale, original.below() * scale, (g, x, y) -> {
            var copy = (Graphics2D) g.create();
            try {
                copy.translate(x, y);
                copy.scale(scale, scale);
                original.paint(copy, 0, 0);
            } finally {
                copy.dispose();
            }
        });
    }

    private static final class Builder {
        private static final String CLOSING = "。，、？！：；）》】」』”’….,!?:;)]%";
        private static final String OPENING = "（《【「『“‘([";
        private final R7Style style;
        private final R10GlyphStyle glyphStyle;
        private final R10TextFonts fonts;
        private final PaperFormula.Fonts formulaFonts;
        private final Map<String, Box> cache = new HashMap<>();
        private final List<List<Line>> pages = new ArrayList<>();
        private List<Line> lines = new ArrayList<>();
        private int nextY = TOP;
        private String blockKey = "";
        private int rowInBlock;
        private int formulaTransforms;
        private int formulaFallbacks;
        private double maxFormulaAxisDeviation;

        Builder(boolean pen, R7Style style, String primaryFamily, String displayFamily,
                R10GlyphStyle glyphStyle) {
            this.style = style;
            this.glyphStyle = glyphStyle;
            fonts = new R10TextFonts(pen, primaryFamily, displayFamily, glyphStyle);
            formulaFonts = new PaperFormula.Fonts(pen);
        }

        R10Paper compose(Draft draft) {
            if (draft.body().isBlank()) throw new PaperFormula.LayoutError("请先填写作业正文。");
            var title = draft.title().strip();
            Box heading = null;
            if (!title.isEmpty()) {
                Box base = fonts.text(title, 54);
                if (style.bodyGlyphs() || glyphStyle.enabled()) {
                    base = fonts.jittered(title, 54, style, "title", 0);
                }
                heading = fit(base, RIGHT - LEFT - 155, .52);
            }
            pages.add(lines);
            var source = draft.body().replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
            for (int i = 0; i < source.length; i++) {
                checkInterrupted();
                int number = i + 1;
                String line = source[i].stripTrailing();
                if (line.isBlank()) {
                    if (!lines.isEmpty()) nextY += STEP;
                    continue;
                }
                try {
                    blockKey = "s" + number;
                    rowInBlock = 0;
                    String trimmed = line.strip();
                    String terminator = trimmed.equals("$$") ? "$$" : trimmed.equals("\\[") ? "\\]" : "";
                    if (!terminator.isEmpty()) {
                        var formula = new StringBuilder();
                        while (++i < source.length && !source[i].strip().equals(terminator)) {
                            formula.append(source[i]).append(' ');
                        }
                        if (i == source.length) throw new PaperFormula.LayoutError("独立公式缺少结束标记。");
                        formula(formula.toString());
                    } else if (trimmed.startsWith("$$") || trimmed.startsWith("\\[")) {
                        String end = trimmed.startsWith("$$") ? "$$" : "\\]";
                        if (trimmed.length() < 4 || !trimmed.endsWith(end)) {
                            throw new PaperFormula.LayoutError("独立公式需要成对标记，请单独占一行。");
                        }
                        formula(trimmed.substring(2, trimmed.length() - 2));
                    } else {
                        boolean header = trimmed.startsWith("## ") || trimmed.startsWith("# ");
                        if (header) line = trimmed.substring(trimmed.indexOf(' ') + 1);
                        if (line.startsWith("- ")) line = "• " + line.substring(2);
                        wrap(tokens(line.replace("\t", "    "), header ? 42 : BODY), header);
                    }
                } catch (PaperFormula.LayoutError error) {
                    throw new PaperFormula.LayoutError("第 " + number + " 行 · " + error.getMessage());
                }
            }
            if (lines.isEmpty()) throw new PaperFormula.LayoutError("请填写可显示的文字。");
            return new R10Paper(draft.paper(), heading, pages, style, glyphStyle, formulaTransforms,
                    formulaFallbacks, maxFormulaAxisDeviation);
        }

        private void formula(String source) {
            var base = fit(PaperFormula.parse(source, formulaFonts, 41), RIGHT - LEFT - 12, .68);
            var box = formulaStyle(base, "display:" + blockKey, 41, false);
            place(List.of(new Token(box, false, false, false, true, 0)),
                    (LEFT + RIGHT - box.width()) / 2, false, true);
        }

        private Box formulaStyle(Box base, String key, double size, boolean inline) {
            if (!style.formulaJitter()) return base;
            var random = R7Seed.random(style.seed(), "formula", key);
            double theta = Math.toRadians(R7Seed.signed(random, R7Style.FORMULA_ROTATION_DEGREES));
            double scale = 1 + R7Seed.signed(random, R7Style.FORMULA_SCALE);
            double dx = R7Seed.signed(random, R7Style.FORMULA_DX);
            double dy = R7Seed.signed(random, R7Style.FORMULA_DY);
            double margin = inline ? R7Style.FORMULA_INLINE_MARGIN : R7Style.FORMULA_DISPLAY_MARGIN;
            double width = base.width();
            double above = base.above();
            double below = base.below();
            double pivotX = width / 2;
            double pivotY = -0.29 * size;
            double cos = Math.cos(theta);
            double sin = Math.sin(theta);
            double minX = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            for (double x : new double[]{0, width}) {
                for (double y : new double[]{-above, below}) {
                    double px = (x - pivotX) * cos - (y - pivotY) * sin;
                    double py = (x - pivotX) * sin + (y - pivotY) * cos;
                    double nx = pivotX + dx + px * scale;
                    double ny = pivotY + dy + py * scale;
                    minX = Math.min(minX, nx);
                    maxX = Math.max(maxX, nx);
                    minY = Math.min(minY, ny);
                    maxY = Math.max(maxY, ny);
                }
            }
            double extraLeft = Math.max(0, -minX);
            double extraRight = Math.max(0, maxX - width);
            double extraAbove = Math.max(0, -minY - above);
            double extraBelow = Math.max(0, maxY - below);
            if (extraLeft > margin || extraRight > margin || extraAbove > margin || extraBelow > margin) {
                formulaFallbacks++;
                return base;
            }
            formulaTransforms++;
            maxFormulaAxisDeviation = Math.max(maxFormulaAxisDeviation,
                    Math.abs(dy) + Math.abs(sin) * width / 2);
            return new Box(width, above, below, (g, x, y) -> {
                var copy = (Graphics2D) g.create();
                try {
                    copy.translate(x, y);
                    copy.translate(pivotX + dx, pivotY + dy);
                    copy.rotate(theta);
                    copy.scale(scale, scale);
                    copy.translate(-pivotX, -pivotY);
                    base.paint(copy, 0, 0);
                } finally {
                    copy.dispose();
                }
            });
        }

        private List<Token> tokens(String input, int em) {
            var result = new ArrayList<Token>();
            for (int i = 0; i < input.length();) {
                int cp = input.codePointAt(i);
                if (input.startsWith("\\$", i)) {
                    result.add(word("$", em, i));
                    i += 2;
                } else if (cp == '$' || input.startsWith("\\(", i)) {
                    String end = cp == '$' ? "$" : "\\)";
                    int from = i + end.length();
                    int close = from;
                    while (close < input.length() && !input.startsWith(end, close)) {
                        if (input.startsWith("\\$", close)) close++;
                        close++;
                    }
                    if (close == input.length()) {
                        throw new PaperFormula.LayoutError("行内公式缺少结束标记。普通美元符号请写 \\$。");
                    }
                    double space = em * .1;
                    var math = fit(PaperFormula.parse(input.substring(from, close), formulaFonts, em * .94),
                            RIGHT - LEFT - 2 * space, .7);
                    var placedMath = formulaStyle(math, "inline:" + blockKey + ":" + i, em * .94, true);
                    var padded = new Box(placedMath.width() + 2 * space, placedMath.above(), placedMath.below(),
                            (g, x, y) -> placedMath.paint(g, x + space, y));
                    result.add(new Token(padded, false, false, false, true, space));
                    i = close + end.length();
                } else {
                    int to = i + Character.charCount(cp);
                    if (isLatinWord(cp)) {
                        while (to < input.length() && isLatinWord(input.charAt(to)) && to - i < 24) to++;
                    }
                    while (to < input.length()
                            && Character.getType(input.codePointAt(to)) == Character.NON_SPACING_MARK) {
                        to += Character.charCount(input.codePointAt(to));
                    }
                    result.add(word(input.substring(i, to), em, i));
                    i = to;
                }
            }
            return result;
        }

        private static boolean isLatinWord(int cp) {
            return cp < 128 && (Character.isLetterOrDigit(cp) || cp == '\'');
        }

        private Token word(String text, int em, int charOffset) {
            Box base = cache.computeIfAbsent(em + ":" + text, ignored -> fonts.text(text, em));
            Box box = base;
            if ((style.bodyGlyphs() || glyphStyle.enabled()) && !text.isBlank()) {
                box = fonts.jittered(text, em, style, blockKey, charOffset);
            }
            box = fit(box, RIGHT - LEFT, .66);
            return new Token(box, text.isBlank(), CLOSING.contains(text), OPENING.contains(text), false, 0);
        }

        private void wrap(List<Token> tokens, boolean header) {
            int i = 0;
            while (i < tokens.size()) {
                int start = i;
                double width = 0;
                while (i < tokens.size() && width + tokens.get(i).box().width() <= RIGHT - LEFT + .01) {
                    width += tokens.get(i++).box().width();
                }
                if (i == start) throw new PaperFormula.LayoutError("单项太宽，无法排版。");
                if (i < tokens.size() && i - start > 1) {
                    if (tokens.get(i).closing() || tokens.get(i - 1).opening()) i--;
                }
                var row = List.copyOf(tokens.subList(start, i));
                if (!row.stream().allMatch(Token::gap)) place(row, LEFT, header, false);
                while (i < tokens.size() && tokens.get(i).gap()) i++;
            }
        }

        private void place(List<Token> row, double start, boolean header, boolean formulaOnly) {
            double above = tallest(row);
            double below = row.stream().mapToDouble(token -> token.box().below()).max().orElseThrow();
            int required = Math.max(1, (int) Math.ceil((above + below + 18) / STEP)) * STEP;
            if (required > BOTTOM - TOP) throw new PaperFormula.LayoutError("单个公式的高度超过一页。");
            if (nextY + required > BOTTOM) {
                if (pages.size() == PAGE_LIMIT) {
                    throw new PaperFormula.LayoutError("已超过 32 页，请拆成两份文档。");
                }
                lines = new ArrayList<>();
                pages.add(lines);
                nextY = TOP;
            }
            int baselineRule = nextY + required;
            double base = nextY + (required + above - below) * .5 + 2;
            lines.add(new Line(row, start, base, baselineRule, header, formulaOnly,
                    blockKey + "." + rowInBlock++));
            nextY = baselineRule;
        }
    }
}
