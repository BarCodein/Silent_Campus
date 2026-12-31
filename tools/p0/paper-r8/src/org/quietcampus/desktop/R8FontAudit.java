package org.quietcampus.desktop;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Read-only font-file metadata and coverage audit. It never writes to a font directory. */
final class R8FontAudit {
    record FileInfo(Path path, String fileName, long bytes, String sha256, int os2Weight,
                    String family, String fullName, String postScriptName,
                    boolean javaBold, boolean javaItalic) {
    }

    record Coverage(int eligibleOccurrences, int uniqueEligible, int missingOccurrences,
                    int uniqueMissing, int unresolved, Map<String, Integer> fallbacks) {
    }

    private R8FontAudit() {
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

    /** Register a font in this JVM only; nothing is installed for other processes or users. */
    static Font register(Path path) throws IOException {
        Font font;
        try {
            font = Font.createFont(Font.TRUETYPE_FONT, path.toFile());
        } catch (FontFormatException invalid) {
            throw new IOException("Invalid font file: " + path.getFileName(), invalid);
        }
        boolean registered = GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(font);
        if (!registered) throw new IOException("JVM refused to register " + path.getFileName());
        return font;
    }

    static boolean available(String family) {
        String[] names = GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getAvailableFontFamilyNames(Locale.ENGLISH);
        for (String name : names) if (name.equals(family)) return true;
        return false;
    }

    /** Match PaperFormula.Fonts: only these characters are routed to a requested Han family. */
    static boolean primaryEligible(int point) {
        return Character.UnicodeScript.of(point) == Character.UnicodeScript.HAN
                || Character.UnicodeBlock.of(point) == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION
                || "，。？！：；（）".indexOf(point) >= 0;
    }

    static Coverage coverage(String family, String specimen) {
        var primary = new Font(family, Font.PLAIN, 1);
        var fallback = new R7TextFonts(true, family);
        var seen = new HashSet<Integer>();
        var fallbackCounts = new TreeMap<String, Integer>();
        int total = 0;
        int missing = 0;
        int unresolved = 0;
        int lineStart = 0;
        for (int at = 0; at < specimen.length();) {
            int point = specimen.codePointAt(at);
            if (primaryEligible(point) && !Character.isWhitespace(point)) {
                total++;
                seen.add(point);
                if (!primary.canDisplay(point)) {
                    missing++;
                    try {
                        fallbackCounts.merge(fallback.familyFor(point), 1, Integer::sum);
                    } catch (PaperFormula.LayoutError missingEverywhere) {
                        unresolved++;
                        fallbackCounts.merge("UNRESOLVED", 1, Integer::sum);
                    }
                }
            }
            at += Character.charCount(point);
        }
        return new Coverage(total, seen.size(), missing, uniqueMissing(specimen, primary),
                unresolved, Map.copyOf(fallbackCounts));
    }

    private static int uniqueMissing(String specimen, Font primary) {
        var seen = new HashSet<Integer>();
        for (int at = 0; at < specimen.length();) {
            int point = specimen.codePointAt(at);
            if (primaryEligible(point) && !Character.isWhitespace(point) && !primary.canDisplay(point)) {
                seen.add(point);
            }
            at += Character.charCount(point);
        }
        return seen.size();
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
