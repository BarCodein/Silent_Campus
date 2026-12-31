package org.quietcampus.desktop;

import org.quietcampus.desktop.WorkspaceStudy.Draft;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Font-file metadata and exact prose coverage for round nine. No font is modified. */
final class R9FontAudit {
    record FileInfo(Path path, String fileName, long bytes, String sha256, int os2Weight,
                    String family, String fullName, String postScriptName,
                    boolean javaBold, boolean javaItalic) {
    }

    record Coverage(int total, int unique, int missingOccurrences, int uniqueMissing,
                    int unresolved, Map<String, Integer> fallbacks, String missingCodepoints) {
    }

    private R9FontAudit() {
    }

    static FileInfo inspect(Path path) throws IOException {
        byte[] bytes = Files.readAllBytes(path);
        int weight = os2Weight(bytes);
        Font font;
        try {
            font = Font.createFont(Font.TRUETYPE_FONT, path.toFile());
        } catch (FontFormatException invalid) {
            throw new IOException("Invalid font file: " + path.getFileName(), invalid);
        }
        return new FileInfo(path.toAbsolutePath().normalize(), path.getFileName().toString(),
                bytes.length, sha256(bytes), weight, font.getFamily(Locale.ENGLISH),
                font.getFontName(Locale.ENGLISH), font.getPSName(), font.isBold(), font.isItalic());
    }

    static Font register(Path path) throws IOException {
        Font font;
        try {
            font = Font.createFont(Font.TRUETYPE_FONT, path.toFile());
        } catch (FontFormatException invalid) {
            throw new IOException("Invalid font file: " + path.getFileName(), invalid);
        }
        if (!GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(font)) {
            throw new IOException("JVM refused to register " + path.getFileName());
        }
        return font;
    }

    static boolean available(String family) {
        for (String name : GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getAvailableFontFamilyNames(Locale.ENGLISH)) {
            if (name.equals(family)) return true;
        }
        return false;
    }

    /**
     * Prose characters actually routed through the primary body font: title and
     * ordinary body text, with Markdown markers, display formulas, inline formula
     * sources and list markers removed. The ideographic space used in the title is
     * kept so a missing spacing glyph is visible in the audit.
     */
    static String proseSpecimen(Draft draft) {
        var text = new StringBuilder(draft.title()).append('\n');
        boolean display = false;
        for (String raw : draft.body().replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
            String line = raw.strip();
            if (line.equals("$$") || line.equals("\\[")) {
                display = !display;
                continue;
            }
            if (display) continue;
            if (line.startsWith("$$") || line.startsWith("\\[")) continue;
            if (line.isEmpty()) {
                text.append('\n');
                continue;
            }
            if (line.startsWith("## ") || line.startsWith("# ")) {
                line = line.substring(line.indexOf(' ') + 1);
            }
            if (line.startsWith("- ")) line = "• " + line.substring(2);
            var prose = new StringBuilder();
            for (int i = 0; i < line.length(); ) {
                int point = line.codePointAt(i);
                if (point == '\\' && i + 1 < line.length() && line.charAt(i + 1) == '$') {
                    prose.append('$');
                    i += 2;
                } else if (point == '$') {
                    i++;
                    while (i < line.length()) {
                        if (line.charAt(i) == '\\' && i + 1 < line.length() && line.charAt(i + 1) == '$') {
                            i += 2;
                        } else if (line.charAt(i) == '$') {
                            i++;
                            break;
                        } else {
                            i++;
                        }
                    }
                } else {
                    prose.appendCodePoint(point);
                    i += Character.charCount(point);
                }
            }
            text.append(prose).append('\n');
        }
        return text.toString();
    }

    static Coverage coverage(String family, String specimen) {
        return measure(family, specimen, new R9TextFonts(true, family), false);
    }

    /** Coverage/fallback exactly as the frozen-layout swap renderer resolves it. */
    static Coverage swappedCoverage(String layoutFamily, String displayFamily, String specimen) {
        return measure(displayFamily, specimen,
                new R9TextFonts(true, layoutFamily, displayFamily), true);
    }

    private static Coverage measure(String family, String specimen, R9TextFonts fallback,
                                    boolean swapped) {
        var primary = new Font(family, Font.PLAIN, 1);
        var seen = new HashSet<Integer>();
        var fallbackCounts = new TreeMap<String, Integer>();
        var missingPoints = new HashSet<Integer>();
        int total = 0;
        int missing = 0;
        int unresolved = 0;
        for (int at = 0; at < specimen.length(); ) {
            int point = specimen.codePointAt(at);
            if (counted(point)) {
                total++;
                seen.add(point);
                if (!primary.canDisplay(point)) {
                    missing++;
                    missingPoints.add(point);
                    try {
                        String chosen = swapped ? fallback.displayFamilyFor(point) : fallback.familyFor(point);
                        fallbackCounts.merge(chosen, 1, Integer::sum);
                    } catch (PaperFormula.LayoutError unavailable) {
                        unresolved++;
                        fallbackCounts.merge("UNRESOLVED", 1, Integer::sum);
                    }
                }
            }
            at += Character.charCount(point);
        }
        var points = missingPoints.stream().sorted()
                .map(point -> String.format(Locale.ROOT, "U+%04X", point))
                .toList();
        return new Coverage(total, seen.size(), missing, missingPoints.size(), unresolved,
                Map.copyOf(fallbackCounts), String.join(",", points));
    }

    private static boolean counted(int point) {
        if (Character.isISOControl(point)) return false;
        return point != ' ' && point != '\n' && point != '\r' && point != '\t';
    }

    private static int os2Weight(byte[] bytes) throws IOException {
        if (bytes.length < 12) throw new IOException("Font file is too short");
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        int sfnt = buffer.getInt(0);
        if (sfnt != 0x00010000 && sfnt != 0x4F54544F && sfnt != 0x74727565) {
            throw new IOException("Unsupported sfnt signature for OS/2 audit");
        }
        int tables = Short.toUnsignedInt(buffer.getShort(4));
        for (int index = 0; index < tables; index++) {
            int entry = 12 + index * 16;
            if (entry + 16 > bytes.length) throw new IOException("Truncated table directory");
            String tag = new String(bytes, entry, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
            int offset = buffer.getInt(entry + 8);
            if (offset < 0 || offset + 6 > bytes.length) throw new IOException("Invalid table offset");
            if (tag.equals("OS/2")) return Short.toUnsignedInt(buffer.getShort(offset + 4));
        }
        return -1;
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
                    .toUpperCase(Locale.ROOT);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }
}
