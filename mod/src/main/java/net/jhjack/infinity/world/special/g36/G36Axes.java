package net.jhjack.infinity.world.special.g36;

/**
 * The pure logic of 20w14inf's {@code G36} ({@code /warp origin}, id {@code 107712651}): a diamond
 * block at the origin with three four-block axes growing out of it, i.e. the F3 coordinate cross.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * // G36.Generator#fillFromNoise
 * if (chunkPos.x == 0 &amp;&amp; chunkPos.z == 0) {
 *    chunk.setBlockState(new BlockPos(0, 0, 0), Blocks.DIAMOND_BLOCK);
 *    for (int i = 1; i &lt;= 4; i++) {
 *       chunk.setBlockState(new BlockPos(0, i, 0), Blocks.LIME_STAINED_GLASS);   // +Y
 *       chunk.setBlockState(new BlockPos(i, 0, 0), Blocks.RED_STAINED_GLASS);    // +X
 *       chunk.setBlockState(new BlockPos(0, 0, i), Blocks.BLUE_STAINED_GLASS);   // +Z
 *    }
 * }
 * </pre>
 *
 * <p>The axis colours follow the F3 cross' convention: +X red, +Y lime, +Z blue (the original's
 * {@code Blocks.RED_STAINED_GLASS}, {@code LIME_STAINED_GLASS} and {@code BLUE_STAINED_GLASS}).
 * Only the negative-free half of each axis exists, and every other chunk of the dimension is void.
 */
public final class G36Axes {

    /** {@code for (int i = 1; i <= 4; i++)}: the axes are four blocks long. */
    public static final int AXIS_LENGTH = 4;
    /** The origin block's Y (the cross sits on the world floor). */
    public static final int ORIGIN_Y = 0;

    private G36Axes() {}

    /** What lives at a position, so the generator can map it to a block without Minecraft types here. */
    public enum Kind {
        /** {@code Blocks.DIAMOND_BLOCK} at {@code (0,0,0)}. */
        ORIGIN,
        /** {@code Blocks.LIME_STAINED_GLASS} on {@code +Y}. */
        AXIS_Y,
        /** {@code Blocks.RED_STAINED_GLASS} on {@code +X}. */
        AXIS_X,
        /** {@code Blocks.BLUE_STAINED_GLASS} on {@code +Z}. */
        AXIS_Z,
        /** Nothing. */
        AIR
    }

    /** True when the given position belongs to the cross (used to skip the void fast). */
    public static boolean isAxis(int x, int y, int z) {
        return kindAt(x, y, z) != Kind.AIR;
    }

    /** The block kind at {@code (x, y, z)}. */
    public static Kind kindAt(int x, int y, int z) {
        if (x == 0 && y == ORIGIN_Y && z == 0) {
            return Kind.ORIGIN;
        }
        if (x == 0 && z == 0 && y >= 1 && y <= AXIS_LENGTH) {
            return Kind.AXIS_Y;
        }
        if (y == ORIGIN_Y && z == 0 && x >= 1 && x <= AXIS_LENGTH) {
            return Kind.AXIS_X;
        }
        if (x == 0 && y == ORIGIN_Y && z >= 1 && z <= AXIS_LENGTH) {
            return Kind.AXIS_Z;
        }
        return Kind.AIR;
    }

    /** The number of blocks of the cross: {@code 1 + 3 * 4}. */
    public static int blockCount() {
        return 1 + 3 * AXIS_LENGTH;
    }

    /** True for the only chunk of the dimension that is not empty. */
    public static boolean isOriginChunk(int chunkX, int chunkZ) {
        return chunkX == 0 && chunkZ == 0;
    }
}
