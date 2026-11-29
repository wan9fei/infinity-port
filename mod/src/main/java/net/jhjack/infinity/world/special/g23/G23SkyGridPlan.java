package net.jhjack.infinity.world.special.g23;

/**
 * The registry-free geometry of 20w14inf's {@code G23} ({@code /warp skygrid}), the SethBling
 * "SkyGrid": one block every four blocks on all three axes, for the whole 256-block-tall world.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G23.Generator extends ChunkGenerator&lt;NoneGeneratorSettings&gt; {
 *     void fillFromNoise(..) {
 *         WorldgenRandom random = new WorldgenRandom();
 *         random.setBaseChunkSeed(chunkPos.x, chunkPos.z);
 *         for (int i = 0; i &lt; 16; i += 4)
 *           for (int j = 0; j &lt; 256; j += 4)
 *             for (int k = 0; k &lt; 16; k += 4) {
 *               Block block = Registry.BLOCK.getRandom(random);
 *               BlockState state = Util.randomObject(random, block.getStateDefinition().getPossibleStates());
 *               chunkaccess.setBlockState(new BlockPos(i, j, k), state, false);
 *             }
 *     }
 *     int getSpawnHeight() { return 100; }
 * }
 * </pre>
 *
 * <p>The grid is aligned to the world axes, not to the chunk: the original iterates <i>local</i>
 * {@code i}/{@code k} with a step of 4, and chunk origins are multiples of 16, so
 * {@code worldX % 4 == 0} and {@code worldZ % 4 == 0} hold for every written block.
 *
 * <p>Two consequences worth spelling out because they look like bugs:
 * <ul>
 *   <li><b>Every block</b> of the 1.16 registry participates, air included (about one cell in a
 *       thousand is air, which is what makes a SkyGrid feel sparse) and creative/command-only blocks
 *       (barrier, command block, structure block, light, ...) included;</li>
 *   <li>the block <b>state</b> is random too, which is where the documented "waterlogged, powered,
 *       sloped rail, upper door half" come from — the original just picks any of the block's possible
 *       states, and so does the port.</li>
 * </ul>
 */
public final class G23SkyGridPlan {

    /** The original's step: {@code i += 4}, {@code j += 4}, {@code k += 4}. */
    public static final int SPACING = 4;

    /** 1.16 world bottom. */
    public static final int MIN_Y = 0;

    /** 1.16 world height; the original loops {@code j < 256}. */
    public static final int GEN_DEPTH = 256;

    /** One chunk is 16 blocks wide: a 4-block grid has four cells per axis. */
    public static final int CELLS_PER_AXIS = 16 / SPACING;

    /** 256 / 4: the vertical cell count. */
    public static final int LAYERS = GEN_DEPTH / SPACING;

    /** 4 × 64 × 4: how many grid blocks a chunk carries. */
    public static final int BLOCKS_PER_CHUNK = CELLS_PER_AXIS * LAYERS * CELLS_PER_AXIS;

    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = 100;

    /** Original {@code getBaseHeight()}: the flat grid has no real height map. */
    public static final int BASE_HEIGHT = 100;

    /** Salt of the per-chunk RNG (see {@link #chunkSeed(int, int)}). */
    public static final long CHUNK_SALT = 0x23726C1L;

    /** 1.16 {@code WorldgenRandom.setBaseChunkSeed} multipliers (same pair G06 uses). */
    public static final long CHUNK_SEED_X = 341873128712L;
    public static final long CHUNK_SEED_Z = 132897987541L;

    private G23SkyGridPlan() {}

    /**
     * True when {@code (x, y, z)} is one of the grid cells.
     *
     * <p>{@link Math#floorMod} keeps the rule correct for negative coordinates; {@code y} must also be
     * inside the 1.16 world, which is why the vertical test is not a plain modulo.
     */
    public static boolean isGridPoint(int x, int y, int z) {
        return y >= MIN_Y && y < GEN_DEPTH
                && Math.floorMod(x, SPACING) == 0
                && Math.floorMod(y, SPACING) == 0
                && Math.floorMod(z, SPACING) == 0;
    }

    /** The four local x/z offsets of a chunk ({@code 0, 4, 8, 12}). */
    public static int[] localOffsets() {
        return new int[] {0, SPACING, SPACING * 2, SPACING * 3};
    }

    /** The {@code localIndex}-th local offset, e.g. {@code localOffset(1) == 4}. */
    public static int localOffset(int localIndex) {
        if (localIndex < 0 || localIndex >= CELLS_PER_AXIS) {
            throw new IllegalArgumentException("local index " + localIndex + " outside 0.."
                    + (CELLS_PER_AXIS - 1));
        }
        return localIndex * SPACING;
    }

    /** The y of the {@code layer}-th grid layer, e.g. {@code layerY(32) == 128}. */
    public static int layerY(int layer) {
        if (layer < 0 || layer >= LAYERS) {
            throw new IllegalArgumentException("layer " + layer + " outside 0.." + (LAYERS - 1));
        }
        return layer * SPACING;
    }

    /** {@code skygrid(spacing=4, 1024 blocks/chunk)} as a one-liner. */
    public static String describe() {
        return "skygrid(spacing=" + SPACING + ", layers=" + LAYERS + ", blocks/chunk="
                + BLOCKS_PER_CHUNK + ")";
    }

    /**
     * The per-chunk RNG seed: the 1.16 chunk-seed multipliers mixed with a G23 salt.
     *
     * <p>1.16 used {@code WorldgenRandom.setBaseChunkSeed(chunkX, chunkZ)}, which mixes the
     * <i>world</i> seed in as well; a 20w14 grid chunk does not depend on the world seed (the same
     * coordinates always produce the same grid), so only the chunk position is mixed here — which is
     * also what makes the grid independent of generation order.
     */
    public static long chunkSeed(int chunkX, int chunkZ) {
        return (chunkX * CHUNK_SEED_X + chunkZ * CHUNK_SEED_Z) ^ CHUNK_SALT;
    }
}
