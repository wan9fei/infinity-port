package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;

/**
 * 1.16's {@code net.minecraft.world.level.levelgen.synth.PerlinNoise} (the octave-list flavour),
 * ported verbatim from {@code reference/20w14-deobf/.../synth/PerlinNoise.java}.
 *
 * <h2>Why this class exists</h2>
 * 20w14's {@code MultiNoiseBiomeSource} samples <b>four perlin noises</b> to place a biome:
 *
 * <pre>
 * temperature : new PerlinNoise(new WorldgenRandom(seed + 0), [-8..-1])
 * humidity    : new PerlinNoise(new WorldgenRandom(seed + 1), [-8..-1])
 * altitude    : new PerlinNoise(new WorldgenRandom(seed + 2), [-9..-1])
 * weirdness   : new PerlinNoise(new WorldgenRandom(seed + 3), [-8..-1])
 * </pre>
 *
 * <p>{@code WorldgenRandom(long)} is literally {@code super(seed)}, i.e. {@code java.util.Random}
 * (only {@code consumeCount} differs, and consuming one LCG step is what {@code nextInt()} does
 * too), so a plain {@link Random} reproduces the same stream.
 *
 * <h2>Faithfulness</h2>
 * The constructor's draw order is load bearing and is copied line for line:
 *
 * <ol>
 *   <li>one {@link ImprovedNoise116} is always created first (3 doubles + 256 ints);</li>
 *   <li>the remaining octave slots either get their own {@code ImprovedNoise} or consume exactly
 *       {@code 262} RNG steps ({@code WorldgenRandom#consumeCount(262)});</li>
 *   <li>when the highest octave is positive, a second stream seeded from
 *       {@code (long)(firstNoise.noise(0,0,0,0,0) * 9.223372E18F)} fills the lower octaves.</li>
 * </ol>
 *
 * <p>{@code getValue} then walks the octave array from the highest frequency downwards, halving the
 * input factor and doubling the amplitude each step. The four 20w14 biome noises all end at octave
 * {@code -1}, so the third step never runs for them; the code is kept anyway so the class is a real
 * port rather than a special case that would silently break for other octave sets.
 */
public final class PerlinNoise116 {

    private final ImprovedNoise116[] noiseLevels;
    private final double highestFreqValueFactor;
    private final double highestFreqInputFactor;
    private final List<Integer> octaves;

    /**
     * @param random  the RNG stream (a {@code new Random(seed)} in 20w14)
     * @param octaves the octave set, e.g. {@code -8..-1}; duplicates are removed and the set is sorted
     *                like the original's {@code IntRBTreeSet}
     */
    public PerlinNoise116(Random random, Collection<Integer> octaves) {
        TreeSet<Integer> sorted = new TreeSet<>(octaves);
        if (sorted.isEmpty()) {
            throw new IllegalArgumentException("Need some octaves!");
        }
        this.octaves = List.copyOf(new ArrayList<>(sorted));
        int i = -sorted.first();
        int j = sorted.last();
        int k = i + j + 1;
        if (k < 1) {
            throw new IllegalArgumentException("Total number of octaves needs to be >= 1");
        }

        ImprovedNoise116 first = new ImprovedNoise116(random);
        int l = j; // the octave the *first* noise belongs to; only used for the positive-octave path
        this.noiseLevels = new ImprovedNoise116[k];
        if (j >= 0 && j < k && sorted.contains(0)) {
            this.noiseLevels[j] = first;
        }
        for (int i1 = j + 1; i1 < k; i1++) {
            if (i1 >= 0 && sorted.contains(l - i1)) {
                this.noiseLevels[i1] = new ImprovedNoise116(random);
            } else {
                consume(random, 262);
            }
        }
        if (j > 0) {
            long seed = (long) (first.noise(0.0, 0.0, 0.0, 0.0, 0.0) * 9.223372E18F);
            Random second = new Random(seed);
            for (int j1 = l - 1; j1 >= 0; j1--) {
                if (j1 < k && sorted.contains(l - j1)) {
                    this.noiseLevels[j1] = new ImprovedNoise116(second);
                } else {
                    consume(second, 262);
                }
            }
        }
        this.highestFreqInputFactor = Math.pow(2.0, j);
        this.highestFreqValueFactor = 1.0 / (Math.pow(2.0, k) - 1.0);
    }

    /** {@code WorldgenRandom#consumeCount(n)}: {@code n} LCG steps, i.e. {@code n × nextInt()}. */
    private static void consume(Random random, int count) {
        for (int i = 0; i < count; i++) {
            random.nextInt();
        }
    }

    /** Convenience factory for an inclusive octave range, e.g. {@code range(-8, -1)}. */
    public static PerlinNoise116 ofRange(Random random, int firstOctave, int lastOctave) {
        List<Integer> octaves = new ArrayList<>(lastOctave - firstOctave + 1);
        for (int i = firstOctave; i <= lastOctave; i++) {
            octaves.add(i);
        }
        return new PerlinNoise116(random, octaves);
    }

    /** {@code getValue(x, y, z)} with {@code y = 0} — what {@code MultiNoiseBiomeSource} calls. */
    public double getValue(double x, double y, double z) {
        return getValue(x, y, z, 0.0, 0.0, false);
    }

    /** The full original entry point (the extra arguments only matter for surface-noise callers). */
    public double getValue(double x, double y, double z, double yFreqScale, double yFreqOffset,
                           boolean useYOffset) {
        double value = 0.0;
        double inputFactor = this.highestFreqInputFactor;
        double valueFactor = this.highestFreqValueFactor;
        for (ImprovedNoise116 noise : this.noiseLevels) {
            if (noise != null) {
                value += noise.noise(wrap(x * inputFactor),
                        useYOffset ? -noise.yo : wrap(y * inputFactor),
                        wrap(z * inputFactor),
                        yFreqScale * inputFactor, yFreqOffset * inputFactor) * valueFactor;
            }
            inputFactor /= 2.0;
            valueFactor *= 2.0;
        }
        return value;
    }

    /** {@code PerlinNoise#wrap}: keeps the input inside one period of the noise lattice. */
    public static double wrap(double value) {
        return value - floor(value / 3.3554432E7 + 0.5) * 3.3554432E7;
    }

    /** The octave set this instance was built from (diagnostics and unit tests). */
    public List<Integer> octaves() {
        return this.octaves;
    }

    /** Number of {@link ImprovedNoise116} slots ({@code -first + last + 1}); {@code null} slots included. */
    public int levelCount() {
        return this.noiseLevels.length;
    }

    /** How many slots actually hold a noise (a hole consumes RNG instead). */
    public int populatedLevels() {
        int count = 0;
        for (ImprovedNoise116 noise : this.noiseLevels) {
            if (noise != null) {
                count++;
            }
        }
        return count;
    }

    /** {@code Mth.lfloor}. */
    static double floor(double value) {
        double d = Math.floor(value);
        return d;
    }
}
