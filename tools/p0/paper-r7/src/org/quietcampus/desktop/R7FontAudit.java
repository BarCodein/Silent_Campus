package org.quietcampus.desktop;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Fixed allow-list font registry audit. No filesystem font-directory scan. */
final class R7FontAudit {
    static final List<String> CANDIDATES = List.of(
            "Segoe Print", "Segoe Script", "STXingkai", "STXinwei", "KaiTi", "STKaiti",
            "FangSong", "STFangsong", "SimSun", "SimHei", "YouYuan", "LiSu",
            "Microsoft YaHei", "DengXian", "Noto Sans CJK SC", "Noto Serif CJK SC",
            "Cambria Math", "Cambria", "MS Gothic", "Arial", "Times New Roman");
    private static final String[] CATEGORIES = {
            "cjk", "latin", "digits", "punctuation", "greek", "math", "brackets", "other"};

    record Availability(String family, boolean available) {}
    record ClassCoverage(String category, int missingOccurrences, int uniqueMissing,
                         int unresolvedOccurrences, String fallbackFamilies) {}
    record FontCoverage(String family, int missingOccurrences, int uniqueMissing,
                        int unresolvedOccurrences, List<ClassCoverage> classes) {}
    record Location(String family, String category, int line, int column, int codePoint, String fallback) {}
    record Audit(List<Availability> availability, List<String> available,
                 List<FontCoverage> coverage, List<Location> locations, int unresolved) {}

    private R7FontAudit() {}

    static Audit inspect(String specimen) {
        var installed = new HashSet<>(Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getAvailableFontFamilyNames(Locale.ENGLISH)));
        var availability = new ArrayList<Availability>();
        var available = new ArrayList<String>();
        for (var family : CANDIDATES) {
            boolean present = installed.contains(family);
            availability.add(new Availability(family, present));
            if (present) available.add(family);
        }
        var coverage = new ArrayList<FontCoverage>();
        var locations = new ArrayList<Location>();
        int unresolvedTotal = 0;
        for (var family : available) {
            var fonts = new R7TextFonts(true, family);
            var primary = new Font(family, Font.PLAIN, 1);
            var counts = new HashMap<String, Integer>();
            var unique = new HashMap<String, Set<Integer>>();
            var unresolved = new HashMap<String, Integer>();
            var fallbacks = new HashMap<String, Set<String>>();
            int total = 0;
            var allUnique = new HashSet<Integer>();
            String[] lines = specimen.split("\n", -1);
            for (int lineIndex = 0; lineIndex < lines.length; lineIndex++) {
                String line = lines[lineIndex];
                int column = 0;
                for (int from = 0; from < line.length();) {
                    int point = line.codePointAt(from);
                    int width = Character.charCount(point);
                    if (!Character.isWhitespace(point) && !primary.canDisplay(point)) {
                        String category = category(point);
                        String fallback;
                        boolean found;
                        try {
                            fallback = fonts.familyFor(point);
                            found = true;
                        } catch (PaperFormula.LayoutError missing) {
                            fallback = "UNRESOLVED";
                            found = false;
                        }
                        total++;
                        allUnique.add(point);
                        counts.merge(category, 1, Integer::sum);
                        unique.computeIfAbsent(category, key -> new HashSet<>()).add(point);
                        if (found) fallbacks.computeIfAbsent(category, key -> new TreeSet<>()).add(fallback);
                        else {
                            unresolved.merge(category, 1, Integer::sum);
                            unresolvedTotal++;
                        }
                        locations.add(new Location(family, category, lineIndex + 1, column + 1,
                                point, fallback));
                    }
                    from += width;
                    column += width;
                }
            }
            var classes = new ArrayList<ClassCoverage>();
            for (var category : CATEGORIES) {
                int missing = counts.getOrDefault(category, 0);
                int uniqueMissing = unique.getOrDefault(category, Set.of()).size();
                int failed = unresolved.getOrDefault(category, 0);
                var names = fallbacks.getOrDefault(category, Set.of());
                if (missing == 0 && failed == 0) {
                    classes.add(new ClassCoverage(category, 0, 0, 0, ""));
                } else {
                    classes.add(new ClassCoverage(category, missing, uniqueMissing, failed,
                            String.join(",", names)));
                }
            }
            coverage.add(new FontCoverage(family, total, allUnique.size(),
                    unresolved.values().stream().mapToInt(Integer::intValue).sum(), List.copyOf(classes)));
        }
        return new Audit(List.copyOf(availability), List.copyOf(available),
                List.copyOf(coverage), List.copyOf(locations), unresolvedTotal);
    }

    static String category(int point) {
        String value = Character.toString(point);
        if ("()[]{}（）【】《》「」『』".contains(value)) return "brackets";
        if (point >= 0x4E00 && point <= 0x9FFF) return "cjk";
        if (point < 128 && Character.isLetter(point)) return "latin";
        if (point < 128 && Character.isDigit(point)) return "digits";
        if (point >= 0x0370 && point <= 0x03FF) return "greek";
        if ((point >= 0x2200 && point <= 0x22FF) || "±×÷≤≥≠≈°".contains(value)) return "math";
        int type = Character.getType(point);
        if (type == Character.OTHER_PUNCTUATION || type == Character.DASH_PUNCTUATION
                || type == Character.START_PUNCTUATION || type == Character.END_PUNCTUATION
                || type == Character.INITIAL_QUOTE_PUNCTUATION
                || type == Character.FINAL_QUOTE_PUNCTUATION) return "punctuation";
        return "other";
    }

    static String slug(String family) {
        return family.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
    }
}
