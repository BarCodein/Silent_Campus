package org.quietcampus.desktop;

import java.util.Arrays;

/**
 * Comparable stroke measurements on the same supersampled glyph frame.
 *
 * <p>Width is the distance-transform diameter (2 × centre distance to the
 * nearest background pixel) sampled at distance-transform ridge pixels. This is
 * a reproducible raster proxy, not a physical pen-width measurement or an OCR
 * judgment. Topology compares foreground components and enclosed background
 * cavities before and after the stroke filter.</p>
 */
final class R10StrokeMetrics {
    static final double THIN_THRESHOLD_PX = 1.0;
    static final double THICK_THRESHOLD_PX = 2.0;

    record WidthStats(int samples, double min, double p05, double p25, double p50,
                      double p75, double p95, double max, double mean,
                      double thinPercent, double thickPercent) {
        static WidthStats of(double[] sorted) {
            int n = sorted.length;
            if (n == 0) return new WidthStats(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
            double sum = 0;
            int thin = 0;
            int thick = 0;
            for (double value : sorted) {
                sum += value;
                if (value < THIN_THRESHOLD_PX) thin++;
                if (value > THICK_THRESHOLD_PX) thick++;
            }
            return new WidthStats(n, sorted[0], quantile(sorted, .05), quantile(sorted, .25),
                    quantile(sorted, .50), quantile(sorted, .75), quantile(sorted, .95),
                    sorted[n - 1], sum / n, 100.0 * thin / n, 100.0 * thick / n);
        }
    }

    record Result(int components, int holes, int newComponents, int lostComponents,
                  int mergedComponents, int splitComponents, int holesClosed, int holesOpened, int newHoles,
                  boolean clipped, WidthStats widths, double[] widthSamples) {
    }

    record OutputTopology(int newComponents, int lostComponents, int mergedComponents, int splitComponents,
                          int holesClosed, int holesOpened, int newHoles) {
    }

    private record Labeling(int[] labels, int count) {
    }

    private record HoleLabeling(int[] labels, int count) {
    }

    private R10StrokeMetrics() {
    }

    static Result measure(R10GlyphFilter.Raster candidate, R10GlyphFilter.Raster baseline) {
        int width = candidate.sourceWidth();
        int height = candidate.sourceHeight();
        if (baseline != null && (baseline.sourceWidth() != width || baseline.sourceHeight() != height)) {
            throw new IllegalArgumentException("Glyph measurement frames differ");
        }
        var ink = new boolean[width * height];
        for (int i = 0; i < ink.length; i++) ink[i] = (candidate.alpha()[i] & 0xff) >= 128;
        var background = new boolean[ink.length];
        for (int i = 0; i < ink.length; i++) background[i] = !ink[i];
        double[] toBackground = R10GlyphFilter.distanceTo(background, width, height);
        double[] samples = new double[ink.length];
        int sampleCount = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int p = y * width + x;
                if (ink[p] && R10GlyphFilter.isRidge(toBackground, width, height, x, y)) {
                    samples[sampleCount++] = 2.0 * toBackground[p] / R10GlyphFilter.SUPERSAMPLE;
                }
            }
        }
        samples = Arrays.copyOf(samples, sampleCount);
        Arrays.sort(samples);
        Labeling candidateInk = label(ink, width, height, true);
        HoleLabeling candidateHoles = holes(ink, width, height);
        int components = candidateInk.count();
        int holes = candidateHoles.count();
        int newComponents = 0;
        int lostComponents = 0;
        int mergedComponents = 0;
        int splitComponents = 0;
        int holesClosed = 0;
        int holesOpened = 0;
        int newHoles = 0;
        if (baseline != null) {
            var baseInkMask = new boolean[width * height];
            for (int i = 0; i < baseInkMask.length; i++) {
                baseInkMask[i] = (baseline.alpha()[i] & 0xff) >= 128;
            }
            Labeling baseInk = label(baseInkMask, width, height, true);
            var changes = changes(baseInk, candidateInk);
            newComponents = changes.created();
            lostComponents = changes.lost();
            mergedComponents = changes.merged();
            splitComponents = changes.split();

            HoleLabeling baseHoles = holes(baseInkMask, width, height);
            boolean[][] holeOverlap = new boolean[candidateHoles.count()][baseHoles.count()];
            for (int p = 0; p < ink.length; p++) {
                int c = candidateHoles.labels()[p];
                int b = baseHoles.labels()[p];
                if (c >= 0 && b >= 0) holeOverlap[c][b] = true;
            }
            boolean[] baseHoleSeen = new boolean[baseHoles.count()];
            for (int c = 0; c < candidateHoles.count(); c++) {
                boolean any = false;
                for (int b = 0; b < baseHoles.count(); b++) {
                    if (holeOverlap[c][b]) {
                        any = true;
                        baseHoleSeen[b] = true;
                    }
                }
                if (!any) newHoles++;
            }
            int[] baseHoleSize = new int[baseHoles.count()];
            int[] baseHoleInk = new int[baseHoles.count()];
            for (int p = 0; p < ink.length; p++) {
                int b = baseHoles.labels()[p];
                if (b >= 0) {
                    baseHoleSize[b]++;
                    if (ink[p]) baseHoleInk[b]++;
                }
            }
            for (int b = 0; b < baseHoles.count(); b++) {
                if (!baseHoleSeen[b]) {
                    if (baseHoleSize[b] > 0 && baseHoleInk[b] * 2 >= baseHoleSize[b]) {
                        holesClosed++;
                    } else {
                        holesOpened++;
                    }
                }
            }
        }
        return new Result(components, holes, newComponents, lostComponents, mergedComponents, splitComponents,
                holesClosed, holesOpened, newHoles, candidate.clipped(), WidthStats.of(samples), samples);
    }

    /**
     * Topology at the final output pixel grid (area-downsampled from the 4x
     * construction mask). This distinguishes visible 38px cavities from
     * sub-output-resolution micro-cavities retained by the stricter 4x check.
     */
    static OutputTopology measureOutput(R10GlyphFilter.Raster candidate,
                                        R10GlyphFilter.Raster baseline) {
        if (candidate.destWidth() != baseline.destWidth()
                || candidate.destHeight() != baseline.destHeight()) {
            throw new IllegalArgumentException("Output measurement frames differ");
        }
        int width = candidate.destWidth();
        int height = candidate.destHeight();
        boolean[] ink = outputMask(candidate);
        boolean[] baseInkMask = outputMask(baseline);
        Labeling inkLabels = label(ink, width, height, true);
        Labeling baseLabels = label(baseInkMask, width, height, true);
        HoleLabeling candidateHoles = holes(ink, width, height);
        HoleLabeling baseHoles = holes(baseInkMask, width, height);
        var changes = changes(baseLabels, inkLabels);

        boolean[][] holeOverlap = new boolean[candidateHoles.count()][baseHoles.count()];
        for (int p = 0; p < ink.length; p++) {
            int c = candidateHoles.labels()[p];
            int b = baseHoles.labels()[p];
            if (c >= 0 && b >= 0) holeOverlap[c][b] = true;
        }
        boolean[] baseHoleSeen = new boolean[baseHoles.count()];
        int newHoles = 0;
        for (int c = 0; c < candidateHoles.count(); c++) {
            boolean any = false;
            for (int b = 0; b < baseHoles.count(); b++) {
                if (holeOverlap[c][b]) {
                    any = true;
                    baseHoleSeen[b] = true;
                }
            }
            if (!any) newHoles++;
        }
        int[] baseHoleSize = new int[baseHoles.count()];
        int[] baseHoleInk = new int[baseHoles.count()];
        for (int p = 0; p < ink.length; p++) {
            int b = baseHoles.labels()[p];
            if (b >= 0) {
                baseHoleSize[b]++;
                if (ink[p]) baseHoleInk[b]++;
            }
        }
        int holesClosed = 0;
        int holesOpened = 0;
        for (int b = 0; b < baseHoles.count(); b++) {
            if (!baseHoleSeen[b]) {
                if (baseHoleSize[b] > 0 && baseHoleInk[b] * 2 >= baseHoleSize[b]) {
                    holesClosed++;
                } else {
                    holesOpened++;
                }
            }
        }
        return new OutputTopology(changes.created(), changes.lost(), changes.merged(), changes.split(),
                holesClosed, holesOpened, newHoles);
    }

    private record Changes(int created, int lost, int merged, int split) {}

    // A split can leave every fragment overlapping the original. Count each
    // affected original component once, independently of merges elsewhere.
    private static Changes changes(Labeling baseline, Labeling candidate) {
        int[] before = new int[baseline.count()];
        int[] after = new int[candidate.count()];
        var overlaps = new java.util.BitSet[candidate.count()];
        for (int c = 0; c < overlaps.length; c++) overlaps[c] = new java.util.BitSet();
        for (int i = 0; i < baseline.labels().length; i++) {
            int b = baseline.labels()[i];
            int c = candidate.labels()[i];
            if (b < 0 || c < 0 || overlaps[c].get(b)) continue;
            overlaps[c].set(b);
            before[b]++;
            after[c]++;
        }
        int created = 0, lost = 0, merged = 0, split = 0;
        for (int matches : before) {
            if (matches == 0) lost++;
            if (matches > 1) split++;
        }
        for (int matches : after) {
            if (matches == 0) created++;
            if (matches > 1) merged++;
        }
        return new Changes(created, lost, merged, split);
    }

    /** Area-average the supersampled coverage exactly as the final glyph renderer does. */
    private static boolean[] outputMask(R10GlyphFilter.Raster raster) {
        int width = raster.destWidth();
        int height = raster.destHeight();
        int samples = R10GlyphFilter.SUPERSAMPLE * R10GlyphFilter.SUPERSAMPLE;
        var mask = new boolean[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int sum = 0;
                for (int sy = 0; sy < R10GlyphFilter.SUPERSAMPLE; sy++) {
                    int offset = (y * R10GlyphFilter.SUPERSAMPLE + sy) * raster.sourceWidth()
                            + x * R10GlyphFilter.SUPERSAMPLE;
                    for (int sx = 0; sx < R10GlyphFilter.SUPERSAMPLE; sx++) {
                        sum += raster.alpha()[offset + sx] & 0xff;
                    }
                }
                int alpha = (sum + samples / 2) / samples;
                mask[y * width + x] = alpha >= 128;
            }
        }
        return mask;
    }

    private static double quantile(double[] sorted, double q) {
        double position = q * (sorted.length - 1);
        int lower = (int) Math.floor(position);
        int upper = (int) Math.ceil(position);
        if (lower == upper) return sorted[lower];
        double fraction = position - lower;
        return sorted[lower] * (1 - fraction) + sorted[upper] * fraction;
    }

    private static Labeling label(boolean[] mask, int width, int height, boolean eight) {
        int[] labels = new int[mask.length];
        Arrays.fill(labels, -1);
        int[] queue = new int[mask.length];
        int count = 0;
        int[] dxs = eight ? new int[]{-1, 0, 1, -1, 1, -1, 0, 1}
                : new int[]{-1, 1, 0, 0};
        int[] dys = eight ? new int[]{-1, -1, -1, 0, 0, 1, 1, 1}
                : new int[]{0, 0, -1, 1};
        for (int start = 0; start < mask.length; start++) {
            if (!mask[start] || labels[start] >= 0) continue;
            int head = 0;
            int tail = 0;
            queue[tail++] = start;
            labels[start] = count;
            while (head < tail) {
                int p = queue[head++];
                int x = p % width;
                int y = p / width;
                for (int k = 0; k < dxs.length; k++) {
                    int nx = x + dxs[k];
                    int ny = y + dys[k];
                    if (nx < 0 || nx >= width || ny < 0 || ny >= height) continue;
                    int q = ny * width + nx;
                    if (!mask[q] || labels[q] >= 0) continue;
                    labels[q] = count;
                    queue[tail++] = q;
                }
            }
            count++;
        }
        return new Labeling(labels, count);
    }

    private static HoleLabeling holes(boolean[] ink, int width, int height) {
        var background = new boolean[ink.length];
        for (int i = 0; i < ink.length; i++) background[i] = !ink[i];
        Labeling all = label(background, width, height, false);
        boolean[] touchesBorder = new boolean[all.count()];
        for (int x = 0; x < width; x++) {
            if (background[x]) touchesBorder[all.labels()[x]] = true;
            int bottom = (height - 1) * width + x;
            if (background[bottom]) touchesBorder[all.labels()[bottom]] = true;
        }
        for (int y = 0; y < height; y++) {
            int left = y * width;
            int right = left + width - 1;
            if (background[left]) touchesBorder[all.labels()[left]] = true;
            if (background[right]) touchesBorder[all.labels()[right]] = true;
        }
        int[] remap = new int[all.count()];
        Arrays.fill(remap, -1);
        int count = 0;
        for (int label = 0; label < remap.length; label++) {
            if (!touchesBorder[label]) remap[label] = count++;
        }
        int[] labels = new int[ink.length];
        Arrays.fill(labels, -1);
        for (int p = 0; p < labels.length; p++) {
            if (background[p]) labels[p] = remap[all.labels()[p]];
        }
        return new HoleLabeling(labels, count);
    }
}
