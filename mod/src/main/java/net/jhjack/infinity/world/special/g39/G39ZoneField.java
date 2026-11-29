package net.jhjack.infinity.world.special.g39;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/**
 * The noise field and height formula of 20w14inf's {@code G39} — {@code /warp zones} (id 1916276638).
 *
 * <h2>Original (1.16, deobfuscated {@code G39.Generator})</h2>
 * <pre>
 * WorldgenRandom random = new WorldgenRandom(level.getSeed());
 * this.noise = new PerlinSimplexNoise(random, IntStream.rangeClosed(-4, 1));   // 6 octaves
 * ...
 * for each column (x, z) of the chunk:
 *     int surface = region.getHeight(MOTION_BLOCKING_NO_LEAVES, x, z);        // first air y
 *     int half    = (int) (noise.getValue(x / 16.0F, z / 16.0F, false) * surface / 3.0) - 1;
 *     if (half &gt; 0)
 *         for (y = surface - half; y &lt; surface + half; y++)
 *             if (the column block is air) setBlock(x, y, z, ZONE);
 * </pre>
 *
 * <p>So the zone volume of a column is a vertical interval centred on the terrain surface whose half
 * height is one third of the terrain height times the noise, minus one; only air becomes a zone block
 * (the original's guard, and the only reading that makes sense for an invisible, non-colliding block —
 * replacing terrain with {@code zone} would carve holes you fall through). The wiki calls the result
 * "zone block regions scattered over the surface": they are invisible poison/blindness volumes a few
 * blocks above the ground.
 *
 * <h2>26.3 mapping</h2>
 * 26.3 no longer has {@code PerlinSimplexNoise}; the port builds the same <b>six-octave ladder</b>
 * from {@link SimplexNoise} (one per octave, same seeds), with the 1.16 amplitudes
 * {@code 2, 1, ½, ¼, …} and input factors {@code 2⁻⁴, 2⁻³, …, 2¹}. The exact 1.16 noise values are not
 * reproducible in 26.3 (its simplex lattice is different), just like {@code InfinityNoise} does not
 * reproduce 1.16's Perlin terrain — the field's character (smooth, roughly zero-mean, ±2 range) is.
 *
 * <p>The {@link #zoneHeight(double, int)} formula and the field's determinism are unit-tested.
 */
public final class G39ZoneField {

    /** {@code IntStream.rangeClosed(-4, 1)}: six octaves. */
    public static final int LOWEST_OCTAVE = -4;
    /** The highest octave of the original's ladder. */
    public static final int HIGHEST_OCTAVE = 1;
    /** Number of octaves, i.e. the number of {@link SimplexNoise} instances. */
    public static final int OCTAVES = HIGHEST_OCTAVE - LOWEST_OCTAVE + 1;

    /** The pass samples the field at {@code x / 16.0, z / 16.0} (one sample per block row). */
    public static final double SAMPLE_SCALE = 1.0 / 16.0;

    private final SimplexNoise[] noiseLevels;

    /**
     * @param seed the level seed ({@code WorldGenRegion#getSeed()}, i.e. the dimension's generator
     *             seed in 26.3)
     */
    public G39ZoneField(long seed) {
        RandomSource random = RandomSource.create(seed);
        this.noiseLevels = new SimplexNoise[OCTAVES];
        for (int octave = 0; octave < OCTAVES; octave++) {
            this.noiseLevels[octave] = new SimplexNoise(random);
        }
    }

    /**
     * {@code PerlinSimplexNoise#getValue(x, z, false)}: the sum of the octaves, lowest frequency first.
     *
     * @param x block x divided by 16 (see {@link #SAMPLE_SCALE})
     * @param z block z divided by 16
     */
    public double getValue(double x, double z) {
        double total = 0.0;
        double inputFactor = Math.pow(2.0, LOWEST_OCTAVE);
        double amplitude = Math.pow(2.0, HIGHEST_OCTAVE);
        for (SimplexNoise level : noiseLevels) {
            total += level.get(x * inputFactor, z * inputFactor) * amplitude;
            inputFactor *= 2.0;
            amplitude /= 2.0;
        }
        return total;
    }

    /** The field value of a block column (the original's {@code i1 / 16.0F, j1 / 16.0F}). */
    public double valueAt(int x, int z) {
        return getValue(x * SAMPLE_SCALE, z * SAMPLE_SCALE);
    }

    /**
     * {@code half = (int) (noise * surface / 3.0) - 1}.
     *
     * <p>Positive means "this column has a zone volume"; the volume spans
     * {@code [surface - half, surface + half)}.
     */
    public static int zoneHeight(double noiseValue, int surfaceHeight) {
        return (int) (noiseValue * surfaceHeight / 3.0) - 1;
    }
}
