package org.quietcampus.desktop;

/**
 * Bounded intra-glyph variation settings, separate from R7's whole-glyph and
 * line jitter. Zero bend and pressure with enabled=false takes the original path.
 */
record R9InkStyle(long seed, boolean enabled, double bendPx, double pressure) {
    static R9InkStyle off(long seed) {
        return new R9InkStyle(seed, false, 0.0, 0.0);
    }

    static R9InkStyle bend(long seed) {
        return new R9InkStyle(seed, true, 1.5, 0.0);
    }

    static R9InkStyle mild(long seed) {
        return new R9InkStyle(seed, true, 1.5, 0.06);
    }

    static R9InkStyle stronger(long seed) {
        return new R9InkStyle(seed, true, 2.6, 0.10);
    }
}
