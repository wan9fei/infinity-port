package net.jhjack.infinity.world.special.g21;

/**
 * The registry-free constants and rules of 20w14inf's {@code G21} ({@code /warp terminal}).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G21.Generator extends ChunkGenerator&lt;NoneGeneratorSettings&gt; {
 *     void fillFromNoise(..) {                       // a 16-block-tall slab of black concrete
 *         for (int i = 0; i &lt; 16; i++)
 *           for (int j = 0; j &lt; 16; j++)
 *             for (int k = 0; k &lt; 16; k++)
 *               chunkaccess.setBlockState((i, k, j), BLACK_CONCRETE);
 *     }
 *     void applyBiomeDecoration(WorldGenRegion region) {
 *         if (region.getCenterX() == 0 &amp;&amp; region.getCenterZ() == 0) {
 *             BlockPos pos = new BlockPos(0, 15, 0);
 *             template.placeInWorld(region, pos, pos, new StructurePlaceSettings(), 4);
 *         }
 *     }
 *     int getSpawnHeight() { return 30; }
 * }
 * </pre>
 * with {@code template = structureManager.getOrCreate(new ResourceLocation("command.com"))}.
 *
 * <p>The structure {@code command.com.nbt} is a 32×1×12 slice: {@code minecraft:lime_concrete} spells
 * the {@code C:\} prompt and {@code minecraft:cursor} blocks form the blinking {@code _}. The block
 * {@code cursor} is one of the three blocks 20w14 registered on top of 1.16, so the shipped asset
 * names it {@code minecraft:cursor} while the port registers it as {@code infinity:cursor}; see
 * {@link G21TerminalTemplate} for the namespace remap.
 */
public final class G21TerminalPlan {

    /** The original fills {@code k = 0 .. 15}: sixteen layers of black concrete. */
    public static final int FILL_DEPTH = 16;

    /** The highest black concrete block, i.e. where the terminal structure sits. */
    public static final int FILL_TOP_Y = FILL_DEPTH - 1;

    /** {@code new BlockPos(0, 15, 0)} of the original. */
    public static final int STRUCTURE_X = 0;
    public static final int STRUCTURE_Y = 15;
    public static final int STRUCTURE_Z = 0;

    /** Only chunk {@code (0, 0)} carries the terminal. */
    public static final int STRUCTURE_CHUNK_X = 0;
    public static final int STRUCTURE_CHUNK_Z = 0;

    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = 30;

    /** The arrival y: standing on top of the black slab ({@link #FILL_TOP_Y} + 1). */
    public static final int SPAWN_Y = FILL_TOP_Y + 1;

    /** Namespace of the original {@code command.com} structure inside this mod. */
    public static final String STRUCTURE_NAMESPACE = "infinity";

    /** Path of the structure: {@code data/infinity/structure/command.com.nbt}. */
    public static final String STRUCTURE_PATH = "command.com";

    /** The block the terminal's cursor glyphs are made of. */
    public static final String CURSOR_BLOCK_116 = "minecraft:cursor";

    /** The block the port registers for {@link #CURSOR_BLOCK_116}. */
    public static final String CURSOR_BLOCK_263 = "infinity:cursor";

    /** The prompt material of the original. */
    public static final String PROMPT_BLOCK = "minecraft:lime_concrete";

    private G21TerminalPlan() {}

    /** {@code worldgenregion.getCenterX() == 0 && getCenterZ() == 0} of the original. */
    public static boolean isTerminalChunk(int chunkX, int chunkZ) {
        return chunkX == STRUCTURE_CHUNK_X && chunkZ == STRUCTURE_CHUNK_Z;
    }

    /** True for the y range the original fills with black concrete. */
    public static boolean isTerminalLayer(int y) {
        return y >= 0 && y < FILL_DEPTH;
    }

    /** The full {@code namespace:path} of the shipped structure asset. */
    public static String structureId() {
        return STRUCTURE_NAMESPACE + ":" + STRUCTURE_PATH;
    }
}
