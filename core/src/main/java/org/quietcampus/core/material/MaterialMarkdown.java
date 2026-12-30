package org.quietcampus.core.material;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

/**
 * Converts ordered visible fragments into Markdown without interpreting HTML, links, files,
 * images, platform identifiers or control fields. Anything that cannot be represented without
 * loss keeps its content and is marked for local human review.
 */
public final class MaterialMarkdown {
    /** Fixed reasons suitable for local logs; the source text is never part of an issue. */
    public enum Issue {
        EMPTY_MATERIAL,
        EMPTY_TEXT,
        MISSING_IMAGE,
        IMAGE_DESCRIPTION_TOO_SHORT,
        AMBIGUOUS_FORMULA,
        TABLE_MISALIGNED,
        TABLE_CELL_NEWLINE,
        TOO_LONG
    }

    /** The complete Markdown is retained. Review is required whenever at least one issue exists. */
    public record Result(String markdown, List<Issue> issues, boolean requiresReview) {
        public Result {
            if (markdown == null || issues == null) throw new IllegalArgumentException("Invalid material result");
            var normalized = EnumSet.noneOf(Issue.class);
            for (var issue : issues) {
                if (issue == null) throw new IllegalArgumentException("Invalid material result");
                normalized.add(issue);
            }
            issues = List.copyOf(normalized);
            if (requiresReview != !issues.isEmpty()) throw new IllegalArgumentException("Invalid material result");
            if (markdown.isBlank() && issues.isEmpty()) throw new IllegalArgumentException("Invalid material result");
            boolean tooLong = markdown.length() > MAX_MARKDOWN;
            if (issues.contains(Issue.TOO_LONG) != tooLong) {
                throw new IllegalArgumentException("Invalid material result");
            }
        }

        @Override
        public String toString() {
            return "Result[markdownLength=" + markdown.length() + ",issues=" + issues.size()
                    + ",requiresReview=" + requiresReview + "]";
        }
    }

    private static final int MAX_MARKDOWN = 32_000;
    private static final int MIN_IMAGE_DESCRIPTION = 6;
    /** MathJax/KaTeX HTML or navigation hooks are not accepted as inert Markdown material. */
    private static final List<String> FORBIDDEN_COMMANDS = List.of(
            "html", "css", "style", "class", "href", "url", "require", "includegraphics",
            "input", "include", "write", "read", "open", "def", "newcommand", "renewcommand",
            "providecommand", "documentclass", "usepackage", "special", "pdfliteral", "directlua",
            "catcode", "every", "verb", "lstinline", "mintinline");

    private MaterialMarkdown() {
    }

    /**
     * Render the complete ordered material. Consecutive {@link Block.Text} and inline
     * {@link Block.Formula} fragments share one paragraph; use newlines in text for a paragraph
     * break. Block formulas, tables and images always occupy their own Markdown block.
     */
    public static Result render(List<Block> blocks) {
        if (blocks == null) throw new IllegalArgumentException("Invalid material blocks");
        for (var block : blocks) {
            if (block == null) throw new IllegalArgumentException("Invalid material block");
        }

        var issues = EnumSet.noneOf(Issue.class);
        var output = new StringBuilder();
        var inline = new StringBuilder();
        if (blocks.isEmpty()) {
            issues.add(Issue.EMPTY_MATERIAL);
        } else {
            for (var block : blocks) {
                if (block instanceof Block.Text text) {
                    if (isBlank(text.text())) {
                        issues.add(Issue.EMPTY_TEXT);
                    } else {
                        inline.append(escapeText(text.text()));
                    }
                } else if (block instanceof Block.Formula formula) {
                    if (formula.mode() == Block.FormulaMode.INLINE) {
                        if (isAmbiguousFormula(formula.latex(), true)) {
                            flush(output, inline);
                            issues.add(Issue.AMBIGUOUS_FORMULA);
                            appendBlock(output, formulaFallback(formula));
                        } else {
                            inline.append('$').append(formula.latex()).append('$');
                        }
                    } else {
                        flush(output, inline);
                        if (isAmbiguousFormula(formula.latex(), false)) {
                            issues.add(Issue.AMBIGUOUS_FORMULA);
                            appendBlock(output, formulaFallback(formula));
                        } else {
                            appendBlock(output, "$$\n" + formula.latex() + "\n$$");
                        }
                    }
                } else if (block instanceof Block.Table table) {
                    flush(output, inline);
                    appendBlock(output, renderTable(table, issues));
                } else if (block instanceof Block.Image image) {
                    flush(output, inline);
                    appendBlock(output, renderImage(image, issues));
                } else {
                    throw new IllegalArgumentException("Invalid material block");
                }
            }
        }
        flush(output, inline);

        String markdown = output.toString();
        if (markdown.length() > MAX_MARKDOWN) issues.add(Issue.TOO_LONG);
        return new Result(markdown, List.copyOf(issues), !issues.isEmpty());
    }

    private static String renderImage(Block.Image image, EnumSet<Issue> issues) {
        String description = image.description();
        if (isBlank(description)) {
            issues.add(Issue.MISSING_IMAGE);
            return "【需人工复核：图示缺失，需补充本地图片的替代描述】";
        }
        String stripped = description.strip();
        String escaped = escapeText(description);
        if (stripped.codePointCount(0, stripped.length()) < MIN_IMAGE_DESCRIPTION) {
            issues.add(Issue.IMAGE_DESCRIPTION_TOO_SHORT);
            return "【需人工复核：图注不足，需补充可核对的图示替代描述】\n\n图示（现有替代文字）：" + escaped;
        }
        return "图示（替代文字）：" + escaped;
    }

    private static String renderTable(Block.Table table, EnumSet<Issue> issues) {
        boolean newline = containsNewline(table.headers());
        for (var row : table.rows()) newline |= containsNewline(row);
        boolean misaligned = table.headers().isEmpty();
        for (var row : table.rows()) misaligned |= row.size() != table.headers().size();
        if (newline) issues.add(Issue.TABLE_CELL_NEWLINE);
        if (misaligned) issues.add(Issue.TABLE_MISALIGNED);

        if (!newline && !misaligned) {
            var markdown = new StringBuilder();
            appendTableRow(markdown, table.headers());
            markdown.append("\n|");
            for (int i = 0; i < table.headers().size(); i++) markdown.append(" --- |");
            for (var row : table.rows()) {
                markdown.append('\n');
                appendTableRow(markdown, row);
            }
            return markdown.toString();
        }

        var fallback = new StringBuilder();
        if (misaligned) {
            fallback.append("【需人工复核：表格列数不一致，无法无歧义转为 Markdown】");
        }
        if (newline) {
            if (fallback.length() > 0) fallback.append('\n');
            fallback.append("【需人工复核：表格单元格含换行，无法无损转为 Markdown】");
        }
        fallback.append("\n\n").append(fenced("text", tableFallback(table)));
        return fallback.toString();
    }

    private static void appendTableRow(StringBuilder markdown, List<String> cells) {
        markdown.append('|');
        for (var cell : cells) markdown.append(' ').append(escapeCell(cell)).append(" |");
    }

    private static String tableFallback(Block.Table table) {
        var fallback = new StringBuilder();
        if (table.headers().isEmpty()) {
            fallback.append("表头：无\n");
        } else {
            fallback.append("表头\n");
            for (int i = 0; i < table.headers().size(); i++) {
                fallback.append("列 ").append(i + 1).append('：').append(table.headers().get(i)).append('\n');
            }
        }
        for (int rowIndex = 0; rowIndex < table.rows().size(); rowIndex++) {
            fallback.append("行 ").append(rowIndex + 1).append('\n');
            var row = table.rows().get(rowIndex);
            for (int column = 0; column < row.size(); column++) {
                fallback.append("列 ").append(column + 1).append('：').append(row.get(column)).append('\n');
            }
        }
        return fallback.toString();
    }

    private static boolean containsNewline(List<String> cells) {
        return cells.stream().anyMatch(cell -> cell.indexOf('\n') >= 0);
    }

    private static String formulaFallback(Block.Formula formula) {
        String mode = formula.mode() == Block.FormulaMode.INLINE ? "行内公式" : "块级公式";
        return "【需人工复核：" + mode + "无法无歧义转为 Markdown】\n\n"
                + fenced("text", formula.latex());
    }

    /** A dynamic fence keeps arbitrary source inert, including source that itself contains fences. */
    private static String fenced(String language, String text) {
        int longest = 0;
        int current = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '`') {
                current++;
                longest = Math.max(longest, current);
            } else {
                current = 0;
            }
        }
        String fence = "`".repeat(Math.max(3, longest + 1));
        return fence + language + "\n" + text + (text.endsWith("\n") ? "" : "\n") + fence;
    }

    private static boolean isAmbiguousFormula(String latex, boolean inline) {
        if (isBlank(latex)) return true;
        if (inline && latex.indexOf('\n') >= 0) return true;
        if (latex.codePoints().anyMatch(c -> c == '$' || c == '`' || c == '<' || c == '>')) return true;

        int depth = 0;
        var environments = new ArrayDeque<String>();
        for (int i = 0; i < latex.length(); ) {
            char c = latex.charAt(i);
            if (c == '\\') {
                if (i + 1 >= latex.length()) return true;
                char next = latex.charAt(i + 1);
                if (next == '\\') {
                    i += 2;
                    continue;
                }
                if (!isAsciiLetter(next)) {
                    // An escaped character such as \{, \%, \# or a control space is literal.
                    i += 2;
                    continue;
                }
                int start = i + 1;
                int end = start;
                while (end < latex.length() && isAsciiLetter(latex.charAt(end))) end++;
                String command = latex.substring(start, end);
                if (end < latex.length() && latex.charAt(end) == '*') {
                    command += "*";
                    end++;
                }
                String bare = command.endsWith("*") ? command.substring(0, command.length() - 1) : command;
                String lower = bare.toLowerCase(Locale.ROOT);
                for (var prefix : FORBIDDEN_COMMANDS) {
                    if (lower.startsWith(prefix)) return true;
                }
                if (bare.equals("begin") || bare.equals("end")) {
                    int open = end;
                    while (open < latex.length()
                            && (latex.charAt(open) == ' ' || latex.charAt(open) == '\t')) open++;
                    if (open >= latex.length() || latex.charAt(open) != '{') return true;
                    int close = latex.indexOf('}', open + 1);
                    if (close < 0) return true;
                    String environment = latex.substring(open + 1, close);
                    boolean invalidName = environment.isEmpty() || !environment.codePoints().allMatch(ch ->
                            (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z')
                                    || (ch >= '0' && ch <= '9') || ch == '*');
                    if (invalidName) return true;
                    if (bare.equals("begin")) {
                        environments.push(environment);
                    } else if (environments.isEmpty() || !environments.pop().equals(environment)) {
                        return true;
                    }
                    i = close + 1;
                    continue;
                }
                i = end;
                continue;
            }
            switch (c) {
                case '{' -> depth++;
                case '}' -> {
                    if (depth == 0) return true;
                    depth--;
                }
                // These are TeX comments or macro parameter markers, not unambiguous literals.
                case '%', '#' -> {
                    return true;
                }
                default -> {
                }
            }
            i++;
        }
        return depth != 0 || !environments.isEmpty();
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    private static void flush(StringBuilder output, StringBuilder inline) {
        if (inline.isEmpty()) return;
        appendBlock(output, inline.toString());
        inline.setLength(0);
    }

    private static void appendBlock(StringBuilder output, String block) {
        if (block.isEmpty()) return;
        if (output.length() > 0) {
            if (output.charAt(output.length() - 1) != '\n'
                    || output.length() == 1
                    || output.charAt(output.length() - 2) != '\n') {
                output.append(output.charAt(output.length() - 1) == '\n' ? "\n" : "\n\n");
            }
        }
        output.append(block);
    }

    /**
     * Escape only characters that can change Markdown structure. HTML-significant characters
     * become entities, while links, headings, emphasis, code, tables and math delimiters are
     * backslash-escaped. Lines that would become an indented code block or a list/thematic-break
     * marker are guarded without dropping their visible characters.
     */
    private static String escapeText(String text) {
        var escaped = new StringBuilder(text.length());
        int start = 0;
        while (true) {
            int end = text.indexOf('\n', start);
            if (end < 0) end = text.length();
            appendEscapedLine(escaped, text, start, end);
            if (end == text.length()) break;
            escaped.append('\n');
            start = end + 1;
        }
        return escaped.toString();
    }

    private static void appendEscapedLine(StringBuilder target, String text, int start, int end) {
        int column = 0;
        for (int i = start; i < end; i++) {
            char c = text.charAt(i);
            if (c == ' ') {
                column++;
            } else if (c == '\t') {
                column += 4 - column % 4;
            } else {
                break;
            }
            if (column >= 4) break;
        }
        boolean guardedIndent = column >= 4;
        if (guardedIndent) {
            char first = text.charAt(start);
            target.append(first == '\t' ? "&#9;" : "&#32;");
            start++;
        }
        int marker = start;
        while (marker < end && isAsciiSpaceOrTab(text.charAt(marker))) marker++;
        int escapeAt = -1;
        if (!guardedIndent && marker < end) escapeAt = blockMarkerEscape(text, marker, end);
        for (int i = start; i < end; i++) {
            if (i == escapeAt) target.append('\\');
            appendEscapedChar(target, text.charAt(i));
        }
    }

    private static int blockMarkerEscape(String text, int at, int end) {
        char first = text.charAt(at);
        if (first == '-' && (lineHasOnly(text, at, end, '-') || at + 1 == end
                || isAsciiSpaceOrTab(text.charAt(at + 1)))) {
            return at;
        }
        if (first == '+' && (at + 1 == end || isAsciiSpaceOrTab(text.charAt(at + 1)))) return at;
        if (first == '=' && lineHasOnly(text, at, end, '=')) return at;
        if (first >= '0' && first <= '9') {
            int separator = at;
            while (separator < end && text.charAt(separator) >= '0' && text.charAt(separator) <= '9') {
                separator++;
            }
            if (separator < end && (text.charAt(separator) == '.' || text.charAt(separator) == ')')
                    && (separator + 1 == end || isAsciiSpaceOrTab(text.charAt(separator + 1)))) {
                return separator;
            }
        }
        return -1;
    }

    private static boolean lineHasOnly(String text, int start, int end, char signal) {
        boolean found = false;
        for (int i = start; i < end; i++) {
            char c = text.charAt(i);
            if (c == signal) {
                found = true;
            } else if (!isAsciiSpaceOrTab(c)) {
                return false;
            }
        }
        return found;
    }

    /** Preserve leading/trailing cell whitespace because Markdown table parsing trims it. */
    private static String escapeCell(String cell) {
        int leading = 0;
        while (leading < cell.length() && isAsciiSpaceOrTab(cell.charAt(leading))) leading++;
        int trailing = cell.length();
        while (trailing > leading && isAsciiSpaceOrTab(cell.charAt(trailing - 1))) trailing--;
        var escaped = new StringBuilder(cell.length());
        for (int i = 0; i < cell.length(); i++) {
            char c = cell.charAt(i);
            if (i < leading || i >= trailing) {
                if (c == ' ') {
                    escaped.append("&#32;");
                } else if (c == '\t') {
                    escaped.append("&#9;");
                } else {
                    appendEscapedChar(escaped, c);
                }
            } else {
                appendEscapedChar(escaped, c);
            }
        }
        return escaped.toString();
    }

    private static void appendEscapedChar(StringBuilder target, char c) {
        switch (c) {
            case '&' -> target.append("&amp;");
            case '<' -> target.append("&lt;");
            case '>' -> target.append("&gt;");
            case '\\', '`', '*', '_', '[', ']', '#', '~', '|', '$' -> {
                target.append('\\').append(c);
            }
            default -> target.append(c);
        }
    }

    private static boolean isAsciiSpaceOrTab(char c) {
        return c == ' ' || c == '\t';
    }

    private static boolean isBlank(String text) {
        return text.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c));
    }
}
