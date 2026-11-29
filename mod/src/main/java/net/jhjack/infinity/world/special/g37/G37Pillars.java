package net.jhjack.infinity.world.special.g37;

import net.minecraft.util.RandomSource;

/**
 * The pure geometry of 20w14inf's {@code G37} — {@code /warp pillars} (id 251137100).
 *
 * <h2>Original (1.16, deobfuscated {@code G37.Generator.applyBiomeDecoration})</h2>
 * <pre>
 * WorldgenRandom random = new WorldgenRandom();
 * random.setBaseChunkSeed(centerX, centerZ);          // chunk coordinates only
 * if (random.nextInt(10) == 0) {                      // 1/10 chunks carry a pillar
 *     int k  = 1 + random.nextInt(10);                // core radius 1..10
 *     int l  = k * k + 1;                             // core: dx²+dz² &lt;= l
 *     int i1 = k + 3;                                 // ring: dx,dz in [-k-3, k+3]
 *     int j1 = i1 * i1 + 1;                           // ring: dx²+dz² &lt;= j1
 *     for (k1 = -i1..i1) for (l1 = -i1..i1) {
 *         int i2 = k1*k1 + l1*l1;
 *         if (i2 &lt;= l)       fill OBSIDIAN from y=0..255 at (16*centerX + k1, y, 16*centerZ + l1);
 *         else if (i2 &lt;= j1) fill AIR      from y=0..255 at the same column;
 *     }
 * }
 * </pre>
 *
 * <p>So a pillar is an obsidian cylinder of radius {@code sqrt(k²+1)} centred on the <b>minimum
 * corner</b> of its chunk (not its centre), with a 3-block-wide air ring around it, both spanning the
 * whole build height. The circle test is on squared distances and is evaluated per column, so the
 * pillar is a "pixel circle", not an analytically clamped cylinder.
 *
 * <h2>26.3 mapping</h2>
 * The {@code y=0..255} range becomes the generator's build limits ({@code getMinY()..getMaxY()-1},
 * here −64..319) — "贯穿上下建造界限". The RNG is {@link #chunkSeed(int, int)}, the same 1.16
 * {@code setBaseChunkSeed} arithmetic {@link G37PillarsPass} uses, so every world has the same pillars
 * at the same coordinates.
 *
 * <p>Values without a level, so the radius/circle logic is unit-tested directly.
 */
public final class G37Pillars {

    /** {@code nextInt(10) == 0}: one chunk in ten carries a pillar. */
    public static final int CHANCE = 10;
    /** {@code k = 1 + nextInt(10)}: the smallest core radius. */
    public static final int MIN_RADIUS = 1;
    /** {@code 1 + nextInt(10)}: the {@code nextInt} argument, i.e. radii 1..10. */
    public static final int MAX_RADIUS = 10;
    /** {@code i1 = k + 3}: the air ring is 3 blocks thick. */
    public static final int RING_WIDTH = 3;

    /** 1.16 {@code WorldgenRandom.setBaseChunkSeed} multipliers. */
    private static final long CHUNK_SEED_X = 341873128712L;
    private static final long CHUNK_SEED_Z = 132897987541L;

    private G37Pillars() {}

    // ---------------------------------------------------------------------------------------
    // Per-chunk lottery
    // ---------------------------------------------------------------------------------------

    /** {@code setBaseChunkSeed}: a G37 chunk's RNG depends on its coordinates only. */
    public static long chunkSeed(int chunkX, int chunkZ) {
        return chunkX * CHUNK_SEED_X + chunkZ * CHUNK_SEED_Z;
    }

    /** True when this chunk carries a pillar ({@code nextInt(10) == 0}). */
    public static boolean hasPillar(int chunkX, int chunkZ) {
        return RandomSource.create(chunkSeed(chunkX, chunkZ)).nextInt(CHANCE) == 0;
    }

    /** The core radius roll ({@code 1 + nextInt(10)}), drawn from the chunk's stream. */
    public static int drawRadius(RandomSource random) {
        return MIN_RADIUS + random.nextInt(MAX_RADIUS);
    }

    // ---------------------------------------------------------------------------------------
    // Circle tests
    // ---------------------------------------------------------------------------------------

    /** {@code l = k*k + 1}: the squared radius of the obsidian core. */
    public static int coreLimitSq(int radius) {
        return radius * radius + 1;
    }

    /** {@code j1 = (k+3)*(k+3) + 1}: the squared radius of the air ring. */
    public static int ringLimitSq(int radius) {
        int outer = radius + RING_WIDTH;
        return outer * outer + 1;
    }

    /** The column offset range of the loop ({@code -i1..i1}). */
    public static int extent(int radius) {
        return radius + RING_WIDTH;
    }

    /** True when {@code (dx, dz)} is obsidian. */
    public static boolean isCore(int radius, int dx, int dz) {
        return dx * dx + dz * dz <= coreLimitSq(radius);
    }

    /** True when {@code (dx, dz)} is air <b>around</b> the core (the "leave empty" ring). */
    public static boolean isRing(int radius, int dx, int dz) {
        int distance = dx * dx + dz * dz;
        return distance > coreLimitSq(radius) && distance <= ringLimitSq(radius);
    }

    /**
     * True when a whole chunk of side 16 is clear of pillars: the chunk itself and its three
     * east/south/diagonal neighbours have no pillar.
     *
     * <p>A pillar is centred on the chunk's minimum corner and reaches up to
     * {@code sqrt((k+3)²+1) <= sqrt(170) ≈ 13.04} blocks, so it spills into the chunks west and north
     * of its own chunk. The chunk centre is 8 blocks away from each of the four corners touching it;
     * requiring those four chunks to be pillar-free therefore guarantees an untouched centre column.
     */
    public static boolean chunkCentreIsClear(int chunkX, int chunkZ) {
        return !hasPillar(chunkX, chunkZ)
                && !hasPillar(chunkX + 1, chunkZ)
                && !hasPillar(chunkX, chunkZ + 1)
                && !hasPillar(chunkX + 1, chunkZ + 1);
    }
}
