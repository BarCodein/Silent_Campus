package org.quietcampus.desktop;

/** Bounded variation switches. Every random choice also uses a stable object key. */
record R7Style(long seed, boolean bodyGlyphs, boolean lineJitter, boolean formulaJitter) {
    static final double BODY_DX = 0.8;
    static final double BODY_DY = 1.2;
    static final double BODY_ROTATION_DEGREES = 1.4;
    static final double BODY_SCALE = 0.025;
    static final double LINE_DX = 1.2;
    static final double LINE_DY = 1.0;
    static final double LINE_SLOPE_DEGREES = 0.08;
    static final double FORMULA_ROTATION_DEGREES = 0.8;
    static final double FORMULA_SCALE = 0.006;
    static final double FORMULA_DX = 0.5;
    static final double FORMULA_DY = 0.6;
    static final double FORMULA_INLINE_MARGIN = 3.5;
    static final double FORMULA_DISPLAY_MARGIN = 8.0;

    static R7Style original(long seed) {
        return new R7Style(seed, false, false, false);
    }

    static R7Style wholeLine(long seed) {
        return new R7Style(seed, true, true, false);
    }

    static R7Style bodyOnly(long seed) {
        return new R7Style(seed, true, false, false);
    }

    static R7Style formulaOnly(long seed) {
        return new R7Style(seed, false, false, true);
    }

    static R7Style fusion(long seed) {
        return new R7Style(seed, true, true, true);
    }
}
