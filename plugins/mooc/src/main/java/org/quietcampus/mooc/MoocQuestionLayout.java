package org.quietcampus.mooc;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;
import org.quietcampus.mooc.MoocReview.Part;
import org.quietcampus.mooc.MoocReview.Question;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.quietcampus.mooc.MoocConnector.require;

/** Reflow the verified fields in a disposable offline context, never the live page. */
final class MoocQuestionLayout {
    private MoocQuestionLayout() {}

    private static final double MAX_SECTION_HEIGHT_CSS = 12_000;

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

    private static final String CHECK_LAYOUT = """
            async data => {
                await document.fonts.ready;
                await Promise.all([...document.images].map(img => img.decode()));
                const sections = [...document.querySelectorAll('section')];
                if (document.images.length !== data.count || sections.length !== data.rows) return false;
                if (document.querySelector('input,button,select,textarea,form,script,iframe,object,embed')) return false;
                return sections.every((section, i) => {
                    const sectionBox = section.getBoundingClientRect();
                    const labels = [...section.querySelectorAll('li .label')];
                    const number = section.querySelector('.qno');
                    const kind = section.querySelector('.kind');
                    return sectionBox.width > 0 && sectionBox.height > 0 && sectionBox.height <= data.maxHeight &&
                        section.scrollWidth <= section.clientWidth + 1 &&
                        section.querySelector('.prompt') !== null &&
                        number !== null && number.textContent === 'Q' + (i + 1) + '.' &&
                        kind !== null && kind.textContent === data.kinds[i] &&
                        labels.length === data.choices[i] &&
                        labels.every((label, j) => label.textContent === String.fromCharCode(65 + j) + '.') &&
                        [...section.querySelectorAll('img')].every(img => {
                            const imageBox = img.getBoundingClientRect();
                            return img.naturalWidth > 0 && img.naturalHeight > 0 &&
                                imageBox.width > 0 && imageBox.height > 0 &&
                                imageBox.left >= sectionBox.left && imageBox.top >= sectionBox.top &&
                                imageBox.right <= sectionBox.right + 1 &&
                                imageBox.bottom <= sectionBox.bottom + 1;
                        });
                });
            }
            """;

    static String document(List<Question> questions) throws InputFailure {
        require(questions != null && !questions.isEmpty());
        var html = new StringBuilder(HEAD);
        for (int i = 0; i < questions.size(); i++) {
            var question = questions.get(i);
            require(question != null && question.index() == i);
            require(question.kind() == QuizInput.Kind.SINGLE || question.kind() == QuizInput.Kind.MULTIPLE);
            require(question.prompt() != null && !question.prompt().isEmpty());
            var choices = question.choices();
            require(choices != null && choices.size() >= 2 && choices.size() <= 26);
            html.append("<section><header><div class='meta'><span class='qno'>Q")
                    .append(i + 1).append(".</span><span class='kind'>")
                    .append(question.kind() == QuizInput.Kind.MULTIPLE ? "多选" : "单选")
                    .append("</span></div><div class='prompt'>");
            field(html, question.prompt());
            html.append("</div></header>");
            boolean grid = choices.stream().allMatch(MoocQuestionLayout::imageOnly);
            html.append(grid ? "<ul class='grid'>" : "<ul class='options'>");
            for (int j = 0; j < choices.size(); j++) {
                var choice = choices.get(j);
                require(choice != null && !choice.isEmpty());
                html.append("<li><span class='label'>").append((char) ('A' + j))
                        .append(".</span><div class='choice'>");
                field(html, choice);
                html.append("</div></li>");
            }
            html.append("</ul></section>");
        }
        return html.toString();
    }

    private static boolean imageOnly(List<Part> parts) {
        return parts.stream().allMatch(part -> part != null && part.text().isEmpty());
    }

    private static void field(StringBuilder html, List<Part> parts) throws InputFailure {
        require(parts != null && !parts.isEmpty());
        for (var part : parts) {
            require(part != null);
            if (part.text().isEmpty()) {
                require(part.png().length > 0);
                html.append("<img alt='' src='data:image/png;base64,")
                        .append(Base64.getEncoder().encodeToString(part.png())).append("'>");
            } else {
                require(!part.text().isBlank());
                typeset(html, part.text(), 0, part.text().length());
            }
        }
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

    static List<Part> render(Playwright driver, List<Question> questions)
            throws InputFailure, InterruptedException {
        return renderWithLaunchOptions(driver, questions, new BrowserType.LaunchOptions().setChannel("chrome")
                .setHeadless(true).setArgs(List.of("--disable-background-networking", "--disable-sync")));
    }

    /** Offline tests may point the same offline layout at their isolated Chrome executable. */
    static List<Part> renderWithLaunchOptions(Playwright driver, List<Question> questions,
                                               BrowserType.LaunchOptions launch)
            throws InputFailure, InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        require(driver != null && launch != null);
        String html = document(questions);
        List<Integer> counts = new ArrayList<>();
        List<Integer> images = new ArrayList<>();
        List<String> kinds = new ArrayList<>();
        for (var question : questions) {
            counts.add(question.choices().size());
            images.add(question.prompt().stream().mapToInt(p -> p.text().isEmpty() ? 1 : 0).sum()
                    + question.choices().stream().flatMap(List::stream)
                            .mapToInt(p -> p.text().isEmpty() ? 1 : 0).sum());
            kinds.add(question.kind() == QuizInput.Kind.MULTIPLE ? "多选" : "单选");
        }
        int count = images.stream().mapToInt(Integer::intValue).sum();
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();

        try (var browser = driver.chromium().launch(launch);
             var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                     .setServiceWorkers(ServiceWorkerPolicy.BLOCK)
                     .setViewportSize(1100, 1700).setDeviceScaleFactor(1.25))) {
            context.route("**/*", route -> route.abort());
            var page = context.newPage();
            page.setDefaultTimeout(4500);
            page.setContent(html);
            require(Boolean.TRUE.equals(page.evaluate(CHECK_LAYOUT, Map.of(
                    "count", count, "rows", questions.size(), "kinds", kinds,
                    "choices", counts, "maxHeight", MAX_SECTION_HEIGHT_CSS))));
            var result = new ArrayList<Part>();
            int bytes = 0;
            for (int i = 0; i < questions.size(); i++) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                byte[] png = page.locator("section").nth(i).screenshot();
                require(png != null && png.length > 0);
                bytes += png.length;
                require(bytes <= 35 * 1024 * 1024);
                result.add(new Part("", png));
            }
            return List.copyOf(result);
        }
    }
}
