package org.quietcampus.desktop;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Arrays;

/**
 * Local stroke-width filtering for round ten.
 *
 * <p>The original glyph is rendered into an anti-aliased supersampled mask.
 * Euclidean distance transforms measure the local ink radius, distance ridges
 * represent the local medial structure, and a signed-distance contour is moved
 * inward by the requested amount. A thin-line guard stops erosion at a minimum
 * radius; balancing only reduces locally thick strokes toward a lower target
 * and never dilates thin strokes. That one-sided balance protects counters and
 * avoids adding thickness that a hard-pen target does not need.
 * No glyph-wide scale, opacity, blur, extra connector or font mutation is used.</p>
 */
final class R10GlyphFilter {
    static final int SUPERSAMPLE = 4;
    static final int PAD = 8;
    private static final double INF = 1e15;

    record Raster(int sourceWidth, int sourceHeight, int destWidth, int destHeight,
                  byte[] alpha) {
        boolean[] ink() {
            var result = new boolean[alpha.length];
            for (int i = 0; i < alpha.length; i++) result[i] = (alpha[i] & 0xff) >= 128;
            return result;
        }

        boolean clipped() {
            int w = sourceWidth;
            int h = sourceHeight;
            for (int x = 0; x < w; x++) {
                if ((alpha[x] & 0xff) > 0 || (alpha[(h - 1) * w + x] & 0xff) > 0) return true;
            }
            for (int y = 0; y < h; y++) {
                if ((alpha[y * w] & 0xff) > 0 || (alpha[y * w + w - 1] & 0xff) > 0) return true;
            }
            return false;
        }
    }

    private R10GlyphFilter() {
    }

    static Raster rasterize(PaperFormula.Box box, double size, R10GlyphStyle style) {
        int destWidth = (int) Math.ceil(box.width()) + 2 * PAD;
        int destHeight = (int) Math.ceil(box.above() + box.below()) + 2 * PAD;
        int sourceWidth = destWidth * SUPERSAMPLE;
        int sourceHeight = destHeight * SUPERSAMPLE;
        var source = new BufferedImage(sourceWidth, sourceHeight, BufferedImage.TYPE_INT_ARGB);
        var graphics = source.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,
                    RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            graphics.setColor(Color.BLACK);
            graphics.scale(SUPERSAMPLE, SUPERSAMPLE);
            graphics.translate(PAD, PAD + box.above());
            box.paint(graphics, 0, 0);
        } finally {
            graphics.dispose();
        }
        int[] pixels = source.getRGB(0, 0, sourceWidth, sourceHeight, null, 0, sourceWidth);
        byte[] alpha = new byte[pixels.length];
        for (int i = 0; i < pixels.length; i++) alpha[i] = (byte) (pixels[i] >>> 24);
        if (!style.enabled()) {
            return new Raster(sourceWidth, sourceHeight, destWidth, destHeight, alpha);
        }

        int width = sourceWidth;
        int height = sourceHeight;
        boolean[] ink = new boolean[alpha.length];
        boolean[] background = new boolean[alpha.length];
        for (int i = 0; i < alpha.length; i++) {
            ink[i] = (alpha[i] & 0xff) >= 128;
            background[i] = !ink[i];
        }
        double[] toBackground = distanceTo(background, width, height);
        double[] toInk = distanceTo(ink, width, height);
        double[] radius = ridgeRadius(ink, toBackground, width, height);
        radius = smooth(radius, width, height);
        double scale = size / 38.0;
        double thin = style.thinPx() * scale;
        double floor = style.floorRadiusPx() * scale;
        double targetPx = style.targetRadiusPx() * scale;
        byte[] output = new byte[alpha.length];
        for (int i = 0; i < alpha.length; i++) {
            boolean inside = ink[i];
            double signed = inside ? toBackground[i] - 0.5 : 0.5 - toInk[i];
            double local = radius[i] / SUPERSAMPLE;
            // Balance only removes excess thickness: thin strokes are never
            // dilated, so counters cannot be closed and adjacent strokes cannot
            // merge merely to equalise the nominal width.
            double target = local;
            if (local > targetPx) target = local + style.balance() * (targetPx - local);
            if (thin > 0 && target > floor) {
                target = Math.max(floor, target - thin);
            }
            double shift = (local - target) * SUPERSAMPLE;
            double coverage = 0.5 + signed - shift;
            if (coverage < 0) coverage = 0;
            if (coverage > 1) coverage = 1;
            output[i] = (byte) Math.round(coverage * 255.0);
        }
        return new Raster(sourceWidth, sourceHeight, destWidth, destHeight, output);
    }

    /** A small separable Gaussian smooths only the local-width proxy, never the outline image. */
    private static double[] smooth(double[] source, int width, int height) {
        double[] kernel = {1, 6, 15, 20, 15, 6, 1};
        double[] temp = new double[source.length];
        double[] result = new double[source.length];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                double sum = 0;
                double weight = 0;
                for (int k = -3; k <= 3; k++) {
                    int nx = Math.max(0, Math.min(width - 1, x + k));
                    sum += source[y * width + nx] * kernel[k + 3];
                    weight += kernel[k + 3];
                }
                temp[y * width + x] = sum / weight;
            }
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                double sum = 0;
                double weight = 0;
                for (int k = -3; k <= 3; k++) {
                    int ny = Math.max(0, Math.min(height - 1, y + k));
                    sum += temp[ny * width + x] * kernel[k + 3];
                    weight += kernel[k + 3];
                }
                result[y * width + x] = sum / weight;
            }
        }
        return result;
    }

    static BufferedImage render(PaperFormula.Box box, double size, R10GlyphStyle style,
                                Color color) {
        Raster raster = rasterize(box, size, style);
        int rgb = color.getRGB() & 0x00ffffff;
        int[] output = new int[raster.destWidth() * raster.destHeight()];
        int samples = SUPERSAMPLE * SUPERSAMPLE;
        for (int y = 0; y < raster.destHeight(); y++) {
            for (int x = 0; x < raster.destWidth(); x++) {
                int sum = 0;
                for (int sy = 0; sy < SUPERSAMPLE; sy++) {
                    int offset = (y * SUPERSAMPLE + sy) * raster.sourceWidth()
                            + x * SUPERSAMPLE;
                    for (int sx = 0; sx < SUPERSAMPLE; sx++) {
                        sum += raster.alpha()[offset + sx] & 0xff;
                    }
                }
                int a = (sum + samples / 2) / samples;
                output[y * raster.destWidth() + x] = (a << 24) | rgb;
            }
        }
        var image = new BufferedImage(raster.destWidth(), raster.destHeight(),
                BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, raster.destWidth(), raster.destHeight(), output, 0, raster.destWidth());
        return image;
    }

    /** Draw a filtered, pre-rendered glyph at the same local origin as the page renderer. */
    static void paint(Graphics2D graphics, PaperFormula.Box box, BufferedImage image) {
        var copy = (Graphics2D) graphics.create();
        try {
            copy.translate(-PAD, -(PAD + box.above()));
            copy.drawImage(image, 0, 0, null);
        } finally {
            copy.dispose();
        }
    }

    /**
     * Exact squared Euclidean distance transform (Felzenszwalb-Huttenlocher),
     * returning centre-to-centre distances in source pixels.
     */
    static double[] distanceTo(boolean[] seeds, int width, int height) {
        int n = width * height;
        double[] grid = new double[n];
        boolean any = false;
        for (int i = 0; i < n; i++) {
            grid[i] = seeds[i] ? 0 : INF;
            any |= seeds[i];
        }
        if (!any) {
            Arrays.fill(grid, Double.POSITIVE_INFINITY);
            return grid;
        }
        int max = Math.max(width, height);
        double[] line = new double[max];
        double[] out = new double[max];
        int[] v = new int[max];
        double[] z = new double[max + 1];
        double[] temp = new double[n];
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) line[y] = grid[y * width + x];
            dt1d(line, out, height, v, z);
            for (int y = 0; y < height; y++) temp[y * width + x] = out[y];
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) line[x] = temp[y * width + x];
            dt1d(line, out, width, v, z);
            for (int x = 0; x < width; x++) grid[y * width + x] = Math.sqrt(out[x]);
        }
        return grid;
    }

    private static void dt1d(double[] f, double[] d, int n, int[] v, double[] z) {
        int k = 0;
        v[0] = 0;
        z[0] = Double.NEGATIVE_INFINITY;
        z[1] = Double.POSITIVE_INFINITY;
        for (int q = 1; q < n; q++) {
            double s;
            while (true) {
                int vk = v[k];
                s = ((f[q] + (double) q * q) - (f[vk] + (double) vk * vk))
                        / (2.0 * (q - vk));
                if (s > z[k] || k == 0) break;
                k--;
            }
            k++;
            v[k] = q;
            z[k] = s;
            z[k + 1] = Double.POSITIVE_INFINITY;
        }
        k = 0;
        for (int q = 0; q < n; q++) {
            while (z[k + 1] < q) k++;
            int vk = v[k];
            d[q] = (double) (q - vk) * (q - vk) + f[vk];
        }
    }

    /**
     * Local distance-ridge pixels, equivalent to a discrete medial proxy, and
     * the nearest-ridge radius propagated to every canvas pixel. The radius is
     * in supersampled pixels and is the EDT distance to the nearest background
     * centre, so a stroke of even width reports its exact width when doubled.
     */
    static double[] ridgeRadius(boolean[] ink, double[] distanceToBackground,
                                int width, int height) {
        int n = width * height;
        double[] radius = new double[n];
        Arrays.fill(radius, -1.0);
        int[] queue = new int[n];
        int head = 0;
        int tail = 0;
        boolean any = false;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int p = y * width + x;
                if (!ink[p] || !isRidge(distanceToBackground, width, height, x, y)) continue;
                radius[p] = distanceToBackground[p];
                queue[tail++] = p;
                any = true;
            }
        }
        if (!any) {
            double max = 0;
            for (int i = 0; i < n; i++) if (ink[i]) max = Math.max(max, distanceToBackground[i]);
            for (int i = 0; i < n; i++) {
                if (ink[i] && Math.abs(distanceToBackground[i] - max) < 1e-9) {
                    radius[i] = distanceToBackground[i];
                    queue[tail++] = i;
                }
            }
        }
        while (head < tail) {
            int p = queue[head++];
            int x = p % width;
            int y = p / width;
            for (int dy = -1; dy <= 1; dy++) {
                int ny = y + dy;
                if (ny < 0 || ny >= height) continue;
                for (int dx = -1; dx <= 1; dx++) {
                    if (dx == 0 && dy == 0) continue;
                    int nx = x + dx;
                    if (nx < 0 || nx >= width) continue;
                    int q = ny * width + nx;
                    if (radius[q] < 0) {
                        radius[q] = radius[p];
                        queue[tail++] = q;
                    }
                }
            }
        }
        return radius;
    }

    static boolean isRidge(double[] distance, int width, int height, int x, int y) {
        int p = y * width + x;
        double own = distance[p];
        boolean lower = false;
        for (int dy = -1; dy <= 1; dy++) {
            int ny = y + dy;
            if (ny < 0 || ny >= height) continue;
            for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dy == 0) continue;
                int nx = x + dx;
                if (nx < 0 || nx >= width) continue;
                double other = distance[ny * width + nx];
                if (other > own + 1e-9) return false;
                if (other < own - 1e-9) lower = true;
            }
        }
        return lower;
    }
}
