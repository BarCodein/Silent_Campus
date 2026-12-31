package org.quietcampus.desktop;

/**
 * Independent bounded stroke adjustments for round ten.
 *
 * <p>The values are expressed in output pixels at the 38px body reference size
 * and scale proportionally with the requested font size. Thinning reduces the
 * local radius by at most {@code thinPx}, stopping at {@code floorRadiusPx}.
 * Balancing reduces only the part of a local radius above
 * {@code targetRadiusPx}; it never dilates a thin stroke. Neither parameter
 * changes the advance, cell size, opacity or color.</p>
 */
record R10GlyphStyle(String slug, String label, double thinPx, double balance,
                     double targetRadiusPx, double floorRadiusPx) {
    static R10GlyphStyle original() {
        return new R10GlyphStyle("original", "原样", 0.0, 0.0, 0.0, 0.55);
    }

    R10GlyphStyle {
        if (slug == null || slug.isBlank() || label == null || label.isBlank()) {
            throw new IllegalArgumentException("A style needs a stable slug and label");
        }
        if (!Double.isFinite(thinPx) || thinPx < 0 || !Double.isFinite(balance)
                || balance < 0 || balance > 1 || !Double.isFinite(targetRadiusPx)
                || targetRadiusPx < 0 || !Double.isFinite(floorRadiusPx) || floorRadiusPx <= 0) {
            throw new IllegalArgumentException("Invalid stroke style parameters");
        }
        if (balance > 0 && targetRadiusPx <= 0) {
            throw new IllegalArgumentException("Balancing needs a positive target radius");
        }
    }

    boolean enabled() {
        return thinPx > 0 || balance > 0;
    }

    String parameters() {
        return "thinPx=" + thinPx + ",balance=" + balance
                + ",targetRadiusPx=" + targetRadiusPx + ",floorRadiusPx=" + floorRadiusPx;
    }

    String cacheKey() {
        return slug + "|" + thinPx + "|" + balance + "|" + targetRadiusPx + "|" + floorRadiusPx;
    }
}
