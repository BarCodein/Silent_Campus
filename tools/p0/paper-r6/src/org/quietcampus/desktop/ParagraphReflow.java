package org.quietcampus.desktop;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Joins ordinary Markdown soft line breaks inside a paragraph while leaving
 * blank lines, existing block syntax and display formulas untouched.
 *
 * <p>This is a deliberately bounded experiment for the paper renderer's
 * supported subset, not a general Markdown parser. It never removes a
 * non-whitespace character. Joining suppresses spaces only inside CJK runs
 * and around wide punctuation; other boundaries receive one ordinary space.
 */
final class ParagraphReflow {
    record Result(String body, int paragraphs, int proseLines, int joinedBreaks) {}

    private static final Pattern ATX = Pattern.compile("^#{1,6}(?:\\s|$)");
    private static final Pattern ORDERED = Pattern.compile("^\\d{1,9}[.)](?:\\s|$)");
    private static final Pattern THEMATIC = Pattern.compile(
            "^(?:(?:\\*\\s*){3,}|(?:-\\s*){3,}|(?:_\\s*){3,})$");
    private static final String CLOSING = ",.;:!?%)]}，。；：！？、）》】」』”’…";
    private static final String OPENING = "'([{“‘（《【「『";

    private ParagraphReflow() {}

    static Result apply(String source) {
        String[] lines = source.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        var output = new ArrayList<String>();
        var paragraph = new ArrayList<String>();
        int paragraphs = 0;
        int proseLines = 0;
        int joined = 0;
        int i = 0;
        while (i < lines.length) {
            String raw = lines[i];
            String trimmed = raw.strip();
            if (trimmed.isEmpty()) {
                flush(paragraph, output);
                output.add("");
                i++;
                continue;
            }
            if (trimmed.equals("$$") || trimmed.equals("\\[")) {
                flush(paragraph, output);
                String end = trimmed.equals("$$") ? "$$" : "\\]";
                output.add(raw.stripTrailing());
                i++;
                while (i < lines.length) {
                    output.add(lines[i].stripTrailing());
                    boolean closed = lines[i].strip().equals(end);
                    i++;
                    if (closed) break;
                }
                continue;
            }
            if (isBlock(raw, trimmed)) {
                flush(paragraph, output);
                output.add(raw.stripTrailing());
                i++;
                continue;
            }
            if (paragraph.isEmpty()) paragraphs++;
            else joined++;
            proseLines++;
            paragraph.add(trimmed);
            i++;
            if (raw.endsWith("  ") || trimmed.endsWith("\\")) {
                flush(paragraph, output);
            }
        }
        flush(paragraph, output);
        return new Result(String.join("\n", output), paragraphs, proseLines, joined);
    }

    private static void flush(List<String> paragraph, List<String> output) {
        if (paragraph.isEmpty()) return;
        String joined = paragraph.getFirst();
        for (int i = 1; i < paragraph.size(); i++) joined = softJoin(joined, paragraph.get(i));
        output.add(joined);
        paragraph.clear();
    }

    private static String softJoin(String left, String right) {
        int before = left.codePointBefore(left.length());
        int after = right.codePointAt(0);
        boolean glue = wide(before) && wide(after)
                || widePunctuation(before) || widePunctuation(after)
                || CLOSING.indexOf(after) >= 0 || OPENING.indexOf(before) >= 0;
        return left + (glue ? "" : " ") + right;
    }

    private static boolean isBlock(String raw, String trimmed) {
        if (raw.startsWith("    ") || raw.startsWith("\t")) return true;
        if (ATX.matcher(trimmed).find() || ORDERED.matcher(trimmed).find()
                || THEMATIC.matcher(trimmed).matches()) return true;
        return trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ")
                || trimmed.startsWith(">") || trimmed.startsWith("```") || trimmed.startsWith("~~~")
                || trimmed.startsWith("$$") || trimmed.startsWith("\\[")
                || trimmed.startsWith("<") || trimmed.startsWith("|");
    }

    private static boolean wide(int codePoint) {
        return codePoint >= 0x2E80 && codePoint <= 0x9FFF
                || codePoint >= 0xAC00 && codePoint <= 0xD7AF
                || codePoint >= 0xF900 && codePoint <= 0xFAFF
                || codePoint >= 0xFF00 && codePoint <= 0xFFEF
                || codePoint >= 0x20000 && codePoint <= 0x3FFFF;
    }

    private static boolean widePunctuation(int codePoint) {
        if (!wide(codePoint)) return false;
        int type = Character.getType(codePoint);
        return type == Character.OTHER_PUNCTUATION || type == Character.START_PUNCTUATION
                || type == Character.END_PUNCTUATION || type == Character.INITIAL_QUOTE_PUNCTUATION
                || type == Character.FINAL_QUOTE_PUNCTUATION || type == Character.DASH_PUNCTUATION;
    }
}
