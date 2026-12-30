package org.quietcampus.desktop;

import java.awt.BasicStroke;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Small, bounded mathematical typesetter. No files, macro expansion, commands or subprocesses. */
final class PaperFormula {
    @FunctionalInterface
    interface Draw {
        void paint(Graphics2D g, double x, double baseline);
    }

    /** Height above and below the baseline, including any stacked scripts. */
    record Box(double width, double above, double below, Draw draw) {
        void paint(Graphics2D g, double x, double baseline) {
            draw.paint(g, x, baseline);
        }
    }

    static final class LayoutError extends IllegalArgumentException {
        LayoutError(String reason) { super(reason); }
    }

    static final class Fonts {
        private static final FontRenderContext METRICS = new FontRenderContext(null, true, true);
        private final List<Font> faces;
        private final List<Font> han;

        Fonts(boolean pen) {
            this(pen, List.of());
        }

        Fonts(boolean pen, List<String> hanFamilies) {
            var names = Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .getAvailableFontFamilyNames(Locale.ENGLISH));
            var order = pen ? List.of("Segoe Print", "STXingkai", "KaiTi", "STKaiti", "Cambria Math",
                    "Noto Sans CJK SC", "Microsoft YaHei", Font.SERIF)
                    : List.of("Cambria", "Microsoft YaHei", "Noto Sans CJK SC", "Cambria Math", Font.SERIF);
            faces = order.stream().filter(names::contains).map(name -> new Font(name, Font.PLAIN, 1)).toList();
            han = pen ? hanFamilies.stream().filter(names::contains)
                    .map(name -> new Font(name, Font.PLAIN, 1)).toList() : List.of();
        }

        private Font choose(int point) {
            if (!han.isEmpty() && (Character.UnicodeScript.of(point) == Character.UnicodeScript.HAN
                    || Character.UnicodeBlock.of(point) == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION
                    || "，。？！：；（）".indexOf(point) >= 0)) {
                for (var font : han) if (font.canDisplay(point)) return font;
            }
            return faces.stream().filter(f -> f.canDisplay(point)).findFirst()
                    .orElseThrow(() -> new LayoutError("本机缺少所需字形 U+" +
                            Integer.toHexString(point).toUpperCase(Locale.ROOT) + "，请更换文字或字体。"));
        }

        Box text(String value, double size) {
            if (value.isEmpty()) throw new LayoutError("公式中有空白内容。");
            var parts = new ArrayList<Box>();
            int from = 0;
            while (from < value.length()) {
                var font = choose(value.codePointAt(from));
                int end = from + Character.charCount(value.codePointAt(from));
                while (end < value.length() && choose(value.codePointAt(end)) == font) {
                    end += Character.charCount(value.codePointAt(end));
                }
                var layout = new TextLayout(value.substring(from, end), font.deriveFont((float) size), METRICS);
                var bounds = layout.getBounds();
                double pad = Math.max(0, -bounds.getMinX());
                double width = Math.max(layout.getAdvance(), bounds.getMaxX()) + pad;
                parts.add(new Box(width, Math.max(size * .64, -bounds.getMinY()),
                        Math.max(size * .12, bounds.getMaxY()),
                        (g, x, base) -> layout.draw(g, (float) (x + pad), (float) base)));
                from = end;
            }
            return row(parts);
        }
    }

    private static final Map<String, String> SYMBOLS = Map.ofEntries(
            Map.entry("alpha", "α"), Map.entry("beta", "β"), Map.entry("gamma", "γ"),
            Map.entry("delta", "δ"), Map.entry("epsilon", "ε"), Map.entry("varepsilon", "ε"),
            Map.entry("zeta", "ζ"), Map.entry("eta", "η"), Map.entry("theta", "θ"),
            Map.entry("iota", "ι"), Map.entry("kappa", "κ"), Map.entry("lambda", "λ"),
            Map.entry("mu", "μ"), Map.entry("nu", "ν"), Map.entry("xi", "ξ"),
            Map.entry("pi", "π"), Map.entry("rho", "ρ"), Map.entry("sigma", "σ"),
            Map.entry("tau", "τ"), Map.entry("phi", "φ"), Map.entry("varphi", "φ"),
            Map.entry("chi", "χ"), Map.entry("psi", "ψ"), Map.entry("omega", "ω"),
            Map.entry("Gamma", "Γ"), Map.entry("Delta", "Δ"), Map.entry("Theta", "Θ"),
            Map.entry("Lambda", "Λ"), Map.entry("Xi", "Ξ"), Map.entry("Pi", "Π"),
            Map.entry("Sigma", "Σ"), Map.entry("Phi", "Φ"), Map.entry("Psi", "Ψ"),
            Map.entry("Omega", "Ω"), Map.entry("pm", "±"), Map.entry("mp", "∓"),
            Map.entry("div", "÷"), Map.entry("times", "×"), Map.entry("cdot", "·"),
            Map.entry("le", "≤"), Map.entry("leq", "≤"), Map.entry("ge", "≥"),
            Map.entry("geq", "≥"), Map.entry("ne", "≠"), Map.entry("neq", "≠"),
            Map.entry("approx", "≈"), Map.entry("equiv", "≡"), Map.entry("propto", "∝"),
            Map.entry("infty", "∞"), Map.entry("to", "→"), Map.entry("rightarrow", "→"),
            Map.entry("Rightarrow", "⇒"), Map.entry("leftrightarrow", "↔"), Map.entry("in", "∈"),
            Map.entry("notin", "∉"), Map.entry("partial", "∂"), Map.entry("nabla", "∇"),
            Map.entry("angle", "∠"), Map.entry("circ", "∘"), Map.entry("therefore", "∴"),
            Map.entry("because", "∵"), Map.entry("ldots", "…"), Map.entry("dots", "…"),
            Map.entry("sum", "∑"), Map.entry("prod", "∏"), Map.entry("int", "∫"),
            Map.entry("forall", "∀"), Map.entry("exists", "∃"), Map.entry("emptyset", "∅"),
            Map.entry("cap", "∩"), Map.entry("cup", "∪"), Map.entry("perp", "⊥"));
    private static final Set<String> NAMES = Set.of("sin", "cos", "tan", "cot", "ln", "lg", "log",
            "exp", "lim", "max", "min", "arcsin", "arccos", "arctan", "det");
    private final String source;
    private final Fonts fonts;
    private int pos;

    private PaperFormula(String source, Fonts fonts) {
        this.source = source;
        this.fonts = fonts;
    }

    static Box parse(String text, Fonts fonts, double size) {
        if (text.isBlank() || text.length() > 600) throw new LayoutError("每个公式需包含 1 至 600 个字符。");
        var parser = new PaperFormula(text, fonts);
        var result = parser.sequence(size, 0);
        if (parser.pos != text.length()) throw new LayoutError("多余的右花括号。");
        if (result.above == 0 && result.below == 0) throw new LayoutError("公式中缺少可显示的内容。");
        return result;
    }

    private static Box row(List<Box> parts) {
        if (parts.isEmpty()) throw new LayoutError("公式或花括号内没有内容。");
        if (parts.size() == 1) return parts.getFirst();
        var copy = List.copyOf(parts);
        return new Box(copy.stream().mapToDouble(Box::width).sum(),
                copy.stream().mapToDouble(Box::above).max().orElseThrow(),
                copy.stream().mapToDouble(Box::below).max().orElseThrow(),
                (g, start, y) -> {
                    double x = start;
                    for (var b : copy) {
                        b.paint(g, x, y);
                        x += b.width;
                    }
                });
    }

    private static Box space(double width) {
        return new Box(width, 0, 0, (g, x, y) -> {});
    }

    private void skipSpaces() {
        while (pos < source.length() && Character.isWhitespace(source.charAt(pos))) pos++;
    }

    private boolean at(char c) {
        return pos < source.length() && source.charAt(pos) == c;
    }

    private Box sequence(double em, int depth) {
        requireDepth(depth);
        var boxes = new ArrayList<Box>();
        skipSpaces();
        while (pos < source.length() && !at('}')) {
            var base = atom(em, depth);
            Box upper = null;
            Box lower = null;
            skipSpaces();
            while (at('^') || at('_')) {
                boolean high = source.charAt(pos++) == '^';
                if (high && upper != null || !high && lower != null) {
                    throw new LayoutError("同一项的上下标重复，请使用花括号分组。");
                }
                skipSpaces();
                var script = atom(Math.max(16, em * .66), depth + 1);
                if (high) upper = script;
                else lower = script;
                skipSpaces();
            }
            boxes.add(upper == null && lower == null ? base : scripts(em, base, upper, lower));
        }
        return row(boxes);
    }

    private static void requireDepth(int depth) {
        if (depth > 10) throw new LayoutError("公式嵌套过深，请拆分。");
    }

    private Box group(double em, int depth) {
        skipSpaces();
        if (!at('{')) throw new LayoutError("请将分子、分母或根式的内容放入花括号。");
        pos++;
        var box = sequence(em, depth + 1);
        if (!at('}')) throw new LayoutError("缺少右花括号。");
        pos++;
        return box;
    }

    private Box atom(double em, int depth) {
        requireDepth(depth);
        if (pos >= source.length() || at('}') || at('_') || at('^')) {
            throw new LayoutError("上下标缺少内容或基底。");
        }
        if (at('{')) return group(em, depth);
        int codePoint = source.codePointAt(pos);
        pos += Character.charCount(codePoint);
        if (codePoint == '\\') {
            int start = pos;
            while (pos < source.length() && source.charAt(pos) < 128 && Character.isLetter(source.charAt(pos))) pos++;
            if (pos == start) {
                if (at(',') || at(';') || at(' ')) return space(source.charAt(pos++) == ',' ? em * .16 : em * .3);
                if (at('{') || at('}') || at('%') || at('$') || at('_') || at('#')) {
                    return fonts.text(String.valueOf(source.charAt(pos++)), em);
                }
                throw new LayoutError("不支持此转义符号。");
            }
            var name = source.substring(start, pos);
            if (name.equals("frac") || name.equals("dfrac") || name.equals("tfrac")) {
                double child = Math.max(17, name.equals("dfrac") ? em : em * .85);
                var top = group(child, depth);
                var bottom = group(child, depth);
                return fraction(em, top, bottom);
            }
            if (name.equals("sqrt")) return root(em, group(em, depth));
            if (name.equals("mathrm") || name.equals("mathbf")) return group(em, depth);
            if (name.equals("text")) {
                skipSpaces();
                if (!at('{')) throw new LayoutError("文字需要用花括号包围。");
                int end = source.indexOf('}', ++pos);
                if (end < 0) throw new LayoutError("缺少文字的右花括号。");
                String words = source.substring(pos, end);
                if (words.contains("{") || words.contains("\\") || words.isBlank()) {
                    throw new LayoutError("公式文字中只允许普通文本。");
                }
                pos = end + 1;
                return fonts.text(words, em);
            }
            if (name.equals("quad") || name.equals("qquad")) return space(name.equals("quad") ? em : em * 2);
            if (NAMES.contains(name)) return row(List.of(fonts.text(name, em), space(em * .12)));
            if (!SYMBOLS.containsKey(name)) throw new LayoutError("包含暂不支持的命令，请改用数学符号或拆开公式。");
            return symbol(SYMBOLS.get(name), em);
        }
        if ("$%&#~".indexOf(codePoint) >= 0 || Character.isISOControl(codePoint)) {
            throw new LayoutError("公式含未转义的特殊符号。");
        }
        return symbol(codePoint == '-' ? "−" : Character.toString(codePoint), em);
    }

    private Box symbol(String s, double em) {
        boolean op = "+−=≠±∓×÷·<>≥≤≈→⇒≡∝∈".contains(s);
        var box = fonts.text(s, "∑∏∫".contains(s) ? em * 1.25 : em);
        return op ? row(List.of(space(em * .105), box, space(em * .105))) : box;
    }

    private static Box scripts(double em, Box base, Box high, Box low) {
        double rise = high == null ? 0 : Math.max(em * .49, base.above * .65) + high.below;
        double drop = low == null ? 0 : Math.max(em * .33, Math.max(base.below * .7, low.above * .76));
        double tail = Math.max(high == null ? 0 : high.width, low == null ? 0 : low.width);
        return new Box(base.width + em * .07 + tail, high == null ? base.above : Math.max(base.above, rise + high.above),
                low == null ? base.below : Math.max(base.below, drop + low.below), (g, x, y) -> {
                    base.paint(g, x, y);
                    if (high != null) high.paint(g, x + base.width + em * .05, y - rise);
                    if (low != null) low.paint(g, x + base.width + em * .05, y + drop);
                });
    }

    private static void line(Graphics2D g, double x1, double y1, double x2, double y2, double em) {
        var original = g.getStroke();
        g.setStroke(new BasicStroke((float) Math.max(1.6, em * .052), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(x1, y1, x2, y2));
        g.setStroke(original);
    }

    private static Box fraction(double em, Box top, Box bottom) {
        double w = Math.max(top.width, bottom.width) + em * .35;
        double mid = -.29 * em;
        double topBase = mid - top.below - em * .16;
        double botBase = mid + bottom.above + em * .16;
        return new Box(w + em * .16, top.above - topBase, bottom.below + botBase, (g, x, y) -> {
            top.paint(g, x + (w - top.width) / 2 + .08 * em, y + topBase);
            bottom.paint(g, x + (w - bottom.width) / 2 + .08 * em, y + botBase);
            line(g, x + .08 * em, y + mid, x + .08 * em + w, y + mid, em);
        });
    }

    private static Box root(double em, Box inner) {
        double left = em * .64;
        double height = inner.above + em * .16;
        double end = inner.width + left + em * .09;
        return new Box(end + em * .1, height + .055 * em, inner.below, (g, x, y) -> {
            var original = g.getStroke();
            g.setStroke(new BasicStroke((float) (em * .055), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            var path = new Path2D.Double();
            path.moveTo(x + em * .06, y - .23 * em);
            path.lineTo(x + em * .19, y - .31 * em);
            path.lineTo(x + em * .36, y + inner.below * .7);
            path.lineTo(x + em * .56, y - height);
            path.lineTo(x + end, y - height);
            g.draw(path);
            g.setStroke(original);
            inner.paint(g, x + left, y);
        });
    }
}
