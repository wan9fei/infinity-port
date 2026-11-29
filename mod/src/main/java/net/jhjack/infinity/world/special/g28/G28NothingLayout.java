package net.jhjack.infinity.world.special.g28;

import net.minecraft.core.BlockPos;

/**
 * The pure constants and coordinate formulas of 20w14inf's {@code G28} ({@code /warp nothing}, id
 * {@code 1036032341}).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G28.Generator extends ChunkGenerator&lt;NoneGeneratorSettings&gt; {
 *     void applyBiomeDecoration(WorldGenRegion region) {
 *         if (region.getCenterX() == 31415 &amp;&amp; region.getCenterZ() == 92653) {
 *             BlockPos pos = new BlockPos(region.getCenterX() * 16, 100, region.getCenterZ() * 16);
 *             chunk.setBlockState(new BlockPos(x * 16, 99, z * 16), Blocks.GRASS_BLOCK...);
 *             chunk.setBlockState(pos, Blocks.ACACIA_SIGN...);
 *             SignBlockEntity sign = new SignBlockEntity();
 *             sign.setMessage(1, "Ha! I lied!");
 *             sign.setMessage(2, "This isn't nothing!");
 *             chunk.setBlockEntity(pos, sign);
 *         }
 *     }
 * }
 * </pre>
 *
 * <p>Everything else is empty ({@code fillFromNoise}, {@code buildSurfaceAndBedrock},
 * {@code applyCarvers} all do nothing), the biome is {@code minecraft:the_void}, the ambient light
 * argument is {@code 1.5F} and the spawn height is 0.
 *
 * <h2>Where the coordinates come from</h2>
 * Concatenated, the two chunk coordinates give the first ten digits of pi:
 * {@code "31415" + "92653" = "3141592653"} and pi = 3.<b>141592653</b>589793..., i.e. {@code 31415}
 * are the first five significant digits (3.1415) and {@code 92653} the next five decimals. The
 * easter egg - the single block of the "nothing" dimension - therefore sits at chunk
 * {@code (31415, 92653)} = block {@code (502640, 1482448)}: five hundred thousand blocks from the
 * origin, i.e. effectively unfindable without reading the source. That is the joke; {@code "Ha! I
 * lied!"} is the punchline.
 *
 * <p>Note the sign is <b>acacia</b> (orange), not the oak sign of G29.
 *
 * <p>Pure data: no level, no registry, so the layout is unit tested without a Minecraft bootstrap.
 */
public final class G28NothingLayout {

    /** Chunk x of the only block: {@code 31415}, the first five digits of pi after the point. */
    public static final int CHUNK_X = 31415;
    /** Chunk z of the only block: {@code 92653}, the next five digits of pi. */
    public static final int CHUNK_Z = 92653;

    /** Block x of the easter egg: {@code 31415 * 16 = 502640}. */
    public static final int BLOCK_X = CHUNK_X * 16;
    /** Block z of the easter egg: {@code 92653 * 16 = 1482448}. */
    public static final int BLOCK_Z = CHUNK_Z * 16;

    /** y of the single grass block. */
    public static final int GRASS_Y = 99;
    /** y of the sign, directly on top of the grass block. */
    public static final int SIGN_Y = 100;

    /** {@code sign.setMessage(1, ...)}. */
    public static final String SIGN_LINE_1 = "Ha! I lied!";
    /** {@code sign.setMessage(2, ...)}. */
    public static final String SIGN_LINE_2 = "This isn't nothing!";

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** {@code logicalHeight} of the 1.16 void world. */
    public static final int LOGICAL_HEIGHT = HEIGHT;
    /** {@code NoneGeneratorSettings} has no sea. */
    public static final int SEA_LEVEL = 0;
    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = 0;
    /** {@code SpecialDimensionBase(level, type, 1.5F)}: brighter than the overworld. */
    public static final float AMBIENT_LIGHT = 1.5F;

    /**
     * Feet y of the arrival point.
     *
     * <p>The grass block at {@link #GRASS_Y} is the only floor; a standing sign has no collision, so
     * the player stands inside the sign at {@link #SIGN_Y} on top of the grass block.
     */
    public static final int SPAWN_Y = SIGN_Y;

    private G28NothingLayout() {}

    /** True for the one chunk of the dimension ({@code 31415/92653}). */
    public static boolean isEasterEggChunk(int chunkX, int chunkZ) {
        return chunkX == CHUNK_X && chunkZ == CHUNK_Z;
    }

    /** The grass block of the easter egg: {@code (502640, 99, 1482448)}. */
    public static BlockPos grassPos() {
        return new BlockPos(BLOCK_X, GRASS_Y, BLOCK_Z);
    }

    /** The acacia sign of the easter egg: {@code (502640, 100, 1482448)}. */
    public static BlockPos signPos() {
        return new BlockPos(BLOCK_X, SIGN_Y, BLOCK_Z);
    }

    /** The arrival point: standing on the grass block, inside the (collision-less) sign. */
    public static BlockPos spawn() {
        return new BlockPos(BLOCK_X, SPAWN_Y, BLOCK_Z);
    }

    /**
     * The {@code n}-th decimal digit of pi (0-based, {@code piDigit(0) = 1} of "3.14159...").
     *
     * <p>Only used by the unit test to prove that the chunk coordinates really are the first ten
     * decimals; the constants above are the source of truth at runtime.
     */
    public static int piDigit(int n) {
        // pi to 20 decimals: 3.14159265358979323846
        String decimals = "14159265358979323846";
        if (n < 0 || n >= decimals.length()) {
            throw new IndexOutOfBoundsException("pi decimal " + n);
        }
        return decimals.charAt(n) - '0';
    }
}
