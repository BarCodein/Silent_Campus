package org.quietcampus.desktop;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Synthetic-only optional glyph bank prototype. Keys are Unicode code points, variants are
 * matched per occurrence by stable seed plus line/column, and bad tiles return to the default
 * font without inventing a glyph. No personal handwriting is read or learned.
 */
final class R8GlyphBank {
    enum State { HIT, ABSENT, BLANK, CORRUPT, UNTRACKED }

    record Variant(BufferedImage image) {
    }

    record Pick(State state, int variant, BufferedImage image) {
    }

    static final class Builder {
        private final Map<Integer, List<Variant>> entries = new LinkedHashMap<>();
        private final Set<Integer> expected = new LinkedHashSet<>();

        Builder add(int codePoint, BufferedImage image) {
            entries.computeIfAbsent(codePoint, ignored -> new ArrayList<>())
                    .add(new Variant(image));
            return this;
        }

        Builder corrupt(int codePoint) {
            entries.computeIfAbsent(codePoint, ignored -> new ArrayList<>())
                    .add(new Variant(null));
            return this;
        }

        Builder expect(int codePoint) {
            expected.add(codePoint);
            return this;
        }

        R8GlyphBank build() {
            return new R8GlyphBank(entries, expected);
        }
    }

    private final Map<Integer, List<Variant>> entries;
    private final Set<Integer> expected;

    private R8GlyphBank(Map<Integer, List<Variant>> entries, Set<Integer> expected) {
        var copied = new LinkedHashMap<Integer, List<Variant>>();
        entries.forEach((key, value) -> copied.put(key, List.copyOf(value)));
        this.entries = Map.copyOf(copied);
        this.expected = Set.copyOf(expected);
    }

    static Builder builder() {
        return new Builder();
    }

    boolean tracks(int codePoint) {
        return entries.containsKey(codePoint) || expected.contains(codePoint);
    }

    int variantCount(int codePoint) {
        var list = entries.get(codePoint);
        return list == null ? 0 : list.size();
    }

    Pick pick(int codePoint, long seed, String lineKey, int column) {
        var variants = entries.get(codePoint);
        if (variants == null || variants.isEmpty()) {
            return new Pick(expected.contains(codePoint) ? State.ABSENT : State.UNTRACKED, -1, null);
        }
        int start = (int) Math.floorMod(stable(seed, lineKey, column, codePoint),
                (long) variants.size());
        boolean corrupt = false;
        boolean blank = false;
        for (int attempt = 0; attempt < variants.size(); attempt++) {
            int index = (start + attempt) % variants.size();
            var variant = variants.get(index);
            if (variant == null || variant.image() == null) {
                corrupt = true;
                continue;
            }
            if (usable(variant.image())) return new Pick(State.HIT, index, variant.image());
            blank = true;
        }
        return new Pick(corrupt ? State.CORRUPT : State.BLANK, -1, null);
    }

    private static boolean usable(BufferedImage image) {
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) return false;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int pixel = image.getRGB(x, y);
                int alpha = (pixel >>> 24) & 255;
                if (alpha > 8 && ((pixel >>> 16 & 255) < 250
                        || (pixel >>> 8 & 255) < 250 || (pixel & 255) < 250)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static long stable(long seed, String lineKey, int column, int codePoint) {
        long value = seed;
        value = mix(value ^ lineKey.hashCode());
        value = mix(value ^ ((long) column << 32 ^ column));
        value = mix(value ^ codePoint);
        return value;
    }

    private static long mix(long value) {
        value ^= value >>> 33;
        value *= 0xff51afd7ed558ccdL;
        value ^= value >>> 33;
        value *= 0xc4ceb9fe1a85ec53L;
        value ^= value >>> 33;
        return value;
    }
}
