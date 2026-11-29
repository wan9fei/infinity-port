package net.jhjack.infinity.worldgen;

/**
 * Deterministic, dependency-free value noise used by the per-dimension generator.
 *
 * <p>Deliberately <b>not</b> a Minecraft class: the terrain of a 20w14 dimension must be
 * reproducible from its {@code generatorSeed} alone, and the range/seed behaviour has to be
 * unit-testable without bootstrapping a registry. The algorithm is a plain hash based value
 * noise with a smoothstep fade, summed over three octaves — no look-up tables, no
 * {@code java.util.Random} state, therefore thread safe and stateless apart from the seed.
 *
 * <p>Contract:
 * <ul>
 *   <li>{@link #noise2(double, double)} and {@link #noise3(double, double, double)} return a
 *       value in {@code [-1, 1]};</li>
 *   <li>the same seed and coordinates always produce the same value ({@code ==} on doubles,
 *       not just {@code equals});</li>
 *   <li>different seeds produce different fields (asserted in {@code InfinityNoiseTest});</li>
 *   <li>both methods are continuous across integer lattice boundaries (smoothstep fade).</li>
 * </ul>
 *
 * <p>The <i>1.16 original</i> used {@code PerlinNoise}/{@code OctavePerlinNoise} with the
 * dimension RNG; reproducing it block for block is out of scope (see
 * {@code docs/plan/70-m2a2-brief.md} §6), so this class only has to look plausible and stay
 * stable per id.
 */
public final class InfinityNoise {

    /** Octave count; more octaves add detail, cost and an extra hash per sample. */
    private static final int OCTAVES = 3;

    /** Frequency multiplier between octaves (irrational-ish so the lattice never repeats). */
    private static final double LACUNARITY = 2.03;

    /** Amplitude multiplier between octaves. */
    private static final double PERSISTENCE = 0.5;

    /** Sum of {@code PERSISTENCE^i} for {@link #OCTAVES}, used to normalise back into [-1, 1]. */
    private static final double NORMALISER = normaliser();

    private final long seed;

    /**
     * @param seed the dimension's {@code generatorSeed}; every dimension therefore gets its own
     *             stable terrain field
     */
    public InfinityNoise(long seed) {
        this.seed = seed;
    }

    /** The seed this instance was built with, for debug output and codecs. */
    public long seed() {
        return seed;
    }

    // ---------------------------------------------------------------------------------------
    // Public sampling
    // ---------------------------------------------------------------------------------------

    /**
     * 2D value noise in {@code [-1, 1]}.
     *
     * @param x world-ish x (the caller applies its own frequency)
     * @param z world-ish z
     */
    public double noise2(double x, double z) {
        double sum = 0.0;
        double amplitude = 1.0;
        double frequency = 1.0;
        for (int octave = 0; octave < OCTAVES; octave++) {
            // Rotate the field per octave so the lattice lines of consecutive octaves do not line
            // up into visible grid artefacts.
            double rx = x * frequency + octave * 31.416;
            double rz = z * frequency + octave * 17.234;
            sum += amplitude * value2(rx, rz);
            amplitude *= PERSISTENCE;
            frequency *= LACUNARITY;
        }
        return clamp(sum / NORMALISER);
    }

    /**
     * 3D value noise in {@code [-1, 1]}.
     *
     * @param x world-ish x
     * @param y world-ish y (this is what makes caves and floating islands possible)
     * @param z world-ish z
     */
    public double noise3(double x, double y, double z) {
        double sum = 0.0;
        double amplitude = 1.0;
        double frequency = 1.0;
        for (int octave = 0; octave < OCTAVES; octave++) {
            double rx = x * frequency + octave * 31.416;
            double ry = y * frequency + octave * 11.873;
            double rz = z * frequency + octave * 17.234;
            sum += amplitude * value3(rx, ry, rz);
            amplitude *= PERSISTENCE;
            frequency *= LACUNARITY;
        }
        return clamp(sum / NORMALISER);
    }

    // ---------------------------------------------------------------------------------------
    // Lattice sampling
    // ---------------------------------------------------------------------------------------

    /** Single-octave 2D value noise at {@code (x, z)}, in {@code [-1, 1]}. */
    private double value2(double x, double z) {
        long x0 = floor(x);
        long z0 = floor(z);
        double fx = smoothstep(x - x0);
        double fz = smoothstep(z - z0);

        double v00 = hashUnit(x0, 0L, z0, 0L);
        double v10 = hashUnit(x0 + 1, 0L, z0, 0L);
        double v01 = hashUnit(x0, 0L, z0 + 1, 0L);
        double v11 = hashUnit(x0 + 1, 0L, z0 + 1, 0L);

        double bottom = lerp(v00, v10, fx);
        double top = lerp(v01, v11, fx);
        return lerp(bottom, top, fz) * 2.0 - 1.0;
    }

    /** Single-octave 3D value noise at {@code (x, y, z)}, in {@code [-1, 1]}. */
    private double value3(double x, double y, double z) {
        long x0 = floor(x);
        long y0 = floor(y);
        long z0 = floor(z);
        double fx = smoothstep(x - x0);
        double fy = smoothstep(y - y0);
        double fz = smoothstep(z - z0);

        // Interpolate the eight corners: x first, then y, then z.
        double c000 = hashUnit(x0, y0, z0, 1L);
        double c100 = hashUnit(x0 + 1, y0, z0, 1L);
        double c010 = hashUnit(x0, y0 + 1, z0, 1L);
        double c110 = hashUnit(x0 + 1, y0 + 1, z0, 1L);
        double c001 = hashUnit(x0, y0, z0 + 1, 1L);
        double c101 = hashUnit(x0 + 1, y0, z0 + 1, 1L);
        double c011 = hashUnit(x0, y0 + 1, z0 + 1, 1L);
        double c111 = hashUnit(x0 + 1, y0 + 1, z0 + 1, 1L);

        double x00 = lerp(c000, c100, fx);
        double x10 = lerp(c010, c110, fx);
        double x01 = lerp(c001, c101, fx);
        double x11 = lerp(c011, c111, fx);
        double y0v = lerp(x00, x10, fy);
        double y1v = lerp(x01, x11, fy);
        return lerp(y0v, y1v, fz) * 2.0 - 1.0;
    }

    // ---------------------------------------------------------------------------------------
    // Hashing
    // ---------------------------------------------------------------------------------------

    /**
     * Hashes the lattice cell {@code (x, y, z)} and a salt into a uniform double in {@code [0, 1)}.
     *
     * <p>SplitMix64 finalisers: cheap, avalanche well and are identical on every JVM (no
     * {@code Math.sin}-style platform dependence, no {@code Random} object per sample).
     */
    private double hashUnit(long x, long y, long z, long salt) {
        long h = seed + salt * 0x9E3779B97F4A7C15L;
        h = mix(h ^ (x * 0xC2B2AE3D27D4EB4FL));
        h = mix(h ^ (y * 0x165667B19E3779F9L));
        h = mix(h ^ (z * 0x27D4EB2F165667C5L));
        // 53 significant bits: exactly the mantissa width of a double, so this is uniform in [0,1).
        return (h >>> 11) * 0x1.0p-53;
    }

    private static long mix(long value) {
        long h = value;
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return h;
    }

    // ---------------------------------------------------------------------------------------
    // Math helpers
    // ---------------------------------------------------------------------------------------

    private static long floor(double value) {
        long truncated = (long) value;
        return value < truncated ? truncated - 1 : truncated;
    }

    /** Smoothstep fade {@code 3t² - 2t³}: C1 continuous, so terrain has no hard ridges. */
    private static double smoothstep(double t) {
        return t * t * (3.0 - 2.0 * t);
    }

    private static double lerp(double a, double b, double t) {
        return a + t * (b - a);
    }

    private static double clamp(double value) {
        return value < -1.0 ? -1.0 : (value > 1.0 ? 1.0 : value);
    }

    private static double normaliser() {
        double sum = 0.0;
        double amplitude = 1.0;
        for (int octave = 0; octave < OCTAVES; octave++) {
            sum += amplitude;
            amplitude *= PERSISTENCE;
        }
        return sum;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof InfinityNoise noise && seed == noise.seed;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(seed);
    }

    @Override
    public String toString() {
        return "InfinityNoise[seed=" + seed + ", octaves=" + OCTAVES + "]";
    }
}
