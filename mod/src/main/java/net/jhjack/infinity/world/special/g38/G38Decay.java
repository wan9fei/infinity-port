package net.jhjack.infinity.world.special.g38;

import net.minecraft.util.RandomSource;

/**
 * The pure decay maths of 20w14inf's {@code G38} — {@code /warp decay} (id 1537997313).
 *
 * <h2>Original (1.16, deobfuscated {@code G38.Generator.applyBiomeDecoration})</h2>
 * <pre>
 * WorldgenRandom random = new WorldgenRandom();
 * random.setBaseChunkSeed(centerX, centerZ);      // chunk coordinates only
 * int k  = centerX * centerX + centerZ * centerZ;  // squared chunk distance from the spawn chunk
 * int l  = Math.min(Mth.floor(Math.sqrt(k) / 3.0 + 1.0), 16);      // swap radius 1..16
 * int i1 = random.nextInt(Math.min(k / 2 + 1, 32768));             // how many swaps
 * for (j1 = 0; j1 &lt; i1; j1++) {
 *     int x = 16*centerX + random.nextInt(16);
 *     int z = 16*centerZ + random.nextInt(16);
 *     int h = region.getHeight(MOTION_BLOCKING, x, z);
 *     int y = random.nextInt(h + 5);
 *     BlockPos a = (x, y, z);
 *     BlockPos b = a + (nextInt(l), nextInt(l), nextInt(l));       // east/up/south only
 *     BlockState stateA = region.getBlockState(a);
 *     region.setBlock(a, region.getBlockState(b), 4);
 *     region.setBlock(b, stateA, 4);
 * }
 * </pre>
 *
 * <p>So the world is intact at the spawn chunk ({@code k = 0} → {@code nextInt(1) = 0} swaps), and
 * the further out a chunk is, the more block swaps it gets: the radius grows like
 * {@code distance / 48 blocks} (capped at 16) and the count grows like {@code distance² / 512}
 * (capped at 32768 draws per chunk). Water is swapped like any other block, which is why the wiki
 * notes that the oceans decay too.
 *
 * <h2>The original's crash, and the safety limit</h2>
 * The original computes {@code k} in a 32-bit {@code int}. From chunk coordinate ≈ 46341 (block
 * 741 456) on, {@code k} overflows to a negative number, {@code Math.sqrt(k)} becomes {@code NaN},
 * {@code (int) NaN} is 0 → {@code nextInt(0)} throws {@link IllegalArgumentException} and the chunk
 * generator dies. The port computes {@code k} in a {@code long} ({@link #distanceSq(int, int)}), so
 * the formula keeps working at any coordinate; {@link #swapCountBound(long)} additionally clamps the
 * {@code nextInt} argument to {@code [1, 32768]}, which is the original's own cap and keeps the
 * draw count finite (and non-negative) everywhere.
 *
 * <p>No Minecraft types: this is the part of the dimension that is unit-tested.
 */
public final class G38Decay {

    /** {@code Math.min(..., 16)}: the swap radius never exceeds this. */
    public static final int MAX_RADIUS = 16;
    /** {@code Math.min(k / 2 + 1, 32768)}: the original's cap on the swaps of one chunk. */
    public static final int MAX_SWAPS = 32768;
    /** {@code nextInt(height + 5)}: the vertical draw range above the motion-blocking height. */
    public static final int HEIGHT_HEADROOM = 5;
    /** Chunk side in blocks ({@code random.nextInt(16)}). */
    public static final int CHUNK = 16;

    /** 1.16 {@code WorldgenRandom.setBaseChunkSeed} multipliers. */
    private static final long CHUNK_SEED_X = 341873128712L;
    private static final long CHUNK_SEED_Z = 132897987541L;

    private G38Decay() {}

    /** {@code setBaseChunkSeed}: a G38 chunk's RNG depends on its coordinates only. */
    public static long chunkSeed(int chunkX, int chunkZ) {
        return chunkX * CHUNK_SEED_X + chunkZ * CHUNK_SEED_Z;
    }

    /**
     * {@code k = chunkX² + chunkZ²}, in 64-bit arithmetic.
     *
     * <p>The original uses {@code int}; see the class comment for the overflow that this avoids.
     */
    public static long distanceSq(int chunkX, int chunkZ) {
        long x = chunkX;
        long z = chunkZ;
        return x * x + z * z;
    }

    /** {@code l = min(floor(sqrt(k) / 3 + 1), 16)}: the swap radius, always in {@code [1, 16]}. */
    public static int swapRadius(long distanceSq) {
        double raw = Math.floor(Math.sqrt(distanceSq) / 3.0 + 1.0);
        return (int) Math.min(raw, MAX_RADIUS);
    }

    /**
     * {@code min(k / 2 + 1, 32768)}: the {@code nextInt} argument of the swap count, clamped to
     * {@code [1, 32768]} so it is always a legal {@code nextInt} bound.
     */
    public static int swapCountBound(long distanceSq) {
        long raw = Math.min(distanceSq / 2 + 1, MAX_SWAPS);
        return (int) Math.max(raw, 1L);
    }

    /** The number of swaps of a chunk, drawing it from the chunk's RNG. */
    public static int drawSwapCount(RandomSource random, long distanceSq) {
        return random.nextInt(swapCountBound(distanceSq));
    }

    /**
     * The {@code nextInt} bound of the vertical draw: the original's {@code height + 5}.
     *
     * <p>1.16 drew {@code y = random.nextInt(height + 5)} with the world bottom at {@code y = 0}, i.e.
     * "somewhere between bedrock and just above the surface". 26.3's world starts at −64 and its
     * heights are the same absolute y values, so the port offsets the draw by {@code minY}:
     * {@code y = minY + nextInt(height - minY + 5)} covers the whole column from the world floor to just
     * above the surface, which is the original's meaning.
     */
    public static int yRange(int minY, int height) {
        return Math.max(1, height - minY + HEIGHT_HEADROOM);
    }

    /** {@code y = minY + nextInt(height - minY + 5)}: the original's vertical draw. */
    public static int swapY(RandomSource random, int minY, int height) {
        return minY + random.nextInt(yRange(minY, height));
    }
}
