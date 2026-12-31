package org.quietcampus.desktop;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Random;

/**
 * Raster-level deformation inside one glyph. A smooth displacement field bends
 * local parts of the drawn outline; an alpha-threshold bias approximates light
 * pressure variation. It intentionally does not rotate, translate or blur the
 * whole glyph. No external image or personal writing sample is read.
 */
final class R9GlyphWarp {
    private static final double SUPER_SAMPLE = 3.0;
    private static final int PAD = 6;
    private static final double TWO_PI = Math.PI * 2.0;

    private R9GlyphWarp() {
    }

    static void paint(Graphics2D graphics, PaperFormula.Box box, double size, R9InkStyle ink,
                      String stableId, int instanceIndex, int codePoint) {
        if (!ink.enabled()) {
            box.paint(graphics, 0, 0);
            return;
        }
        var output = rasterize(box, size, ink, stableId, instanceIndex, codePoint, graphics.getColor());
        var copy = (Graphics2D) graphics.create();
        try {
            copy.translate(-PAD, -(PAD + box.above()));
            copy.drawImage(output, 0, 0, null);
        } finally {
            copy.dispose();
        }
    }

    static BufferedImage rasterize(PaperFormula.Box box, double size, R9InkStyle ink,
                                   String stableId, int instanceIndex, int codePoint, Color color) {
        if (!ink.enabled()) throw new IllegalArgumentException("Ink deformation is disabled");
        int destWidth = (int) Math.ceil(box.width()) + 2 * PAD;
        int destHeight = (int) Math.ceil(box.above() + box.below()) + 2 * PAD;
        int sourceWidth = (int) Math.ceil(destWidth * SUPER_SAMPLE);
        int sourceHeight = (int) Math.ceil(destHeight * SUPER_SAMPLE);
        var source = new BufferedImage(sourceWidth, sourceHeight, BufferedImage.TYPE_INT_ARGB);
        var sg = source.createGraphics();
        try {
            sg.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            sg.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            sg.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,
                    RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            sg.setColor(Color.BLACK);
            sg.scale(SUPER_SAMPLE, SUPER_SAMPLE);
            sg.translate(PAD, PAD + box.above());
            box.paint(sg, 0, 0);
        } finally {
            sg.dispose();
        }
        int[] sourcePixels = source.getRGB(0, 0, sourceWidth, sourceHeight, null, 0, sourceWidth);
        byte[] alpha = new byte[sourceWidth * sourceHeight];
        for (int index = 0; index < sourcePixels.length; index++) {
            alpha[index] = (byte) (sourcePixels[index] >>> 24);
        }

        Random random = R7Seed.random(ink.seed(), "ink", "glyph", stableId, instanceIndex, codePoint);
        double sizeScale = size / 38.0;
        double bendX = ink.bendPx() * sizeScale * (0.65 + 0.35 * random.nextDouble());
        double bendY = ink.bendPx() * sizeScale * (0.65 + 0.35 * random.nextDouble());
        if (random.nextBoolean()) bendX = -bendX;
        if (random.nextBoolean()) bendY = -bendY;
        double phase1 = random.nextDouble() * TWO_PI;
        double phase2 = random.nextDouble() * TWO_PI;
        double phase3 = random.nextDouble() * TWO_PI;
        double phase4 = random.nextDouble() * TWO_PI;
        double phase5 = random.nextDouble() * TWO_PI;
        double phase6 = random.nextDouble() * TWO_PI;
        double pressure = ink.pressure() * (0.65 + 0.35 * random.nextDouble());
        if (random.nextBoolean()) pressure = -pressure;
        int rgb = color.getRGB() & 0x00ffffff;
        int[] out = new int[destWidth * destHeight];
        for (int y = 0; y < destHeight; y++) {
            double v = (y + 0.5) / destHeight;
            for (int x = 0; x < destWidth; x++) {
                double u = (x + 0.5) / destWidth;
                double dx = bendX * Math.sin(Math.PI * v + phase1)
                        * (0.65 + 0.35 * Math.sin(Math.PI * u + phase2));
                double dy = bendY * Math.sin(Math.PI * u + phase3)
                        * (0.65 + 0.35 * Math.sin(Math.PI * v + phase4));
                double sourceX = (x + 0.5 - dx) * SUPER_SAMPLE;
                double sourceY = (y + 0.5 - dy) * SUPER_SAMPLE;
                double coverage = bilinearAlpha(alpha, sourceWidth, sourceHeight, sourceX, sourceY) / 255.0;
                if (pressure != 0.0) {
                    double field = (
                            0.72 * Math.sin(TWO_PI * (0.65 * u + 0.35 * v) + phase5)
                                    + 0.28 * Math.sin(TWO_PI * v + phase6));
                    double ripple = pressure * field;
                    double expanded = coverage;
                    double contracted = coverage;
                    for (int oy = -1; oy <= 1; oy++) {
                        for (int ox = -1; ox <= 1; ox++) {
                            double neighbour = bilinearAlpha(alpha, sourceWidth, sourceHeight,
                                    sourceX + ox, sourceY + oy) / 255.0;
                            expanded = Math.max(expanded, neighbour);
                            contracted = Math.min(contracted, neighbour);
                        }
                    }
                    double strength = Math.min(1.0, Math.abs(ripple) / 0.10) * 0.85;
                    coverage += strength * ((ripple > 0 ? expanded : contracted) - coverage);
                }
                int a = (int) Math.round(Math.max(0.0, Math.min(1.0, coverage)) * 255.0);
                out[y * destWidth + x] = (a << 24) | rgb;
            }
        }
        var output = new BufferedImage(destWidth, destHeight, BufferedImage.TYPE_INT_ARGB);
        output.setRGB(0, 0, destWidth, destHeight, out, 0, destWidth);
        return output;
    }

    private static double bilinearAlpha(byte[] alpha, int width, int height, double x, double y) {
        if (x < 0 || y < 0 || x >= width || y >= height) return 0.0;
        int x0 = (int) Math.floor(x);
        int y0 = (int) Math.floor(y);
        int x1 = Math.min(width - 1, x0 + 1);
        int y1 = Math.min(height - 1, y0 + 1);
        double tx = x - x0;
        double ty = y - y0;
        double a00 = alpha[y0 * width + x0] & 255;
        double a10 = alpha[y0 * width + x1] & 255;
        double a01 = alpha[y1 * width + x0] & 255;
        double a11 = alpha[y1 * width + x1] & 255;
        return (a00 * (1 - tx) + a10 * tx) * (1 - ty) + (a01 * (1 - tx) + a11 * tx) * ty;
    }

}
