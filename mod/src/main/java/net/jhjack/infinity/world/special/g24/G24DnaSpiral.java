package net.jhjack.infinity.world.special.g24;

import java.util.Set;

/**
 * The registry-free geometry of 20w14inf's {@code G24} ({@code /warp gallery}): the quartz walkway
 * ring at {@code y = 128} and the mirrored "block DNA" spiral that grows through it.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G24.Generator extends ChunkGenerator&lt;NoneGeneratorSettings&gt; {
 *     final List&lt;Block&gt; blocks = Registry.BLOCK.d().filter(b -&gt; !b.isUnstable() &amp;&amp; !b.r())...;
 *
 *     void fillFromNoise(..) {
 *         WorldgenRandom random = new WorldgenRandom();
 *         random.setBaseChunkSeed(chunkPos.x, chunkPos.z);
 *         float f  = random.nextFloat() / 10.0F;      // x slant
 *         float f1 = random.nextFloat() / 10.0F;      // z slant
 *
 *         // 1. the walkway: an annulus of radius 6..9 around chunk-local (8, 8) at y = 128
 *         for (int i = 0; i &lt; 16; i++)
 *           for (int j = 0; j &lt; 16; j++) {
 *             int k = i - 8, l = j - 8;
 *             float f2 = sqrt(k*k + l*l);
 *             if (f2 &lt;= 9.0F &amp;&amp; f2 &gt;= 6.0F)
 *                setBlockState((i, 128, j), (int) f2 == 7 ? SMOOTH_QUARTZ : CHISELED_QUARTZ_BLOCK);
 *           }
 *
 *         // 2. the mirrored DNA spiral
 *         int j1 = 10 + random.nextInt(75);           // 10..84
 *         for (int k1 = -j1; k1 &lt; j1; k1++) {
 *             Block block = Util.randomObject(random, this.blocks);
 *             BlockState state = Util.randomObject(random, block.getStateDefinition().getPossibleStates());
 *             int l1 = 8 + (int) (5.0F * sin(f  * k1));   // x
 *             int i1 = 8 + (int) (5.0F * sin(f1 * k1));   // z
 *             setBlockState((l1, 128 + k1, i1), state);
 *             setBlockState((l1, 128 - k1, i1), state);   // the same block, mirrored on y
 *         }
 *     }
 *     int getSpawnHeight() { return 100; }
 * }
 * </pre>
 *
 * <p>Everything here is a pure function of the two slant draws, the spiral length and the step index,
 * which is what the unit tests pin.
 */
public final class G24DnaSpiral {

    /** The mirror line of the "block DNA": both strands are {@code MID_Y ± k1}. */
    public static final int MID_Y = 128;

    /** The walkway annulus: {@code 6.0F <= radius <= 9.0F}. */
    public static final double RING_MIN = 6.0;
    public static final double RING_MAX = 9.0;

    /** {@code (int) radius == 7} selects smooth quartz; the rest of the annulus is chiseled quartz. */
    public static final int RING_SMOOTH_BAND = 7;

    /** The original centres both the ring and the spiral on chunk-local {@code (8, 8)}. */
    public static final int CENTER = 8;

    /** {@code 5.0F * sin(slant * k1)}: the half-width of the helix in blocks. */
    public static final int AMPLITUDE = 5;

    /** {@code 10 + random.nextInt(75)}: the shortest handled as {@code 10}, the longest as 84. */
    public static final int SPIRAL_MIN = 10;
    public static final int SPIRAL_BOUND = 75;

    /** The chunk that carries the museum (the original only decorates {@code (0, 0)}). */
    public static final int CHUNK_X = 0;
    public static final int CHUNK_Z = 0;

    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = 100;

    /** The y the visitor arrives at: on top of the walkway. */
    public static final int SPAWN_Y = MID_Y + 1;

    /**
     * Technical blocks the original's {@code !block.isUnstable() && !block.r()} filter excluded.
     *
     * <p>1.16's {@code Block#isUnstable()} always returns {@code false} (the deobfuscated body is
     * {@code return false;}), so the effective filter is {@code !block.r()} plus "not air". 26.3 has
     * neither method; the port therefore uses the documented meaning — "a block that is air, or that
     * only exists as an implementation detail and cannot stand on its own" — spelled out as a name
     * set so it is reviewable and unit testable.
     */
    public static final Set<String> TECHNICAL_BLOCKS = Set.of(
            "minecraft:air",
            "minecraft:cave_air",
            "minecraft:void_air",
            "minecraft:light",
            "minecraft:barrier",
            "minecraft:structure_void",
            "minecraft:moving_piston",
            "minecraft:piston_head",
            "minecraft:bubble_column");

    private G24DnaSpiral() {}

    /** {@code (int) sqrt((i - 8)^2 + (j - 8)^2)} of the original, as a double. */
    public static double ringRadius(int localX, int localZ) {
        int dx = localX - CENTER;
        int dz = localZ - CENTER;
        return Math.sqrt((double) (dx * dx + dz * dz));
    }

    /** True inside the walkway annulus ({@code 6 <= radius <= 9}). */
    public static boolean isRing(int localX, int localZ) {
        double radius = ringRadius(localX, localZ);
        return radius >= RING_MIN && radius <= RING_MAX;
    }

    /** True where the walkway is smooth quartz ({@code (int) radius == 7}). */
    public static boolean isSmoothQuartz(int localX, int localZ) {
        return isRing(localX, localZ) && (int) ringRadius(localX, localZ) == RING_SMOOTH_BAND;
    }

    /** {@code 10 + random.nextInt(75)}: the spiral half-length for a uniform draw in {@code [0, 75)}. */
    public static int spiralLength(int roll) {
        return SPIRAL_MIN + Math.floorMod(roll, SPIRAL_BOUND);
    }

    /** The x of step {@code k1}: {@code 8 + (int) (5 * sin(slant * k1))}, chunk-local. */
    public static int spiralX(double slant, int step) {
        return CENTER + (int) (AMPLITUDE * Math.sin(slant * step));
    }

    /** The z of step {@code k1}: {@code 8 + (int) (5 * sin(slantZ * k1))}, chunk-local. */
    public static int spiralZ(double slantZ, int step) {
        return CENTER + (int) (AMPLITUDE * Math.sin(slantZ * step));
    }

    /** The upper strand's y ({@code 128 + k1}). */
    public static int upperY(int step) {
        return MID_Y + step;
    }

    /** The lower strand's y ({@code 128 - k1}); the mirror image of {@link #upperY(int)}. */
    public static int lowerY(int step) {
        return MID_Y - step;
    }

    /** True when a block may appear in the spiral; see {@link #TECHNICAL_BLOCKS}. */
    public static boolean isDnaBlock(String blockId) {
        return blockId != null && !blockId.isBlank() && !TECHNICAL_BLOCKS.contains(blockId);
    }

    /** The whole spiral of one chunk: {@code [-length, length)} steps, i.e. {@code 2 * length}. */
    public static int spiralSteps(int length) {
        return 2 * length;
    }

    /** True for the chunk the original decorates. */
    public static boolean isMuseumChunk(int chunkX, int chunkZ) {
        return chunkX == CHUNK_X && chunkZ == CHUNK_Z;
    }

    /** {@code gallery(ring=6..9 at y=128, dna length=10..84)} as a one-liner. */
    public static String describe() {
        return "gallery(ring=" + (int) RING_MIN + ".." + (int) RING_MAX + " at y=" + MID_Y
                + ", dna=" + SPIRAL_MIN + ".." + (SPIRAL_MIN + SPIRAL_BOUND - 1) + ")";
    }

    /** 1.16 {@code WorldgenRandom.setBaseChunkSeed} multipliers (same pair G06 uses). */
    public static final long CHUNK_SEED_X = 341873128712L;
    public static final long CHUNK_SEED_Z = 132897987541L;

    /** Salt of the per-chunk RNG of the museum. */
    public static final long CHUNK_SALT = 0x2473A11L;

    /**
     * The per-chunk RNG seed of the museum: the 1.16 chunk-seed multipliers plus a G24 salt.
     *
     * <p>The original drew from a {@code WorldgenRandom} seeded with the chunk position (and the world
     * seed); the two slants and the spiral length of the museum only depend on the chunk, so the port
     * leaves the world seed out — the same chunk always gets the same helix.
     */
    public static long chunkSeed(int chunkX, int chunkZ) {
        return (chunkX * CHUNK_SEED_X + chunkZ * CHUNK_SEED_Z) ^ CHUNK_SALT;
    }
}
