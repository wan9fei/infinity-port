package net.jhjack.infinity.world.special.g05;

/**
 * The Menger sponge of 20w14inf's {@code G05} ({@code /warp sponge}) — the exact predicate of
 * {@code G05.Generator#isInSponge}.
 *
 * <h2>Original</h2>
 * <pre>
 * private static boolean isInSponge(int i, int j, int k) {
 *     while (i != 0 || j != 0 || k != 0) {
 *         int l  = i % 3 == 1 ? 1 : 0;
 *         int i1 = j % 3 == 1 ? 1 : 0;
 *         int j1 = k % 3 == 1 ? 1 : 0;
 *         if (l + i1 + j1 &gt;= 2) return false;   // two coordinates in the middle third
 *         i /= 3; j /= 3; k /= 3;
 *     }
 *     return true;
 * }
 * </pre>
 *
 * <p>That is the standard recursive construction: a block is kept when, at every level of the base-3
 * expansion, at most one of its coordinates is {@code ≡ 1 (mod 3)}. The generating loop only runs for
 * chunks with {@code x >= 0 && z >= 0} (the {@code +X/+Z} quadrant) and for {@code y = 0..255}
 * ({@code G05.java:64-78}), so the sponge is a single 256³ corner block of the world.
 *
 * <p>Note on the documentation: the research summary calls this the {@code +X/+Y} side, but
 * {@code G05.java`} gates on the <i>chunk</i> {@code x} and {@code z}; the port follows the source
 * ({@code +X/+Z}), which is also the only reading that produces a single connected sponge.
 */
public final class MengerSponge {

    /** {@code for (int j = 0; j < 256; j++)} — the y loop is exclusive. */
    public static final int Y_LIMIT = 256;

    /** {@code chunkpos.x >= 0 && chunkpos.z >= 0}: only the +X/+Z quadrant is filled. */
    public static final int QUADRANT_MIN_CHUNK = 0;

    private MengerSponge() {}

    /** True when the original writes a {@code minecraft:sponge} block at this world position. */
    public static boolean isSponge(int x, int y, int z) {
        int i = x;
        int j = y;
        int k = z;
        while (i != 0 || j != 0 || k != 0) {
            int middleX = i % 3 == 1 ? 1 : 0;
            int middleY = j % 3 == 1 ? 1 : 0;
            int middleZ = k % 3 == 1 ? 1 : 0;
            if (middleX + middleY + middleZ >= 2) {
                return false;
            }
            i /= 3;
            j /= 3;
            k /= 3;
        }
        return true;
    }

    /** True when the chunk is inside the {@code +X/+Z} quadrant the generator fills. */
    public static boolean isGeneratedChunk(int chunkX, int chunkZ) {
        return chunkX >= QUADRANT_MIN_CHUNK && chunkZ >= QUADRANT_MIN_CHUNK;
    }

    /**
     * How many sponge blocks the original writes into the box {@code [0, sizeX) × [0, sizeY) ×
     * [0, sizeZ)}.
     *
     * <p>Only used by the tests: the counts of the power-of-three cubes are the classic Menger
     * sequence ({@code 1, 20, 400, 8000, ...}), which is a much stronger check than sampling a few
     * coordinates.
     */
    public static long countInBox(int sizeX, int sizeY, int sizeZ) {
        long count = 0;
        for (int x = 0; x < sizeX; x++) {
            for (int y = 0; y < sizeY; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    if (isSponge(x, y, z)) {
                        count++;
                    }
                }
            }
        }
        return count;
    }
}
