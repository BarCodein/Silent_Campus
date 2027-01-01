package org.quietcampus.mooc;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;
import org.quietcampus.mooc.MoocReview.Part;
import org.quietcampus.mooc.MoocReview.Question;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.quietcampus.mooc.MoocConnector.require;

/**
 * Pure-Java data preparation for the disposable reflow. It validates the paper once and
 * returns both the HTML and the exact question shape needed by rendering and output checks.
 */
final class MoocLayoutDocument {
    private MoocLayoutDocument() {}

    record Prepared(String html, List<Integer> choices, List<String> kinds, int images) {
        Prepared {
            choices = List.copyOf(choices);
            kinds = List.copyOf(kinds);
        }
    }

    private static final String HEAD = """
            <!doctype html><html lang="zh-CN"><meta charset="utf-8">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'">
            <style>
            *{box-sizing:border-box}
            body{background:white;margin:0;font:21px/1.75 "Microsoft YaHei",Arial;color:#161616}
            section{padding:24px;width:960px;background:white}
            header{display:flex;align-items:flex-start;gap:12px}
            .meta{display:flex;align-items:baseline;gap:8px;flex:none;white-space:nowrap}
            .qno{font-weight:700}
            .kind{padding:0 6px;border:1px solid #666;border-radius:4px;background:#f3f3f3;font-size:15px;line-height:1.35}
            .prompt,.choice{flex:1;min-width:0;overflow-wrap:anywhere}
            ul{list-style:none;padding:0;margin:14px 0 0}
            li{display:flex;align-items:baseline;gap:12px;margin-top:15px;min-width:0}
            li .label{flex:0 0 auto;min-width:30px;font-weight:600}
            img{display:inline-block;max-width:100%;height:auto;vertical-align:middle}
            ul.grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));column-gap:20px}
            ul.grid li{align-items:flex-start}
            sup,sub{position:relative;font-size:.72em;line-height:0;vertical-align:baseline}
            sup{top:-.55em}
            sub{bottom:-.22em}
            .frac{display:inline-flex;flex-direction:column;align-items:center;max-width:100%;margin:0 .14em;font-size:.9em;line-height:1.15;vertical-align:middle}
            .frac>.num,.frac>.den{max-width:100%;padding:0 .16em;overflow-wrap:anywhere}
            .frac>.num{border-bottom:1px solid currentColor}
            .sqrt{display:inline-flex;align-items:flex-start;margin:0 .08em;vertical-align:baseline}
            .radical{font-size:1.15em;line-height:1}
            .radicand{padding:0 .12em;margin-left:-.08em;border-top:1px solid currentColor}
            .math-bold{font-weight:700}
            </style><body>
            """;

    static Prepared prepare(List<Question> questions) throws InputFailure {
        require(questions != null && !questions.isEmpty());
        var html = new StringBuilder(HEAD);
        var choices = new ArrayList<Integer>(questions.size());
        var kinds = new ArrayList<String>(questions.size());
        int images = 0;
        for (int i = 0; i < questions.size(); i++) {
            var question = questions.get(i);
            require(question != null && question.index() == i);
            require(question.kind() == QuizInput.Kind.SINGLE || question.kind() == QuizInput.Kind.MULTIPLE);
            require(question.prompt() != null && !question.prompt().isEmpty());
            var options = question.choices();
            require(options != null && options.size() >= 2 && options.size() <= 26);
            String kind = question.kind() == QuizInput.Kind.MULTIPLE ? "多选" : "单选";
            choices.add(options.size());
            kinds.add(kind);
            html.append("<section><header><div class='meta'><span class='qno'>Q")
                    .append(i + 1).append(".</span><span class='kind'>")
                    .append(kind)
                    .append("</span></div><div class='prompt'>");
            images += field(html, question.prompt());
            html.append("</div></header>");
            boolean grid = options.stream().allMatch(MoocLayoutDocument::imageOnly);
            html.append(grid ? "<ul class='grid'>" : "<ul class='options'>");
            for (int j = 0; j < options.size(); j++) {
                var choice = options.get(j);
                require(choice != null && !choice.isEmpty());
                html.append("<li><span class='label'>").append((char) ('A' + j))
                        .append(".</span><div class='choice'>");
                images += field(html, choice);
                html.append("</div></li>");
            }
            html.append("</ul></section>");
        }
        return new Prepared(html.toString(), choices, kinds, images);
    }

    private static boolean imageOnly(List<Part> parts) {
        return parts.stream().allMatch(part -> part != null && part.text().isEmpty());
    }

    private static int field(StringBuilder html, List<Part> parts) throws InputFailure {
        require(parts != null && !parts.isEmpty());
        int images = 0;
        for (var part : parts) {
            require(part != null);
            if (part.text().isEmpty()) {
                require(part.png().length > 0);
                html.append("<img alt='' src='data:image/png;base64,")
                        .append(Base64.getEncoder().encodeToString(part.png())).append("'>");
                images++;
            } else {
                require(!part.text().isBlank());
                typeset(html, part.text(), 0, part.text().length());
            }
        }
        return images;
    }

    /** Typesets only a small, fixed LaTeX subset plus the reader's ^{...}/_{...} markers. */
    private static void typeset(StringBuilder html, String source, int from, int to) {
        for (int i = from; i < to; ) {
            char c = source.charAt(i);
            if (c == '\\') {
                int next = command(html, source, i, to);
                if (next > i) {
                    i = next;
                    continue;
                }
            }
            if ((c == '^' || c == '_') && i + 1 < to && source.charAt(i + 1) == '{') {
                int close = groupEnd(source, i + 1, to);
                if (close >= 0) {
                    String tag = c == '^' ? "sup" : "sub";
                    html.append('<').append(tag).append('>');
                    typeset(html, source, i + 2, close);
                    html.append("</").append(tag).append('>');
                    i = close + 1;
                    continue;
                }
            }
            escape(html, c);
            i++;
        }
    }

    private static int command(StringBuilder html, String source, int start, int to) {
        int i = start + 1;
        if (i >= to) return start;
        char first = source.charAt(i);
        if (first == ',' || first == ';' || first == ':' || first == ' ') {
            html.append(' ');
            return i + 1;
        }
        if (first == '!') return i + 1;
        if (!asciiLetter(first)) return start;
        int nameStart = i;
        while (i < to && asciiLetter(source.charAt(i))) i++;
        String name = source.substring(nameStart, i);

        if (name.equals("frac") || name.equals("dfrac") || name.equals("tfrac")) {
            int open1 = skipSpaces(source, i, to);
            if (open1 >= to || source.charAt(open1) != '{') return literalCommand(html, name, i);
            int close1 = groupEnd(source, open1, to);
            if (close1 < 0) return literalCommand(html, name, i);
            int open2 = skipSpaces(source, close1 + 1, to);
            if (open2 >= to || source.charAt(open2) != '{') return literalCommand(html, name, i);
            int close2 = groupEnd(source, open2, to);
            if (close2 < 0) return literalCommand(html, name, i);
            html.append("<span class='frac'><span class='num'>");
            typeset(html, source, open1 + 1, close1);
            html.append("</span><span class='den'>");
            typeset(html, source, open2 + 1, close2);
            html.append("</span></span>");
            return close2 + 1;
        }
        if (name.equals("sqrt")) {
            int open = skipSpaces(source, i, to);
            if (open >= to || source.charAt(open) != '{') return literalCommand(html, name, i);
            int close = groupEnd(source, open, to);
            if (close < 0) return literalCommand(html, name, i);
            html.append("<span class='sqrt'><span class='radical'>√</span><span class='radicand'>");
            typeset(html, source, open + 1, close);
            html.append("</span></span>");
            return close + 1;
        }
        if (name.equals("text") || name.equals("mathrm") || name.equals("operatorname")
                || name.equals("mathbf") || name.equals("mathit")) {
            int open = skipSpaces(source, i, to);
            if (open >= to || source.charAt(open) != '{') return literalCommand(html, name, i);
            int close = groupEnd(source, open, to);
            if (close < 0) return literalCommand(html, name, i);
            boolean bold = name.equals("mathbf");
            if (bold) html.append("<span class='math-bold'>");
            typeset(html, source, open + 1, close);
            if (bold) html.append("</span>");
            return close + 1;
        }
        if (name.equals("quad") || name.equals("qquad")) {
            html.append(" ");
            return i;
        }
        if (name.equals("left") || name.equals("right") || name.equals("limits")
                || name.equals("nolimits") || name.equals("displaystyle") || name.equals("textstyle")) {
            return i;
        }
        String symbol = switch (name) {
            case "times" -> "×";
            case "cdot" -> "·";
            case "pm" -> "±";
            case "mp" -> "∓";
            case "le", "leq" -> "≤";
            case "ge", "geq" -> "≥";
            case "ne", "neq" -> "≠";
            case "approx" -> "≈";
            case "equiv" -> "≡";
            case "propto" -> "∝";
            case "infty" -> "∞";
            case "partial" -> "∂";
            case "Delta" -> "Δ";
            case "delta" -> "δ";
            case "alpha" -> "α";
            case "beta" -> "β";
            case "gamma" -> "γ";
            case "theta" -> "θ";
            case "lambda" -> "λ";
            case "mu" -> "μ";
            case "pi" -> "π";
            case "rho" -> "ρ";
            case "sigma" -> "σ";
            case "tau" -> "τ";
            case "phi" -> "φ";
            case "omega" -> "ω";
            case "Omega" -> "Ω";
            case "circ" -> "∘";
            case "degree" -> "°";
            case "rightarrow", "to" -> "→";
            case "leftarrow" -> "←";
            case "Rightarrow" -> "⇒";
            case "Leftrightarrow" -> "⇔";
            case "angle" -> "∠";
            case "perp" -> "⊥";
            case "parallel" -> "∥";
            case "triangle" -> "△";
            case "sum" -> "∑";
            case "int" -> "∫";
            case "sin" -> "sin";
            case "cos" -> "cos";
            case "tan" -> "tan";
            case "log" -> "log";
            case "ln" -> "ln";
            case "lim" -> "lim";
            default -> null;
        };
        if (symbol != null) {
            html.append(symbol);
            return i;
        }
        return literalCommand(html, name, i);
    }

    private static int literalCommand(StringBuilder html, String name, int next) {
        html.append('\\').append(name);
        return next;
    }

    private static int groupEnd(String source, int open, int to) {
        int depth = 0;
        for (int i = open; i < to; i++) {
            char c = source.charAt(i);
            if (c == '\\' && i + 1 < to) {
                i++;
                continue;
            }
            if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return i;
        }
        return -1;
    }

    private static int skipSpaces(String source, int from, int to) {
        while (from < to && Character.isWhitespace(source.charAt(from))) from++;
        return from;
    }

    private static boolean asciiLetter(char c) {
        return c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z';
    }

    private static void escape(StringBuilder html, char c) {
        switch (c) {
            case '&' -> html.append("&amp;");
            case '<' -> html.append("&lt;");
            case '>' -> html.append("&gt;");
            default -> html.append(c);
        }
    }
}
