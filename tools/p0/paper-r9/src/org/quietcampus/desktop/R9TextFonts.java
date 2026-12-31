package org.quietcampus.desktop;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Round-nine extension of R7TextFonts. Whole-glyph and line random values keep
 * their previous keys and order; an optional raster deformation is added inside
 * each Han glyph. With ink disabled this takes the exact R7 drawing path.
 */
final class R9TextFonts {
    private static final FontRenderContext METRICS = new FontRenderContext(null, true, true);
    private static final List<String> PEN_ORDER = List.of(
            "Segoe Print", "STXingkai", "KaiTi", "STKaiti", "Cambria Math",
            "Noto Sans CJK SC", "Microsoft YaHei", Font.SERIF);
    private static final List<String> PRINT_ORDER = List.of(
            "Cambria", "Microsoft YaHei", "Noto Sans CJK SC", "Cambria Math", Font.SERIF);
    private final List<Font> faces;
    private final List<String> families;
    private final List<Font> displayFaces;
    private final boolean swapped;

    R9TextFonts(boolean pen, String primaryFamily) {
        this(pen, primaryFamily, null);
    }

    R9TextFonts(boolean pen, String primaryFamily, String displayFamily) {
        var available = Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getAvailableFontFamilyNames(Locale.ENGLISH));
        var order = new ArrayList<String>();
        if (primaryFamily != null && available.contains(primaryFamily)) order.add(primaryFamily);
        for (var name : pen ? PEN_ORDER : PRINT_ORDER) {
            if (available.contains(name) && !order.contains(name)) order.add(name);
        }
        faces = order.stream().map(name -> new Font(name, Font.PLAIN, 1)).toList();
        families = faces.stream().map(font -> font.getFamily(Locale.ENGLISH)).toList();
        if (displayFamily != null && !available.contains(displayFamily)) {
            throw new PaperFormula.LayoutError("显示字族未注册：" + displayFamily);
        }
        var draw = new ArrayList<Font>();
        if (displayFamily != null) draw.add(new Font(displayFamily, Font.PLAIN, 1));
        for (var face : faces) {
            if (displayFamily == null || !face.getFamily(Locale.ENGLISH).equals(displayFamily)) {
                draw.add(face);
            }
        }
        displayFaces = List.copyOf(draw);
        swapped = displayFamily != null;
    }

    private int chooseIndex(int point) {
        for (int index = 0; index < faces.size(); index++) {
            if (faces.get(index).canDisplay(point)) return index;
        }
        throw new PaperFormula.LayoutError("本机缺少所需字形 U+"
                + Integer.toHexString(point).toUpperCase(Locale.ROOT) + "，请更换文字或字体。");
    }

    String familyFor(int point) {
        return families.get(chooseIndex(point));
    }

    String displayFamilyFor(int point) {
        return displayFaces.get(displayIndex(point)).getFamily(Locale.ENGLISH);
    }

    private int displayIndex(int point) {
        for (int index = 0; index < displayFaces.size(); index++) {
            if (displayFaces.get(index).canDisplay(point)) return index;
        }
        throw new PaperFormula.LayoutError("本机缺少所需字形 U+"
                + Integer.toHexString(point).toUpperCase(Locale.ROOT) + "，请更换文字或字体。");
    }

    PaperFormula.Box text(String value, double size) {
        if (value.isEmpty()) throw new PaperFormula.LayoutError("公式中有空白内容。");
        var parts = new ArrayList<PaperFormula.Box>();
        int from = 0;
        while (from < value.length()) {
            var font = faces.get(chooseIndex(value.codePointAt(from)));
            int end = from + Character.charCount(value.codePointAt(from));
            while (end < value.length() && faces.get(chooseIndex(value.codePointAt(end))) == font) {
                end += Character.charCount(value.codePointAt(end));
            }
            var layout = new TextLayout(value.substring(from, end), font.deriveFont((float) size), METRICS);
            var bounds = layout.getBounds();
            double pad = Math.max(0, -bounds.getMinX());
            double width = Math.max(layout.getAdvance(), bounds.getMaxX()) + pad;
            parts.add(new PaperFormula.Box(width, Math.max(size * .64, -bounds.getMinY()),
                    Math.max(size * .12, bounds.getMaxY()),
                    (g, x, base) -> layout.draw(g, (float) (x + pad), (float) base)));
            from = end;
        }
        return row(parts);
    }

    PaperFormula.Box jittered(String value, double size, R7Style style, String stableId,
                             int charOffset, R9InkStyle ink) {
        PaperFormula.Box base = text(value, size);
        if (value.isBlank() || (!style.bodyGlyphs() && !ink.enabled() && !swapped)) return base;
        var glyphs = new ArrayList<Glyph>();
        double naturalWidth = 0;
        int from = 0;
        int index = 0;
        while (from < value.length()) {
            int point = value.codePointAt(from);
            int end = from + Character.charCount(point);
            while (end < value.length()
                    && Character.getType(value.codePointAt(end)) == Character.NON_SPACING_MARK) {
                end += Character.charCount(value.codePointAt(end));
            }
            var font = faces.get(chooseIndex(point));
            var layout = new TextLayout(value.substring(from, end), font.deriveFont((float) size), METRICS);
            var bounds = layout.getBounds();
            double pad = Math.max(0, -bounds.getMinX());
            double width = Math.max(layout.getAdvance(), bounds.getMaxX()) + pad;
            double above = Math.max(size * .64, -bounds.getMinY());
            double below = Math.max(size * .12, bounds.getMaxY());
            PaperFormula.Box box;
            if (!swapped) {
                box = new PaperFormula.Box(width, above, below,
                        (g, x, baseLine) -> layout.draw(g, (float) (x + pad), (float) baseLine));
            } else {
                var displayFont = displayFaces.get(displayIndex(point));
                var displayLayout = new TextLayout(value.substring(from, end),
                        displayFont.deriveFont((float) size), METRICS);
                var displayBounds = displayLayout.getBounds();
                double displayPad = Math.max(0, -displayBounds.getMinX());
                double displayWidth = Math.max(displayLayout.getAdvance(), displayBounds.getMaxX()) + displayPad;
                final double shift = (width - displayWidth) / 2;
                box = new PaperFormula.Box(width, above, below,
                        (g, x, baseLine) -> displayLayout.draw(g,
                                (float) (x + shift + displayPad), (float) baseLine));
            }
            boolean space = Character.isWhitespace(point);
            double dx = 0;
            double dy = 0;
            double angle = 0;
            double scale = 1;
            if (style.bodyGlyphs()) {
                var random = R7Seed.random(style.seed(), "glyph", stableId, charOffset + index, point);
                dx = space ? 0 : R7Seed.signed(random, R7Style.BODY_DX);
                dy = space ? 0 : R7Seed.signed(random, R7Style.BODY_DY);
                angle = space ? 0 : Math.toRadians(R7Seed.signed(random, R7Style.BODY_ROTATION_DEGREES));
                scale = space ? 1 : 1 + R7Seed.signed(random, R7Style.BODY_SCALE);
            }
            boolean han = Character.UnicodeScript.of(point) == Character.UnicodeScript.HAN;
            R9InkStyle glyphInk = ink.enabled() && han ? ink : R9InkStyle.off(ink.seed());
            glyphs.add(new Glyph(box, dx, dy, angle, scale, size, point, stableId,
                    charOffset + index, glyphInk));
            naturalWidth += width;
            from = end;
            index++;
        }
        double advanceScale = naturalWidth <= 0 ? 1 : base.width() / naturalWidth;
        double scaleX = advanceScale;
        return new PaperFormula.Box(base.width(), base.above(), base.below(), (g, x, baseline) -> {
            double pen = x;
            for (var glyph : glyphs) {
                drawGlyph(g, glyph, pen, baseline);
                pen += glyph.box().width() * scaleX;
            }
        });
    }

    private static void drawGlyph(Graphics2D graphics, Glyph glyph, double pen, double baseline) {
        var box = glyph.box();
        var copy = (Graphics2D) graphics.create();
        try {
            double cx = pen + box.width() / 2 + glyph.dx();
            double cy = baseline + glyph.dy() + (box.below() - box.above()) / 2;
            copy.translate(cx, cy);
            copy.rotate(glyph.angle());
            copy.scale(glyph.scale(), glyph.scale());
            copy.translate(-box.width() / 2, (box.above() - box.below()) / 2);
            if (glyph.ink().enabled()) {
                R9GlyphWarp.paint(copy, box, glyph.size(), glyph.ink(), glyph.stableId(),
                        glyph.instanceIndex(), glyph.codePoint());
            } else {
                box.paint(copy, 0, 0);
            }
        } finally {
            copy.dispose();
        }
    }

    private static PaperFormula.Box row(List<PaperFormula.Box> parts) {
        if (parts.isEmpty()) throw new PaperFormula.LayoutError("公式或花括号内没有内容。");
        if (parts.size() == 1) return parts.getFirst();
        var copy = List.copyOf(parts);
        return new PaperFormula.Box(copy.stream().mapToDouble(PaperFormula.Box::width).sum(),
                copy.stream().mapToDouble(PaperFormula.Box::above).max().orElseThrow(),
                copy.stream().mapToDouble(PaperFormula.Box::below).max().orElseThrow(),
                (g, start, y) -> {
                    double x = start;
                    for (var box : copy) {
                        box.paint(g, x, y);
                        x += box.width();
                    }
                });
    }

    private record Glyph(PaperFormula.Box box, double dx, double dy, double angle, double scale,
                         double size, int codePoint, String stableId, int instanceIndex,
                         R9InkStyle ink) {
    }
}
