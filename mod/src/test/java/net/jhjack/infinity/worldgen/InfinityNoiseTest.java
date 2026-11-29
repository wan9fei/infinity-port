package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Contract tests for {@link InfinityNoise}.
 *
 * <p>These guard the three properties the chunk generator relies on:
 *
 * <ol>
 *   <li><b>determinism</b> — the same seed gives the same terrain on every run, JVM and server
 *       restart (otherwise a dimension's terrain changes under the player);</li>
 *   <li><b>seed sensitivity</b> — different ids must not share a terrain field (otherwise the
 *       dimensions are not distinguishable);</li>
 *   <li><b>range</b> — {@code [-1, 1]} and actually spread out, because the generators scale the
 *       noise directly into {@code height = seaLevel + noise * 24} etc.</li>
 * </ol>
 */
class InfinityNoiseTest {

    /** Seeds checked for the "same seed, same field" property. */
    private static final long[] SEEDS = {0L, 1L, 7L, 4242L, 100000L, 2147483646L, -123456789L};

    /** Sample points shared by the determinism and range tests. */
    private static final double[][] POINTS = {
        {0.0, 0.0}, {1.5, -2.25}, {-37.125, 91.0}, {1000.0, 1000.0}, {12345.678, -98765.4321},
    };

    @Test
    @DisplayName("noise2: same seed and coordinates give bit-identical values")
    void noise2IsDeterministic() {
        for (long seed : SEEDS) {
            InfinityNoise first = new InfinityNoise(seed);
            InfinityNoise second = new InfinityNoise(seed);
            for (double[] point : POINTS) {
                double a = first.noise2(point[0], point[1]);
                double b = second.noise2(point[0], point[1]);
                // Double.compare, not assertEquals: NaN sneaking in would otherwise be "equal".
                assertEquals(Double.doubleToLongBits(a), Double.doubleToLongBits(b),
                        () -> "noise2 changed for seed " + seed + " at " + point[0] + "," + point[1]);
            }
        }
        System.out.println("NOISE2_DETERMINISM seeds=" + SEEDS.length + " points=" + POINTS.length);
    }

    @Test
    @DisplayName("noise3: same seed and coordinates give bit-identical values")
    void noise3IsDeterministic() {
        for (long seed : SEEDS) {
            InfinityNoise first = new InfinityNoise(seed);
            InfinityNoise second = new InfinityNoise(seed);
            for (double[] point : POINTS) {
                double a = first.noise3(point[0], 42.5, point[1]);
                double b = second.noise3(point[0], 42.5, point[1]);
                assertEquals(Double.doubleToLongBits(a), Double.doubleToLongBits(b),
                        () -> "noise3 changed for seed " + seed);
            }
        }
        System.out.println("NOISE3_DETERMINISM seeds=" + SEEDS.length + " points=" + POINTS.length);
    }

    @Test
    @DisplayName("different seeds produce different fields")
    void differentSeedsDiffer() {
        // A field that only depends on coordinates trivially fails here; a field that only
        // depends on the seed fails the per-point check below.
        for (int i = 0; i < SEEDS.length; i++) {
            for (int j = i + 1; j < SEEDS.length; j++) {
                InfinityNoise a = new InfinityNoise(SEEDS[i]);
                InfinityNoise b = new InfinityNoise(SEEDS[j]);
                int differing2 = 0;
                int differing3 = 0;
                for (double[] point : POINTS) {
                    if (Double.compare(a.noise2(point[0], point[1]), b.noise2(point[0], point[1])) != 0) {
                        differing2++;
                    }
                    if (Double.compare(a.noise3(point[0], 0.5, point[1]), b.noise3(point[0], 0.5, point[1])) != 0) {
                        differing3++;
                    }
                }
                assertTrue(differing2 >= POINTS.length - 1,
                        "seeds " + SEEDS[i] + " and " + SEEDS[j] + " share noise2 at "
                                + (POINTS.length - differing2) + " point(s)");
                assertTrue(differing3 >= POINTS.length - 1,
                        "seeds " + SEEDS[i] + " and " + SEEDS[j] + " share noise3 at "
                                + (POINTS.length - differing3) + " point(s)");
            }
        }
        // The specific ids named in the M2a-2 acceptance list must not collide.
        assertNotEquals(new InfinityNoise(0L).noise2(0.0, 0.0),
                new InfinityNoise(7L).noise2(0.0, 0.0));
        System.out.println("SEED_SENSITIVITY pairs=" + (SEEDS.length * (SEEDS.length - 1) / 2));
    }

    @Test
    @DisplayName("noise stays inside [-1, 1]")
    void noiseIsInRange() {
        for (long seed : SEEDS) {
            InfinityNoise noise = new InfinityNoise(seed);
            for (int x = -64; x <= 64; x += 4) {
                for (int z = -64; z <= 64; z += 4) {
                    double value = noise.noise2(x * 0.11, z * 0.11);
                    assertTrue(value >= -1.0 && value <= 1.0,
                            "noise2 out of range: " + value + " (seed " + seed + ")");
                }
            }
            for (int y = -64; y <= 320; y += 16) {
                double value = noise.noise3(0.37 * y, 0.05 * y, -0.21 * y);
                assertTrue(value >= -1.0 && value <= 1.0,
                        "noise3 out of range: " + value + " (seed " + seed + ")");
            }
        }
    }

    @Test
    @DisplayName("noise uses most of its range (terrain is not flat)")
    void noiseIsNotFlat() {
        for (long seed : SEEDS) {
            InfinityNoise noise = new InfinityNoise(seed);
            double min2 = Double.POSITIVE_INFINITY;
            double max2 = Double.NEGATIVE_INFINITY;
            double min3 = Double.POSITIVE_INFINITY;
            double max3 = Double.NEGATIVE_INFINITY;

            for (int x = 0; x < 256; x++) {
                for (int z = 0; z < 256; z += 3) {
                    double value = noise.noise2(x * 0.05, z * 0.05);
                    min2 = Math.min(min2, value);
                    max2 = Math.max(max2, value);
                }
            }
            for (int y = 0; y < 384; y += 2) {
                for (int x = 0; x < 128; x += 2) {
                    double value = noise.noise3(x * 0.05, y * 0.05, x * 0.011);
                    min3 = Math.min(min3, value);
                    max3 = Math.max(max3, value);
                }
            }

            // A constant (or nearly constant) field would satisfy [-1,1] but generate a slab.
            assertTrue(max2 - min2 > 1.0, "noise2 too flat for seed " + seed
                    + ": [" + min2 + ", " + max2 + "]");
            assertTrue(max3 - min3 > 1.0, "noise3 too flat for seed " + seed
                    + ": [" + min3 + ", " + max3 + "]");
            System.out.println(String.format(Locale.ROOT,
                    "NOISE_RANGE seed=%d noise2=[%.3f,%.3f] noise3=[%.3f,%.3f]",
                    seed, min2, max2, min3, max3));
        }
    }

    @Test
    @DisplayName("noise is continuous across the integer lattice, so terrain has no cliffs")
    void noiseIsContinuous() {
        InfinityNoise noise = new InfinityNoise(4242L);
        for (double[] point : POINTS) {
            double left = noise.noise2(point[0] - 1.0e-6, point[1]);
            double right = noise.noise2(point[0] + 1.0e-6, point[1]);
            assertTrue(Math.abs(left - right) < 1.0e-3,
                    "noise2 jumps at x=" + point[0] + ": " + left + " vs " + right);
        }
    }

    @Test
    @DisplayName("golden samples (regression guard for the terrain of known ids)")
    void goldenSamples() {
        // These numbers were captured from the first accepted build of the field and are pinned on
        // purpose: changing the hash, the octave count or the lacunarity moves the terrain of every
        // dimension, which would invalidate the sampled heights in M2A2-REPORT.md.
        assertGolden(0L, -0.651677, -0.484015);
        assertGolden(7L, 0.381569, -0.297560);
        assertGolden(4242L, 0.204383, 0.712534);
        assertGolden(2147483646L, -0.307358, 0.252495);
    }

    private static void assertGolden(long seed, double expected2, double expected3) {
        InfinityNoise noise = new InfinityNoise(seed);
        double n2 = noise.noise2(0.0, 0.0);
        double n3 = noise.noise3(0.0, 0.0, 0.0);
        // Rounded to 6 decimals so a JVM change in the last ulp does not break the build, while a
        // different hash/octave layout immediately does.
        System.out.println(String.format(Locale.ROOT,
                "NOISE_GOLDEN seed=%d noise2(0,0)=%.6f noise3(0,0,0)=%.6f", seed, n2, n3));
        assertEquals(expected2, round6(n2), 1.0e-6, "noise2 golden drift for seed " + seed);
        assertEquals(expected3, round6(n3), 1.0e-6, "noise3 golden drift for seed " + seed);
    }

    private static double round6(double value) {
        return Math.round(value * 1.0e6) / 1.0e6;
    }
}
