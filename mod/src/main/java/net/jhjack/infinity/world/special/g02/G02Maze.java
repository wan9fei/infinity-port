package net.jhjack.infinity.world.special.g02;

import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The pure logic of 20w14inf's {@code G02} ({@code /warp basic}, id {@code 236157810}): a blue
 * concrete floor with a light-blue "BASIC" diagonal maze above it.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * // G02.Generator#fillFromNoise
 * fill Y 0..15 of the whole chunk with BLUE_CONCRETE;
 * Random random = new Random(chunkPos.x &lt;&lt; 16 + chunkPos.z);   // note: shift by (16 + z)
 * placeSlash(chunk, 0, 0, random.nextBoolean() ? LEFT : RIGHT);
 * placeSlash(chunk, 0, 8, random.nextBoolean() ? LEFT : RIGHT);
 * placeSlash(chunk, 8, 0, random.nextBoolean() ? LEFT : RIGHT);
 * placeSlash(chunk, 8, 8, random.nextBoolean() ? LEFT : RIGHT);
 *
 * // placeSlash(i, j, pattern): for k, l in 0..7, for y in 16..31
 * //     setBlockState(k + i, y, l + j, pattern[k * 8 + l]);
 * // pattern entries are LIGHT_BLUE_CONCRETE ("X") or AIR ("O").
 * </pre>
 *
 * <p>{@code LEFT[k][l]} is the band {@code |l - k| <= 1}, {@code RIGHT[k][l]} the antidiagonal band
 * {@code |l + k - 7| <= 1} — verified entry by entry against the two literal 64-element arrays in
 * {@code G02.java:27-158} by {@code G02MazeTest}. Each chunk is therefore cut into four 8×8 cells,
 * each of which gets one of the two diagonals at random (but deterministically per chunk), which is
 * what gives the dimension its "diagonal BASIC maze" look.
 *
 * <h2>Java randomness</h2>
 * The chunk RNG is {@code new Random(chunkX << (16 + chunkZ))}: {@code <<} binds looser than
 * {@code +}, and Java masks the shift distance of an {@code int} to five bits, so chunks far from
 * the origin repeat the sequence of a nearby chunk. The port reproduces that literally
 * ({@link #chunkSeed(int, int)}), because the pattern is the dimension's whole identity.
 */
public final class G02Maze {

    /** The solid blue concrete floor: {@code for (j = 0; j < 16; j++)}. */
    public static final int FLOOR_MIN_Y = 0;
    public static final int FLOOR_MAX_Y = 15;
    /** The maze: {@code for (i1 = 16; i1 < 32; i1++)}. */
    public static final int WALL_MIN_Y = 16;
    public static final int WALL_MAX_Y = 31;
    /** One sub-cell is 8×8, four of them per chunk ({@code placeSlash(0/8, 0/8)}). */
    public static final int CELL_BLOCKS = 8;
    /** Two sub-cells per chunk axis. */
    public static final int CELLS_PER_CHUNK = 2;
    /** The original half-width of the diagonal: {@code k-1 .. k+1}. */
    public static final int BAND = 1;

    /** Bounded cache of the per-chunk quadrant draws (see {@link #quadrants(int, int)}). */
    private static final int CACHE_LIMIT = 8192;
    private static final Map<Long, boolean[]> QUADRANTS = new ConcurrentHashMap<>();

    private G02Maze() {}

    /** True for the floor layers ({@code 0..15}). */
    public static boolean isFloor(int y) {
        return y >= FLOOR_MIN_Y && y <= FLOOR_MAX_Y;
    }

    /** True for the maze layers ({@code 16..31}). */
    public static boolean isWallLayer(int y) {
        return y >= WALL_MIN_Y && y <= WALL_MAX_Y;
    }

    /**
     * The seed of a chunk's RNG: the original's {@code chunkPos.x << 16 + chunkPos.z}.
     *
     * <p>Two quirks are intentional: the shift distance is {@code 16 + chunkZ} (not
     * {@code 16 * chunkZ}), as written in {@code G02.java:220}, and it is masked to five bits by the
     * JVM exactly like any other {@code int} shift.
     */
    public static long chunkSeed(int chunkX, int chunkZ) {
        int shift = (16 + chunkZ) & 31;
        return (long) (chunkX << shift);
    }

    /**
     * The four sub-cell patterns of a chunk, in the original placement order
     * {@code (i, j) = (0,0), (0,8), (8,0), (8,8)} → index {@code i*2 + j}.
     *
     * <p>Cached: {@link #isWall} is called once per block, and a chunk always needs the same four
     * booleans. The returned array is shared and must not be modified.
     *
     * @return four booleans, {@code true} = {@code RIGHT} (the antidiagonal), {@code false} =
     *         {@code LEFT} (the main diagonal)
     */
    public static boolean[] quadrants(int chunkX, int chunkZ) {
        long key = ((long) chunkX << 32) ^ (chunkZ & 0xFFFFFFFFL);
        boolean[] cached = QUADRANTS.get(key);
        if (cached != null) {
            return cached;
        }
        boolean[] drawn = drawQuadrants(chunkX, chunkZ);
        if (QUADRANTS.size() > CACHE_LIMIT) {
            // Values are pure functions of the chunk coordinate, so a clear is always harmless.
            QUADRANTS.clear();
        }
        QUADRANTS.put(key, drawn);
        return drawn;
    }

    /** The uncached draw: one {@code nextBoolean()} per {@code placeSlash} call, in order. */
    private static boolean[] drawQuadrants(int chunkX, int chunkZ) {
        Random random = new Random(chunkSeed(chunkX, chunkZ));
        boolean[] right = new boolean[CELLS_PER_CHUNK * CELLS_PER_CHUNK];
        for (int index = 0; index < right.length; index++) {
            right[index] = random.nextBoolean();
        }
        return right;
    }

    /** {@code LEFT[k][l]}: the main diagonal band {@code |l - k| <= 1}. */
    public static boolean leftBand(int k, int l) {
        return Math.abs(l - k) <= BAND;
    }

    /** {@code RIGHT[k][l]}: the antidiagonal band {@code |l + k - 7| <= 1}. */
    public static boolean rightBand(int k, int l) {
        return Math.abs(l + k - (CELL_BLOCKS - 1)) <= BAND;
    }

    /**
     * True when the maze layer at {@code (x, y, z)} is light-blue concrete.
     *
     * <p>{@code k}/{@code l} are the coordinates inside the 8×8 sub-cell, {@code (i, j)} selects the
     * sub-cell and {@code (chunkX, chunkZ)} seeds which of the two diagonals it uses.
     */
    public static boolean isWall(int x, int y, int z) {
        if (!isWallLayer(y)) {
            return false;
        }
        int k = x & (CELL_BLOCKS - 1);
        int l = z & (CELL_BLOCKS - 1);
        int i = (x & 15) / CELL_BLOCKS;
        int j = (z & 15) / CELL_BLOCKS;
        boolean right = quadrants(x >> 4, z >> 4)[i * CELLS_PER_CHUNK + j];
        return right ? rightBand(k, l) : leftBand(k, l);
    }

    /**
     * The block at {@code (x, y, z)}: blue concrete below the maze, light-blue concrete for a wall,
     * air for a corridor and for everything above {@code y = 31}.
     *
     * @return {@link #FLOOR}, {@link #WALL} or {@link #AIR}
     */
    public static Kind kindAt(int x, int y, int z) {
        if (isFloor(y)) {
            return Kind.FLOOR;
        }
        return isWall(x, y, z) ? Kind.WALL : Kind.AIR;
    }

    /** What lives at a position, so the generator can map it to a block without Minecraft types here. */
    public enum Kind {
        /** {@code Blocks.BLUE_CONCRETE}. */
        FLOOR,
        /** {@code Blocks.LIGHT_BLUE_CONCRETE}. */
        WALL,
        /** Nothing. */
        AIR
    }
}
