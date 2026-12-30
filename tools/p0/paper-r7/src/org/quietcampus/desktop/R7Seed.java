package org.quietcampus.desktop;

import java.util.Random;

/** Deterministic seeds derived from the document seed plus stable item coordinates. */
final class R7Seed {
    private R7Seed() {}

    static long mix(long seed, Object... parts) {
        long hash = seed ^ 0x9E3779B97F4A7C15L;
        for (Object part : parts) {
            String value = String.valueOf(part);
            for (int index = 0; index < value.length(); index++) {
                hash ^= value.charAt(index);
                hash *= 0x100000001B3L;
            }
            hash ^= 0x9E3779B97F4A7C15L;
            hash = Long.rotateLeft(hash, 27);
        }
        return mix64(hash);
    }

    static Random random(long seed, Object... parts) {
        return new Random(mix(seed, parts));
    }

    static double signed(Random random, double magnitude) {
        return (random.nextDouble() * 2.0 - 1.0) * magnitude;
    }

    private static long mix64(long value) {
        long z = value + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
