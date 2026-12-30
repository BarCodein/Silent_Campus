package org.quietcampus.core.material;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * One visible material fragment. A block never carries a platform identifier, URL, file path,
 * selector, action or control field. The caller keeps such bindings locally.
 */
public sealed interface Block {
    /** Inline formulas stay with adjacent text; block formulas occupy their own Markdown block. */
    enum FormulaMode { INLINE, BLOCK }

    /**
     * Literal visible text. Newlines and tabs are allowed; other control and invisible format
     * characters are rejected. Empty or whitespace-only text is rejected only when rendered.
     */
    record Text(String text) implements Block {
        public Text {
            visible(text, "Invalid material text");
        }

        @Override
        public String toString() {
            return "Text[length=" + text.length() + "]";
        }
    }

    /**
     * LaTeX source for a formula. Rendering is responsible for deciding whether the source can be
     * placed unambiguously in Markdown; the record itself does not execute or resolve formulas.
     */
    record Formula(String latex, FormulaMode mode) implements Block {
        public Formula {
            visible(latex, "Invalid material formula");
            if (mode == null) throw new IllegalArgumentException("Invalid material formula");
        }

        @Override
        public String toString() {
            return "Formula[mode=" + mode + ",length=" + latex.length() + "]";
        }
    }

    /**
     * A table in display order. Ragged rows, an empty header and cell newlines are retained so
     * the renderer can report them without dropping material or silently guessing a layout.
     */
    record Table(List<String> headers, List<List<String>> rows) implements Block {
        public Table {
            headers = cells(headers);
            if (rows == null) throw new IllegalArgumentException("Invalid material table");
            var copied = new ArrayList<List<String>>(rows.size());
            for (var row : rows) copied.add(cells(row));
            rows = List.copyOf(copied);
        }

        @Override
        public String toString() {
            return "Table[columns=" + headers.size() + ",rows=" + rows.size() + "]";
        }
    }

    /**
     * Local image replacement text. A blank description denotes a missing image. No image bytes,
     * path, link or HTML are part of this block.
     */
    record Image(String description) implements Block {
        public Image {
            visible(description, "Invalid material image");
        }

        @Override
        public String toString() {
            return "Image[descriptionLength=" + description.length() + "]";
        }
    }

    private static List<String> cells(List<String> values) {
        if (values == null) throw new IllegalArgumentException("Invalid material table");
        var copied = new ArrayList<String>(values.size());
        for (var value : values) {
            if (value == null) throw new IllegalArgumentException("Invalid material table");
            visible(value, "Invalid material table");
            copied.add(value);
        }
        return List.copyOf(copied);
    }

    private static void visible(String value, String message) {
        if (value == null || !StandardCharsets.UTF_8.newEncoder().canEncode(value)) {
            throw new IllegalArgumentException(message);
        }
        boolean safe = value.codePoints().allMatch(c -> switch (Character.getType(c)) {
            case Character.CONTROL -> c == '\n' || c == '\t';
            case Character.FORMAT, Character.SURROGATE, Character.LINE_SEPARATOR,
                 Character.PARAGRAPH_SEPARATOR -> false;
            default -> true;
        });
        if (!safe) throw new IllegalArgumentException(message);
    }
}
