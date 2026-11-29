package net.jhjack.infinity.world.special.g20;

/**
 * The registry-free rules of 20w14inf's {@code G20} ({@code /warp retro}): the "vaporwave" height
 * field and the lime section grid that is drawn through the black concrete.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G20.Generator extends ChunkGenerator&lt;NoneGeneratorSettings&gt; {
 *     private final PerlinSimplexNoise noise =
 *             new PerlinSimplexNoise(new WorldgenRandom(1234L), IntStream.rangeClosed(-5, 0));
 *
 *     void fillFromNoise(..) {
 *         for (int i = 0; i &lt; 16; i++)
 *           for (int j = 0; j &lt; 16; j++) {
 *             double d0 = 64.0 + (noise.getValue(chunkX + i / 16.0F, chunkZ + j / 16.0F, false) + 1.0) * 20.0;
 *             for (int k = 0; k &lt; d0; k++)
 *               setBlockState((i, k, j), i != 0 &amp;&amp; k % 16 != 0 &amp;&amp; j != 0 ? BLACK_CONCRETE : LIME_CONCRETE);
 *           }
 *     }
 *     int  getSpawnHeight() { return 100; }
 * }
 * </pre>
 *
 * <p>So the world is a black concrete slab 64–104 blocks tall whose chunk sections are outlined in
 * lime concrete: {@code x % 16 == 0}, {@code z % 16 == 0} and {@code y % 16 == 0} (the original tests
 * the <i>chunk-local</i> {@code i}/{@code j}, which is the same as the world grid because chunk
 * origins are multiples of 16).
 *
 * <h2>What is pinned here</h2>
 * Everything that does not need a block registry: the height formula, the "top solid block" rule and
 * the grid test. The block palette ({@code black_concrete}/{@code lime_concrete}) lives in
 * {@link G20RetroGenerator}; the seeded noise lives there too, because 26.3 has no
 * {@code PerlinSimplexNoise} (see that class' javadoc).
 */
public final class G20RetroTerrain {

    /** The 20w14 section size: the lime grid repeats every 16 blocks on all three axes. */
    public static final int GRID = 16;

    /** {@code 64.0} of {@code 64.0 + (noise + 1.0) * 20.0}. */
    public static final int BASE_HEIGHT = 64;

    /** {@code 20.0} of {@code 64.0 + (noise + 1.0) * 20.0}. */
    public static final int NOISE_HEIGHT = 20;

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;

    /** 1.16 world height of this dimension. */
    public static final int GEN_DEPTH = 256;

    /** The highest y a column can reach ({@link #MIN_Y} + {@link #GEN_DEPTH} - 1). */
    public static final int MAX_Y = MIN_Y + GEN_DEPTH - 1;

    /** Highest {@code d0} the formula can produce ({@code 64 + 2 * 20}). */
    public static final double MAX_COLUMN_HEIGHT = BASE_HEIGHT + 2.0 * NOISE_HEIGHT;

    private G20RetroTerrain() {}

    /**
     * {@code d0} of the original: {@code 64.0 + (noise + 1.0) * 20.0}.
     *
     * <p>The noise is clamped to {@code [-1, 1]} first. 1.16's {@code PerlinSimplexNoise} is
     * normalised to that interval; the 26.3 replacement ({@link G20RetroGenerator}) is normalised the
     * same way, and clamping keeps a slightly out-of-range octave sum from producing a column taller
     * than {@link #MAX_Y}.
     *
     * @param noise the noise sample at {@code (chunkX + localX/16, chunkZ + localZ/16)}
     * @return the {@code d0} of the original, always inside {@code [64, 104]}
     */
    public static double columnHeight(double noise) {
        double clamped = Math.max(-1.0, Math.min(1.0, noise));
        return BASE_HEIGHT + (clamped + 1.0) * NOISE_HEIGHT;
    }

    /**
     * The y of the highest solid block of a column.
     *
     * <p>The original writes {@code k = 0, 1, ...} while {@code k < d0}, so a fractional {@code d0}
     * of {@code 84.3} fills {@code y = 0..84} and an exact {@code 84.0} fills {@code 0..83}. That is
     * {@code ceil(d0) - 1}, clamped into the world.
     *
     * @param columnHeight {@code d0} from {@link #columnHeight(double)}
     * @return the highest {@code y} that carries a block, or {@link #MIN_Y} for an empty column
     */
    public static int topSolidY(double columnHeight) {
        int top = (int) Math.ceil(columnHeight) - 1;
        return Math.max(MIN_Y, Math.min(MAX_Y, top));
    }

    /**
     * True where the original writes lime concrete instead of black concrete.
     *
     * <p>{@code i != 0 && k % 16 != 0 && j != 0} selects black; everything else (the three section
     * planes) is lime. Uses {@link Math#floorMod} so the rule keeps working for negative
     * coordinates (the dimension is infinite in x/z).
     */
    public static boolean isGridLine(int x, int y, int z) {
        return Math.floorMod(x, GRID) == 0
                || Math.floorMod(y, GRID) == 0
                || Math.floorMod(z, GRID) == 0;
    }

    /**
     * The noise sample x of a world column: {@code chunkX + localX / 16.0}.
     *
     * <p>The original samples <b>per chunk section</b>, not per world block: two adjacent columns in
     * different chunks are not continuous. Keeping the original expression means the terrain of a
     * chunk depends only on that chunk's position, which is what makes the port deterministic
     * regardless of generation order.
     */
    public static double sampleX(int blockX) {
        return (blockX >> 4) + (blockX & (GRID - 1)) / (double) GRID;
    }

    /** The noise sample z of a world column; see {@link #sampleX(int)}. */
    public static double sampleZ(int blockZ) {
        return (blockZ >> 4) + (blockZ & (GRID - 1)) / (double) GRID;
    }

    /** {@code retro (1384344230)} as a one-liner, for the generator's debug screen line. */
    public static String describe() {
        return "retro(grid=" + GRID + ", height=" + BASE_HEIGHT + ".." + (int) MAX_COLUMN_HEIGHT + ")";
    }
}
