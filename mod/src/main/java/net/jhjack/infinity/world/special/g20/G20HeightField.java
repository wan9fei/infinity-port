package net.jhjack.infinity.world.special.g20;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.synth.Noise;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/**
 * The deterministic height field of 20w14inf's {@code G20} ({@code retro}).
 *
 * <h2>Why this class exists</h2>
 * 1.16 built the field from {@code new PerlinSimplexNoise(new WorldgenRandom(1234L),
 * IntStream.rangeClosed(-5, 0))}. 26.3 has no {@code PerlinSimplexNoise}: {@code SimplexNoise} and
 * {@code PerlinNoise} are single octaves, and octave stacks are expressed as {@code NoiseStack}
 * density functions (which cannot answer a plain {@code getValue(x, z)} without a density context).
 * This class rebuilds the six-octave stack by hand — one {@link SimplexNoise} per octave, all seeded
 * from a single {@link LegacyRandomSource}(1234) in the original's draw order — and sums them as a
 * normalised fBm (frequency doubled and amplitude halved per octave, divided by the amplitude sum).
 *
 * <p>The result is a smooth field in {@code [-1, 1]}. The exact 1.16 values are not reproducible
 * (different generator implementation), but the two properties the dimension depends on are kept:
 * <b>determinism</b> (same seed, same field, no level seed involved) and a <b>bounded</b> value that
 * maps onto the original 64–104 height band through {@link G20RetroTerrain#columnHeight}.
 *
 * <p>Shared by {@link G20RetroGenerator} (chunk writes) and {@link G20Dimension#spawn()} (the fixed
 * arrival point), so the spawn column can be computed without a level.
 */
final class G20HeightField {

    /** {@code new WorldgenRandom(1234L)} of the original. */
    static final long SEED = 1234L;

    /** {@code IntStream.rangeClosed(-5, 0)}: six octaves. */
    static final int OCTAVES = 6;

    /** The original's {@code PerlinSimplexNoise}, octave by octave. */
    private static final Noise[] STACK = buildStack();

    private G20HeightField() {}

    /** The six octaves, seeded in the original's order (a fresh {@link SimplexNoise} per octave). */
    private static Noise[] buildStack() {
        RandomSource random = new LegacyRandomSource(SEED);
        Noise[] stack = new Noise[OCTAVES];
        for (int i = 0; i < OCTAVES; i++) {
            stack[i] = new SimplexNoise(random);
        }
        return stack;
    }

    /**
     * {@code PerlinSimplexNoise#getValue(x, y, false)} of the original, as a normalised fBm.
     *
     * @param x sample x ({@code chunkX + localX / 16.0} in the original)
     * @param z sample z ({@code chunkZ + localZ / 16.0} in the original)
     * @return a smooth value in {@code [-1, 1]}
     */
    static double noise(double x, double z) {
        double sum = 0.0;
        double amplitude = 1.0;
        double frequency = 1.0;
        double normalisation = 0.0;
        for (Noise octave : STACK) {
            sum += octave.get(x * frequency, z * frequency) * amplitude;
            normalisation += amplitude;
            frequency *= 2.0;
            amplitude *= 0.5;
        }
        return sum / normalisation;
    }

    /** The noise sample of a world column; see {@link G20RetroTerrain#sampleX(int)}. */
    static double noiseAt(int blockX, int blockZ) {
        return noise(G20RetroTerrain.sampleX(blockX), G20RetroTerrain.sampleZ(blockZ));
    }

    /** The highest solid y of a world column, from the noise field. */
    static int topSolidY(int blockX, int blockZ) {
        return G20RetroTerrain.topSolidY(G20RetroTerrain.columnHeight(noiseAt(blockX, blockZ)));
    }
}
