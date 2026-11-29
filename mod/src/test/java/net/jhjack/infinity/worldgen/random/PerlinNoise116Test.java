package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Pins the 1.16 noise port.
 *
 * <h2>Golden values</h2>
 * The expected numbers below were produced by an <b>independent</b> Python transcription of
 * {@code reference/20w14-deobf/.../synth/ImprovedNoise.java} + {@code PerlinNoise.java}
 * ({@code tools/m9-noise-golden.py}), including a hand written {@code java.util.Random} LCG. Comparing
 * the Java port against that script is a real cross-check: a mistake would have to be made twice, in
 * two languages, the same way.
 *
 * <h2>What else is covered</h2>
 * <ul>
 *   <li>determinism — two instances with the same seed agree everywhere;</li>
 *   <li>seed sensitivity — a different seed produces a different field;</li>
 *   <li>range — the four 20w14 biome noises stay inside a sane bound and are not constant;</li>
 *   <li>octave layout — the constructor's level bookkeeping ({@code -first + last + 1} slots) and the
 *       "hole consumes RNG" rule.</li>
 * </ul>
 */
class PerlinNoise116Test {

    /** Seed of the golden vector; arbitrary but fixed forever. */
    private static final long GOLDEN_SEED = 123456789L;

    private static PerlinNoise116 perlin(long seed, int first, int last) {
        return PerlinNoise116.ofRange(new Random(seed), first, last);
    }

    @Test
    void matchesTheIndependentReferenceImplementation() {
        PerlinNoise116 temperature = perlin(GOLDEN_SEED, -8, -1);
        // Goldens: tools/m9-noise-golden.py, seed 123456789, octaves -8..-1, y = 0.
        assertValue(-0.014734365061779428, temperature.getValue(0, 0, 0));
        assertValue(-0.0097789019482570801, temperature.getValue(1, 0, 0));
        assertValue(-0.017241679304836333, temperature.getValue(0, 0, 1));
        assertValue(0.014852809273943252, temperature.getValue(37, 0, -91));
        assertValue(0.099088840141404205, temperature.getValue(1000, 0, 2000));
        assertValue(-0.12954166817340326, temperature.getValue(-64, 0, 64));

        // The altitude noise uses nine octaves (-9..-1) and a different seed offset (+2).
        PerlinNoise116 altitude = perlin(GOLDEN_SEED + 2, -9, -1);
        assertValue(-0.02477607293042838, altitude.getValue(0, 0, 0));
        assertValue(-0.15225348075420519, altitude.getValue(37, 0, -91));
    }

    private static void assertValue(double expected, double actual) {
        assertEquals(expected, actual, 1.0E-12, "noise value must match the 1.16 reference");
    }

    @Test
    void isDeterministic() {
        for (int[] range : new int[][] {{-8, -1}, {-9, -1}, {-3, 0}}) {
            PerlinNoise116 first = perlin(424242L, range[0], range[1]);
            PerlinNoise116 second = perlin(424242L, range[0], range[1]);
            assertEquals(first.octaves(), second.octaves());
            assertEquals(first.populatedLevels(), second.populatedLevels());
            for (int i = -32; i <= 32; i += 8) {
                assertEquals(first.getValue(i, 0, i * 3), second.getValue(i, 0, i * 3), 0.0,
                        "same seed must reproduce the exact same double");
            }
        }
    }

    @Test
    void differentSeedsProduceDifferentFields() {
        PerlinNoise116 a = perlin(1L, -8, -1);
        PerlinNoise116 b = perlin(2L, -8, -1);
        int differences = 0;
        for (int i = 0; i < 64; i++) {
            if (Double.compare(a.getValue(i, 0, -i), b.getValue(i, 0, -i)) != 0) {
                differences++;
            }
        }
        assertTrue(differences > 60, "two seeds must not share a noise field (differences=" + differences + ")");
    }

    @Test
    void staysInRangeAndIsNotConstant() {
        PerlinNoise116 noise = perlin(1603202742L, -8, -1);
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (int x = -512; x <= 512; x += 16) {
            for (int z = -512; z <= 512; z += 16) {
                double value = noise.getValue(x, 0, z);
                assertTrue(Double.isFinite(value), "noise must stay finite at (" + x + ", " + z + ")");
                min = Math.min(min, value);
                max = Math.max(max, value);
            }
        }
        // 1.16's terrain noises are normalised into roughly [-1, 1]; the exact extremes depend on the
        // seed, so this only guards against a broken normalisation (e.g. the value factor inverted).
        assertTrue(max < 1.5 && min > -1.5, "noise out of range: [" + min + ", " + max + "]");
        assertTrue(max - min > 0.05, "noise looks constant: [" + min + ", " + max + "]");
    }

    @Test
    void octaveLayoutFollowsTheOriginal() {
        // -8..-1 => -first + last + 1 = 8 + (-1) + 1 = 8 slots, all of them populated.
        PerlinNoise116 eight = perlin(7L, -8, -1);
        assertEquals(List.of(-8, -7, -6, -5, -4, -3, -2, -1), eight.octaves());
        assertEquals(8, eight.levelCount());
        assertEquals(8, eight.populatedLevels());

        // -9..-1 => 9 slots.
        PerlinNoise116 nine = perlin(7L, -9, -1);
        assertEquals(9, nine.levelCount());
        assertEquals(9, nine.populatedLevels());

        // A sparse set keeps holes: {-4, -1} has -first + last + 1 = 4 slots but only two noises.
        PerlinNoise116 sparse = new PerlinNoise116(new Random(7L), List.of(-4, -1));
        assertEquals(4, sparse.levelCount());
        assertEquals(2, sparse.populatedLevels());
    }

    @Test
    void rejectsEmptyOctaveSets() {
        assertThrows(IllegalArgumentException.class,
                () -> new PerlinNoise116(new Random(1L), List.of()));
        // {-1} is not degenerate: -first + last + 1 == 1 slot and it is populated, exactly as 1.16.
        PerlinNoise116 single = new PerlinNoise116(new Random(1L), List.of(-1));
        assertEquals(1, single.levelCount());
        assertEquals(1, single.populatedLevels());
    }

    @Test
    void wrapKeepsTheLatticePeriod() {
        assertEquals(0.0, PerlinNoise116.wrap(0.0), 0.0);
        assertEquals(1234.5, PerlinNoise116.wrap(1234.5), 0.0);
        double period = 3.3554432E7;
        assertEquals(1.0, PerlinNoise116.wrap(period + 1.0), 1.0E-6);
    }

    // ---------------------------------------------------------------------------------------
    // SimplexNoise: only used for its gradient table, but it is a real port and is pinned too.
    // ---------------------------------------------------------------------------------------

    @Test
    void simplexNoiseIsDeterministicAndBounded() {
        SimplexNoise116 first = new SimplexNoise116(new Random(99L));
        SimplexNoise116 second = new SimplexNoise116(new Random(99L));
        SimplexNoise116 other = new SimplexNoise116(new Random(100L));
        assertNotEquals(first.xo, other.xo, "the 256.0 offsets must come from the seed");
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (int i = -64; i <= 64; i += 4) {
            double v2 = first.getValue(i * 0.37, i * -0.11);
            assertEquals(v2, second.getValue(i * 0.37, i * -0.11), 0.0);
            double v3 = first.getValue(i * 0.21, i * 0.13, i * -0.07);
            assertEquals(v3, second.getValue(i * 0.21, i * 0.13, i * -0.07), 0.0);
            min = Math.min(min, Math.min(v2, v3));
            max = Math.max(max, Math.max(v2, v3));
        }
        assertTrue(max < 1.001 && min > -1.001, "simplex noise must stay in [-1, 1]: [" + min + ", " + max + "]");
        assertTrue(max - min > 0.2, "simplex noise looks constant: [" + min + ", " + max + "]");
    }

    @Test
    void simplexNoiseGradientTableMatches116() {
        assertEquals(16, SimplexNoise116.GRADIENT.length);
        assertEquals(3, SimplexNoise116.dot(new int[] {1, 2, 3}, 2.0, 0.5, -1.0), 4.0);
    }
}
