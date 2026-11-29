package net.jhjack.infinity.client;

/**
 * Deterministic 16x16 RGB noise table for the 20w14 {@code modifyLightmapColor} hook.
 *
 * <p>The original builds 256 {@code Vector3f}s from three {@code PerlinNoise} instances (octaves
 * {@code -3..0}, {@code -2..4}, {@code -5..0}) and, for every lightmap texel, does
 * {@code color += noise[y*16+x]; color.clamp(0,1)}. Those perlin tables are consumed from the
 * dimension's RNG stream, so an exact reproduction would require porting {@code PerlinNoise} and its
 * RNG draws; that is deliberately left as a TODO (the golden vectors only record the boolean, not
 * the 256 values).
 *
 * <p>The stand-in here is a deterministic, <b>smooth</b> value-noise field: two octaves (2x2 and
 * 4x4 lattices of hashed values per channel, smoothstep-interpolated to the 16x16 texture, weighted
 * 0.65/0.35). It is sampled exactly where 20w14 sampled its perlin field - at lightmap texture
 * coordinates (u = block light level, v = sky light level) - so the noise is spatially coherent
 * across neighbouring texels. A per-texel white hash was tried first (M5b) and produced a hard
 * checkerboard on the ground: with smooth lighting, neighbouring blocks sample neighbouring light
 * levels, and uncorrelated noise there turns every one-level difference into a different random
 * colour. 20w14's perlin field is smooth, which is why its result looks like soft grain.
 *
 * <p>The table is generated once per dimension and cached by {@link ClientSpecCache}; nothing on
 * the per-tick path allocates it again.
 *
 * <p>No Minecraft types are imported, so {@code LightmapNoiseTest} runs in the plain-JVM suite.
 */
public final class LightmapNoise {

    /** Lightmap texture edge length (26.3 {@code Lightmap.TEXTURE_SIZE}). */
    public static final int SIZE = 16;

    /** RGB channel count. */
    public static final int CHANNELS = 3;

    /** Number of floats in one {@link #table(int)} (256 RGB triples). */
    public static final int TABLE_LENGTH = SIZE * SIZE * CHANNELS;

    /**
     * Peak per-channel deviation, matching 20w14's perlin field.
     *
     * <p>The original builds {@code new PerlinNoise(rng, -3..0)} etc. and does
     * {@code color += noise; color.clamp(0, 1)} for every texel; 1.16's {@code PerlinNoise#getValue}
     * is a weighted average of {@code ImprovedNoise#noise} samples, i.e. bounded by {@code [-1, 1]}.
     * M5c had scaled this down to {@code +/-0.10} on the theory that the full range was "almost
     * unrecognisable", but at that amplitude the noise is invisible in practice: the 26.3 lightmap
     * for a lit surface is already near white (measured channel bytes 178-255 in a daylight dimension),
     * so adding up to 0.10 mostly clamps away and the feature reads as "not implemented". The table
     * is therefore generated at the original amplitude again; the value-noise field is smooth, so
     * this reads as soft coloured grain rather than a checkerboard.
     */
    public static final float AMPLITUDE = 1.0f;

    /**
     * Lattice sizes of the two value-noise octaves (texels per lattice cell = SIZE / size). The
     * coarse octave dominates so neighbouring light levels stay close; the fine octave adds just
     * enough detail to read as grain instead of a flat gradient.
     */
    private static final int[] OCTAVE_LATTICES = {2, 4};

    /** Weights of {@link #OCTAVE_LATTICES}; they sum to 1 so the table still peaks at AMPLITUDE. */
    private static final float[] OCTAVE_WEIGHTS = {0.65f, 0.35f};

    private static final long GOLDEN = 0x9E3779B97F4A7C15L;

    private LightmapNoise() {}

    /**
     * Index of a texel in the flat table, matching the original {@code lightmapNoise[y*16+x]}.
     *
     * @param blockLight block-light texture coordinate, {@code 0..15}
     * @param skyLight   sky-light texture coordinate, {@code 0..15}
     * @return the RGB triple offset ({@code 0 .. TABLE_LENGTH-3})
     */
    public static int index(int blockLight, int skyLight) {
        return (skyLight * SIZE + blockLight) * CHANNELS;
    }

    /**
     * The 16x16x3 noise table for one dimension (see the class javadoc for the algorithm).
     *
     * @param dimensionId the 20w14 dimension id (the spec's {@code id})
     * @return a new {@code float[768]}, every channel in {@code [-AMPLITUDE, +AMPLITUDE]}
     */
    public static float[] table(int dimensionId) {
        float[] table = new float[TABLE_LENGTH];
        for (int channel = 0; channel < CHANNELS; channel++) {
            for (int octave = 0; octave < OCTAVE_LATTICES.length; octave++) {
                int latticeEdge = OCTAVE_LATTICES[octave];
                float weight = OCTAVE_WEIGHTS[octave];
                float[] lattice = new float[latticeEdge * latticeEdge];
                for (int latticeY = 0; latticeY < latticeEdge; latticeY++) {
                    for (int latticeX = 0; latticeX < latticeEdge; latticeX++) {
                        lattice[latticeY * latticeEdge + latticeX] = unit(
                                dimensionId, channel, octave, latticeX, latticeY)
                                * 2.0f - 1.0f;
                    }
                }
                for (int y = 0; y < SIZE; y++) {
                    for (int x = 0; x < SIZE; x++) {
                        table[index(x, y) + channel] +=
                                sample(lattice, latticeEdge, x, y) * weight;
                    }
                }
            }
        }
        for (int i = 0; i < table.length; i++) {
            table[i] *= AMPLITUDE;
        }
        return table;
    }

    /** Bilinear smoothstep interpolation of one lattice octave at texel {@code (x, y)}. */
    private static float sample(float[] lattice, int latticeEdge, int x, int y) {
        float gridX = (float) x * latticeEdge / SIZE;
        float gridY = (float) y * latticeEdge / SIZE;
        int x0 = (int) Math.floor(gridX);
        int y0 = (int) Math.floor(gridY);
        float tx = smoothstep(gridX - x0);
        float ty = smoothstep(gridY - y0);
        float v00 = lattice[(y0 % latticeEdge) * latticeEdge + (x0 % latticeEdge)];
        float v10 = lattice[(y0 % latticeEdge) * latticeEdge + ((x0 + 1) % latticeEdge)];
        float v01 = lattice[((y0 + 1) % latticeEdge) * latticeEdge + (x0 % latticeEdge)];
        float v11 = lattice[((y0 + 1) % latticeEdge) * latticeEdge + ((x0 + 1) % latticeEdge)];
        float top = v00 + (v10 - v00) * tx;
        float bottom = v01 + (v11 - v01) * tx;
        return top + (bottom - top) * ty;
    }

    private static float smoothstep(float t) {
        return t * t * (3.0f - 2.0f * t);
    }

    private static float unit(int dimensionId, int channel, int octave, int latticeX, int latticeY) {
        // Multiply the id so all 32 bits contribute (a plain shift would drop the high bits).
        long seed = ((long) dimensionId * GOLDEN)
                ^ ((long) channel << 32)
                ^ ((long) octave << 24)
                ^ ((long) latticeY << 8)
                ^ latticeX;
        long mixed = mix(seed + GOLDEN);
        // Top 24 bits -> [0, 1).
        return (mixed >>> 40) * (1.0f / (float) (1 << 24));
    }

    /** SplitMix64 finaliser: cheap, deterministic, and identical on every platform. */
    static long mix(long value) {
        long z = value;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** Adds the texel noise to one channel and clamps the result to {@code 0..1}. */
    public static float apply(float channel, float noise) {
        float value = channel + noise;
        if (!(value >= 0.0f)) {
            return 0.0f;
        }
        return Math.min(value, 1.0f);
    }
}
