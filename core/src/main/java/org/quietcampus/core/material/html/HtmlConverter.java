package org.quietcampus.core.material.html;

import org.quietcampus.core.material.Block;
import org.quietcampus.core.material.MaterialMarkdown;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Converts the strict HTML subset into ordered visible Blocks. MaterialMarkdown intentionally
 * merges adjacent Text and inline Formula blocks into one paragraph, so each inline segment is
 * rendered through it separately and the returned Markdown pieces are joined with controlled
 * paragraph or hard-break separators. This keeps formula-only paragraphs and {@code <br>}
 * boundaries intact while all visible content still passes through the existing Block renderer.
 */
final class HtmlConverter {
    private static final int MAX_MARKDOWN = 32_000;
    private static final String HARD_BREAK = "  \n";
    private static final String PARAGRAPH_BREAK = "\n\n";
    private static final Set<String> BLOCK_TAGS = Set.of("p", "div", "ul", "ol", "table");
    private static final Set<String> STRUCTURAL_TAGS = Set.of("li", "thead", "tbody", "tr", "th", "td");
    private static final Set<String> NO_ATTRIBUTES = Set.of();
    private static final Set<String> DATA_LATEX = Set.of("data-latex");
    private static final Set<String> IMAGE_ATTRIBUTES = Set.of("alt", "src");
    private static final Set<String> LINK_ATTRIBUTES = Set.of("href");
    private static final Set<String> IMAGE_PLACEHOLDERS = Set.of(
            "image", "picture", "photo", "figure", "图片", "图像", "照片", "图形", "示意图");
    private static final Pattern REFERENCE = Pattern.compile(
            "(?i)^(?:https?://|file:|data:|www\\.|//).*");
    private static final Pattern FILE_NAME = Pattern.compile(
            "(?i)^.*\\.(?:png|jpe?g|gif|webp|bmp|svg)(?:[?#].*)?$");

    private final StringBuilder markdown = new StringBuilder();
    private final EnumSet<MaterialMarkdown.Issue> issues = EnumSet.noneOf(MaterialMarkdown.Issue.class);

    private HtmlConverter() {
    }

    static MaterialMarkdown.Result convert(String html) {
        var converter = new HtmlConverter();
        converter.renderContainer(HtmlParser.parse(html));
        return converter.result();
    }

    private MaterialMarkdown.Result result() {
        String text = markdown.toString();
        if (text.isEmpty() && issues.isEmpty()) return MaterialMarkdown.render(List.of());
        if (text.length() > MAX_MARKDOWN) issues.add(MaterialMarkdown.Issue.TOO_LONG);
        return new MaterialMarkdown.Result(text, List.copyOf(issues), !issues.isEmpty());
    }

    private void renderContainer(List<HtmlParser.Node> nodes) {
        var inline = new ArrayList<HtmlParser.Node>();
        for (var node : nodes) {
            if (node instanceof HtmlParser.Element element && BLOCK_TAGS.contains(element.name())) {
                flushInline(inline);
                renderBlock(element);
            } else {
                if (node instanceof HtmlParser.Element element
                        && STRUCTURAL_TAGS.contains(element.name())) {
                    throw invalid();
                }
                inline.add(node);
            }
        }
        flushInline(inline);
    }

    private void flushInline(List<HtmlParser.Node> inline) {
        if (inline.isEmpty()) return;
        append(renderInline(List.copyOf(inline), ""));
        inline.clear();
    }

    private void renderBlock(HtmlParser.Element element) {
        switch (element.name()) {
            case "p" -> {
                checkAttributes(element, NO_ATTRIBUTES);
                append(renderInline(element.children(), ""));
            }
            case "div" -> {
                if (element.attributes().containsKey("data-latex")) {
                    checkAttributes(element, DATA_LATEX);
                    String latex = element.attributes().get("data-latex");
                    requireFormula(latex);
                    validateInlineOnly(element.children());
                    append(MaterialMarkdown.render(List.of(
                            new Block.Formula(latex, Block.FormulaMode.BLOCK))));
                } else {
                    checkAttributes(element, NO_ATTRIBUTES);
                    renderContainer(element.children());
                }
            }
            case "ul" -> renderList(element, false);
            case "ol" -> renderList(element, true);
            case "table" -> renderTable(element);
            default -> throw invalid();
        }
    }

    private void renderList(HtmlParser.Element list, boolean ordered) {
        checkAttributes(list, NO_ATTRIBUTES);
        var combined = new StringBuilder();
        var combinedIssues = EnumSet.noneOf(MaterialMarkdown.Issue.class);
        int number = 1;
        for (var node : list.children()) {
            if (node instanceof HtmlParser.TextNode text) {
                if (!whitespaceOnly(text.text())) throw invalid();
                continue;
            }
            if (!(node instanceof HtmlParser.Element item) || !item.name().equals("li")) {
                throw invalid();
            }
            checkAttributes(item, NO_ATTRIBUTES);
            Bundle rendered = renderInline(item.children(), ordered ? (number++) + ". " : "\u2022 ");
            if (combined.length() > 0) combined.append(HARD_BREAK);
            combined.append(rendered.markdown());
            combinedIssues.addAll(rendered.issues());
        }
        if (combined.length() == 0) return;
        append(new Bundle(combined.toString(), List.copyOf(combinedIssues)));
    }

    private void renderTable(HtmlParser.Element table) {
        checkAttributes(table, NO_ATTRIBUTES);
        HtmlParser.Element head = null;
        HtmlParser.Element body = null;
        var directRows = new ArrayList<HtmlParser.Element>();
        for (var node : table.children()) {
            if (node instanceof HtmlParser.TextNode text) {
                if (!whitespaceOnly(text.text())) throw invalid();
                continue;
            }
            if (!(node instanceof HtmlParser.Element element)) throw invalid();
            switch (element.name()) {
                case "thead" -> {
                    if (head != null || body != null || !directRows.isEmpty()) throw invalid();
                    head = element;
                }
                case "tbody" -> {
                    if (body != null || !directRows.isEmpty()) throw invalid();
                    body = element;
                }
                case "tr" -> {
                    if (head != null || body != null) throw invalid();
                    directRows.add(element);
                }
                default -> throw invalid();
            }
        }
        List<String> headers;
        var rows = new ArrayList<List<String>>();
        if (head != null) {
            headers = headerRow(head);
            if (body != null) {
                for (var row : bodyRowElements(body)) rows.add(rowCells(row, false));
            }
        } else if (body != null) {
            var sectionRows = bodyRowElements(body);
            headers = rowCells(sectionRows.getFirst(), true);
            for (int i = 1; i < sectionRows.size(); i++) {
                rows.add(rowCells(sectionRows.get(i), false));
            }
        } else if (!directRows.isEmpty()) {
            headers = rowCells(directRows.getFirst(), true);
            for (int i = 1; i < directRows.size(); i++) {
                rows.add(rowCells(directRows.get(i), false));
            }
        } else {
            throw invalid();
        }
        append(MaterialMarkdown.render(List.of(
                new Block.Table(headers, List.copyOf(rows)))));
    }

    private static List<String> headerRow(HtmlParser.Element head) {
        checkAttributes(head, NO_ATTRIBUTES);
        HtmlParser.Element row = null;
        for (var node : head.children()) {
            if (node instanceof HtmlParser.TextNode text) {
                if (!whitespaceOnly(text.text())) throw invalid();
                continue;
            }
            if (!(node instanceof HtmlParser.Element element) || !element.name().equals("tr")
                    || row != null) {
                throw invalid();
            }
            row = element;
        }
        if (row == null) throw invalid();
        return rowCells(row, true);
    }

    private static List<HtmlParser.Element> bodyRowElements(HtmlParser.Element body) {
        checkAttributes(body, NO_ATTRIBUTES);
        var rows = new ArrayList<HtmlParser.Element>();
        for (var node : body.children()) {
            if (node instanceof HtmlParser.TextNode text) {
                if (!whitespaceOnly(text.text())) throw invalid();
                continue;
            }
            if (!(node instanceof HtmlParser.Element element) || !element.name().equals("tr")) {
                throw invalid();
            }
            rows.add(element);
        }
        if (rows.isEmpty()) throw invalid();
        return List.copyOf(rows);
    }

    private static List<String> rowCells(HtmlParser.Element row, boolean header) {
        checkAttributes(row, NO_ATTRIBUTES);
        var cells = new ArrayList<String>();
        for (var node : row.children()) {
            if (node instanceof HtmlParser.TextNode text) {
                if (!whitespaceOnly(text.text())) throw invalid();
                continue;
            }
            if (!(node instanceof HtmlParser.Element cell)) throw invalid();
            String expected = header ? "th" : "td";
            if (!cell.name().equals(expected)) throw invalid();
            checkAttributes(cell, NO_ATTRIBUTES);
            cells.add(cellText(cell.children()));
        }
        if (cells.isEmpty()) throw invalid();
        return List.copyOf(cells);
    }

    private static String cellText(List<HtmlParser.Node> nodes) {
        var cell = new CellTextBuilder();
        for (var node : nodes) appendCellNode(node, cell);
        return cell.finish();
    }

    private static void appendCellNode(HtmlParser.Node node, CellTextBuilder cell) {
        if (node instanceof HtmlParser.TextNode text) {
            cell.addText(text.text());
            return;
        }
        if (!(node instanceof HtmlParser.Element element)) throw invalid();
        switch (element.name()) {
            case "br" -> {
                checkAttributes(element, NO_ATTRIBUTES);
                cell.lineBreak();
            }
            case "span" -> {
                checkAttributes(element, NO_ATTRIBUTES);
                for (var child : element.children()) appendCellNode(child, cell);
            }
            case "a" -> {
                checkAttributes(element, LINK_ATTRIBUTES);
                for (var child : element.children()) appendCellNode(child, cell);
            }
            case "b", "strong", "i", "em", "u", "code" -> {
                checkAttributes(element, NO_ATTRIBUTES);
                for (var child : element.children()) appendCellNode(child, cell);
            }
            default -> throw invalid();
        }
    }

    private Bundle renderInline(List<HtmlParser.Node> nodes, String prefix) {
        var inline = new InlineBuilder(prefix);
        for (var node : nodes) renderInlineNode(node, inline);
        return inline.finish();
    }

    private void renderInlineNode(HtmlParser.Node node, InlineBuilder inline) {
        if (node instanceof HtmlParser.TextNode text) {
            inline.addText(text.text());
            return;
        }
        if (!(node instanceof HtmlParser.Element element)) throw invalid();
        switch (element.name()) {
            case "br" -> {
                checkAttributes(element, NO_ATTRIBUTES);
                inline.addBreak();
            }
            case "img" -> inline.addImage(imageBlock(element));
            case "span" -> {
                if (element.attributes().containsKey("data-latex")) {
                    checkAttributes(element, DATA_LATEX);
                    String latex = element.attributes().get("data-latex");
                    requireFormula(latex);
                    validateInlineOnly(element.children());
                    inline.addFormula(new Block.Formula(latex, Block.FormulaMode.INLINE));
                } else {
                    checkAttributes(element, NO_ATTRIBUTES);
                    renderInlineChildren(element.children(), inline);
                }
            }
            case "a" -> {
                checkAttributes(element, LINK_ATTRIBUTES);
                renderInlineChildren(element.children(), inline);
            }
            case "b", "strong", "i", "em", "u", "code" -> {
                checkAttributes(element, NO_ATTRIBUTES);
                renderInlineChildren(element.children(), inline);
            }
            case "sup", "sub" -> {
                checkAttributes(element, NO_ATTRIBUTES);
                inline.addFormula(scriptFormula(element, element.name().equals("sup")));
            }
            default -> throw invalid();
        }
    }

    private void renderInlineChildren(List<HtmlParser.Node> nodes, InlineBuilder inline) {
        for (var node : nodes) renderInlineNode(node, inline);
    }

    private static Block.Image imageBlock(HtmlParser.Element image) {
        checkAttributes(image, IMAGE_ATTRIBUTES);
        String alt = normalizeWhitespace(image.attributes().getOrDefault("alt", ""));
        if (alt.isEmpty() || unreliableDescription(alt)) return new Block.Image("");
        return new Block.Image(alt);
    }

    private static boolean unreliableDescription(String description) {
        String lower = description.toLowerCase(Locale.ROOT);
        return IMAGE_PLACEHOLDERS.contains(lower)
                || REFERENCE.matcher(description).matches()
                || description.contains("://")
                || FILE_NAME.matcher(description).matches();
    }

    private static Block.Formula scriptFormula(HtmlParser.Element element, boolean superscript) {
        String content = plainTextOnly(element.children());
        if (content.isEmpty()) throw invalid();
        String latex = (superscript ? "^{" : "_{") + "\\text{" + escapeLatexText(content) + "}}";
        return new Block.Formula(latex, Block.FormulaMode.INLINE);
    }

    private static String plainTextOnly(List<HtmlParser.Node> nodes) {
        var text = new StringBuilder();
        for (var node : nodes) {
            if (!(node instanceof HtmlParser.TextNode value)) throw invalid();
            text.append(value.text());
        }
        return normalizeWhitespace(text.toString());
    }

    private static String escapeLatexText(String text) {
        var escaped = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            i += Character.charCount(codePoint);
            switch (codePoint) {
                case '\\' -> escaped.append("\\textbackslash{}");
                case '{' -> escaped.append("\\{");
                case '}' -> escaped.append("\\}");
                case '$' -> escaped.append("\\$");
                case '&' -> escaped.append("\\&");
                case '#' -> escaped.append("\\#");
                case '%' -> escaped.append("\\%");
                case '_' -> escaped.append("\\_");
                case '^' -> escaped.append("\\^{}");
                case '~' -> escaped.append("\\~{}");
                default -> escaped.appendCodePoint(codePoint);
            }
        }
        return escaped.toString();
    }

    private static void validateInlineOnly(List<HtmlParser.Node> nodes) {
        for (var node : nodes) {
            if (node instanceof HtmlParser.TextNode) continue;
            if (!(node instanceof HtmlParser.Element element)) throw invalid();
            switch (element.name()) {
                case "br" -> checkAttributes(element, NO_ATTRIBUTES);
                case "img" -> checkAttributes(element, IMAGE_ATTRIBUTES);
                case "span" -> {
                    if (element.attributes().containsKey("data-latex")) {
                        checkAttributes(element, DATA_LATEX);
                        requireFormula(element.attributes().get("data-latex"));
                    } else {
                        checkAttributes(element, NO_ATTRIBUTES);
                    }
                    validateInlineOnly(element.children());
                }
                case "a" -> {
                    checkAttributes(element, LINK_ATTRIBUTES);
                    validateInlineOnly(element.children());
                }
                case "b", "strong", "i", "em", "u", "code" -> {
                    checkAttributes(element, NO_ATTRIBUTES);
                    validateInlineOnly(element.children());
                }
                case "sup", "sub" -> {
                    checkAttributes(element, NO_ATTRIBUTES);
                    if (plainTextOnly(element.children()).isEmpty()) throw invalid();
                }
                default -> throw invalid();
            }
        }
    }

    private static void requireFormula(String latex) {
        if (latex == null || whitespaceOnly(latex)) throw invalid();
    }

    private static void checkAttributes(HtmlParser.Element element, Set<String> allowed) {
        for (var attribute : element.attributes().keySet()) {
            if (!allowed.contains(attribute)) throw invalid();
        }
    }

    private void append(Bundle bundle) {
        issues.addAll(bundle.issues());
        if (bundle.markdown().isEmpty()) return;
        if (markdown.length() > 0) markdown.append(PARAGRAPH_BREAK);
        markdown.append(bundle.markdown());
    }

    private void append(MaterialMarkdown.Result result) {
        append(new Bundle(result.markdown(), result.issues()));
    }

    private static String normalizeWhitespace(String text) {
        var normalized = new StringBuilder(text.length());
        boolean pendingSpace = false;
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            i += Character.charCount(codePoint);
            if (htmlWhitespace(codePoint)) {
                if (normalized.length() > 0) pendingSpace = true;
            } else {
                if (pendingSpace) normalized.append(' ');
                normalized.appendCodePoint(codePoint);
                pendingSpace = false;
            }
        }
        return normalized.toString();
    }

    private static boolean whitespaceOnly(String text) {
        return text.codePoints().allMatch(HtmlConverter::htmlWhitespace);
    }

    private static boolean htmlWhitespace(int codePoint) {
        return codePoint == ' ' || codePoint == '\t' || codePoint == '\n'
                || codePoint == '\r' || codePoint == '\f';
    }

    private record Bundle(String markdown, List<MaterialMarkdown.Issue> issues) {
    }

    private final class InlineBuilder {
        private final StringBuilder markdown = new StringBuilder();
        private final EnumSet<MaterialMarkdown.Issue> issues =
                EnumSet.noneOf(MaterialMarkdown.Issue.class);
        private final List<Block> run = new ArrayList<>();
        private final StringBuilder text = new StringBuilder();
        private boolean runHasContent;
        private boolean pendingSpace;
        private boolean discardLeadingWhitespace;
        private int pendingBreaks;
        private boolean imageBoundary;

        private InlineBuilder(String prefix) {
            if (!prefix.isEmpty()) {
                run.add(new Block.Text(prefix));
                runHasContent = true;
                discardLeadingWhitespace = true;
            }
        }

        private void addText(String value) {
            for (int i = 0; i < value.length(); ) {
                int codePoint = value.codePointAt(i);
                i += Character.charCount(codePoint);
                if (htmlWhitespace(codePoint)) {
                    if (runHasContent && !discardLeadingWhitespace) pendingSpace = true;
                } else {
                    discardLeadingWhitespace = false;
                    if (pendingSpace) {
                        text.append(' ');
                        pendingSpace = false;
                    }
                    text.appendCodePoint(codePoint);
                    runHasContent = true;
                }
            }
        }

        private void addFormula(Block.Formula formula) {
            discardLeadingWhitespace = false;
            flushText(true);
            run.add(formula);
            runHasContent = true;
        }

        private void addBreak() {
            flushRun();
            discardLeadingWhitespace = false;
            pendingSpace = false;
            pendingBreaks++;
        }

        private void addImage(Block.Image image) {
            flushRun();
            discardLeadingWhitespace = false;
            pendingSpace = false;
            MaterialMarkdown.Result rendered = MaterialMarkdown.render(List.of(image));
            issues.addAll(rendered.issues());
            if (!rendered.markdown().isEmpty()) {
                if (markdown.length() > 0) markdown.append(PARAGRAPH_BREAK);
                markdown.append(rendered.markdown());
            }
            pendingBreaks = 0;
            imageBoundary = true;
        }

        private void flushText(boolean includePendingSpace) {
            if (includePendingSpace && pendingSpace && runHasContent) text.append(' ');
            pendingSpace = false;
            if (!text.isEmpty()) {
                run.add(new Block.Text(text.toString()));
                text.setLength(0);
            }
        }

        private void flushRun() {
            flushText(false);
            if (run.isEmpty()) return;
            MaterialMarkdown.Result rendered = MaterialMarkdown.render(List.copyOf(run));
            String separator = imageBoundary ? PARAGRAPH_BREAK
                    : pendingBreaks > 0 ? HARD_BREAK.repeat(pendingBreaks) : "";
            if (!rendered.markdown().isEmpty()) {
                if (markdown.length() > 0) markdown.append(separator);
                markdown.append(rendered.markdown());
            }
            issues.addAll(rendered.issues());
            run.clear();
            text.setLength(0);
            runHasContent = false;
            pendingSpace = false;
            pendingBreaks = 0;
            imageBoundary = false;
        }

        private Bundle finish() {
            flushRun();
            return new Bundle(markdown.toString(), List.copyOf(issues));
        }
    }

    private static final class CellTextBuilder {
        private final List<String> lines = new ArrayList<>();
        private final StringBuilder line = new StringBuilder();
        private boolean pendingSpace;

        private void addText(String value) {
            for (int i = 0; i < value.length(); ) {
                int codePoint = value.codePointAt(i);
                i += Character.charCount(codePoint);
                if (htmlWhitespace(codePoint)) {
                    if (line.length() > 0) pendingSpace = true;
                } else {
                    if (pendingSpace) {
                        line.append(' ');
                        pendingSpace = false;
                    }
                    line.appendCodePoint(codePoint);
                }
            }
        }

        private void lineBreak() {
            lines.add(line.toString());
            line.setLength(0);
            pendingSpace = false;
        }

        private String finish() {
            lines.add(line.toString());
            int first = 0;
            int last = lines.size();
            while (first < last && lines.get(first).isEmpty()) first++;
            while (last > first && lines.get(last - 1).isEmpty()) last--;
            return String.join("\n", lines.subList(first, last));
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid HTML material");
    }
}
