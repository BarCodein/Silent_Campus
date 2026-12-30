package org.quietcampus.core.material.html;

import org.quietcampus.core.material.MaterialMarkdown;

/**
 * Converts one already-located visible HTML fragment into the existing material representation.
 * It performs no file, image, browser or network access and never emits an attribute or URL.
 *
 * <p>Supported structure: {@code p}, {@code div}, {@code br}, flat {@code ul}/{@code ol} with
 * inline {@code li}, transparent inline formatting, {@code a} (only its visible label; href is
 * ignored), {@code img} (only a reliable {@code alt}; src is ignored), {@code sup}/{@code sub},
 * simple tables with an explicit header row, and strict character references. Explicit LaTeX is
 * read from {@code data-latex} on {@code span} (inline) or {@code div} (block); the element's
 * children are treated as an auxiliary visible layer and are not repeated. Any unknown tag,
 * attribute, entity, malformed/truncated structure, script, hidden content, event attribute,
 * merged cell or unknown math structure is rejected without exposing the source text.
 * Input is limited to 65,536 UTF-16 units, nesting to 32 elements and structure to 2,000 elements.
 */
public final class HtmlMaterial {
    private static final String INVALID = "Invalid HTML material";

    private HtmlMaterial() {
    }

    /**
     * Parse and convert one stem or option fragment. Structural problems, unknown elements,
     * entities or attributes are rejected with a fixed exception that contains no source text.
     * Missing or unreliable image descriptions use the existing review issues.
     */
    public static MaterialMarkdown.Result render(String html) {
        try {
            return HtmlConverter.convert(html);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException(INVALID);
        }
    }
}
