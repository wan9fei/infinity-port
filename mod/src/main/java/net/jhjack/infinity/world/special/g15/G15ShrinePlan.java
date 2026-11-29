package net.jhjack.infinity.world.special.g15;

import net.minecraft.core.BlockPos;

/**
 * Coordinates and dimensions of 20w14inf's {@code G15} — {@code /warp missing} (the quartz shrine).
 *
 * <h2>Original ({@code G15.Generator})</h2>
 * <pre>
 * applyBiomeDecoration(region) {
 *     if (region.getCenterX() == -1 &amp;&amp; region.getCenterZ() == -1) {   // chunk (-1, -1)
 *         BlockPos pos = new BlockPos(-6, 64, -26);
 *         template.placeInWorld(region, pos, pos, new StructurePlaceSettings(), 4);
 *     }
 * }
 * </pre>
 * The template is {@code desire} (13×7×28): a smooth-quartz platform with diamond/gold/netherite
 * bases, three beacons, a chest with two {@code footprint}s, netherite stairs, four end rods, a birch
 * wall sign reading "This is not a sign", and two iron golems with {@code NoAI:1} standing on the
 * platform.
 *
 * <h2>Why the spawn is {@code (0, 65, 0)}</h2>
 * The original's {@code getSpawnHeight()} is 30 and the world is void, so arriving on foot drops the
 * player into the void. In the port the arrival point is the shrine's own quartz floor: the template
 * is placed at {@link #SHRINE_ORIGIN}, so world {@code (0, 65, 0)} is air directly above the
 * smooth-quartz block at {@code (0, 64, 0)} (verified against the template: local {@code (6, 0, 26)}
 * is {@code minecraft:smooth_quartz}). That is the {@code (0,65,0)} "quartz shrine" arrival point of
 * the batch brief, and it keeps the original's placement untouched.
 *
 * <p>This class holds no Minecraft registry state, so {@code G15ShrinePlanTest} can check every
 * constant without booting the game.
 */
public final class G15ShrinePlan {

    /** The chunk whose decoration places the shrine ({@code region.getCenterX() == -1}). */
    public static final int SHRINE_CHUNK_X = -1;
    /** The chunk whose decoration places the shrine ({@code region.getCenterZ() == -1}). */
    public static final int SHRINE_CHUNK_Z = -1;

    /** {@code new BlockPos(-6, 64, -26)}: the north-west corner of the shrine. */
    public static final int SHRINE_X = -6;
    public static final int SHRINE_Y = 64;
    public static final int SHRINE_Z = -26;

    /** {@code desire.nbt} {@code size}: 13 × 7 × 28. */
    public static final int SIZE_X = 13;
    public static final int SIZE_Y = 7;
    public static final int SIZE_Z = 28;

    /** The arrival point: standing on the smooth-quartz platform, in chunk (0, 0). */
    public static final BlockPos SPAWN = new BlockPos(0, 65, 0);

    /** {@code G15.Generator#getSpawnHeight()} of the original. */
    public static final int SPAWN_HEIGHT = 30;

    /** Local coordinates of the shrine's block entities, relative to {@link #SHRINE_X} and friends. */
    public static final int[][] BEACONS = {{6, 4, 3}, {4, 4, 5}, {8, 4, 5}};
    /** The {@code (6, 4, 5)} chest; two {@code footprint}s live inside it. */
    public static final int[] CHEST = {6, 4, 5};
    /** The {@code (6, 0, 10)} birch wall sign: "This is not a sign". */
    public static final int[] SIGN = {6, 0, 10};
    /** The two {@code NoAI} iron golems, at template-relative block positions {@code (2, 1, 18)} and
     *  {@code (10, 1, 18)}. */
    public static final int[][] IRON_GOLEMS = {{2, 1, 18}, {10, 1, 18}};

    private G15ShrinePlan() {}

    /** True for the one chunk that places the shrine: {@code (-1, -1)}. */
    public static boolean isShrineChunk(int chunkX, int chunkZ) {
        return chunkX == SHRINE_CHUNK_X && chunkZ == SHRINE_CHUNK_Z;
    }

    /** The north-west corner the template is placed at (a fresh position; callers may mutate it). */
    public static BlockPos shrineOrigin() {
        return new BlockPos(SHRINE_X, SHRINE_Y, SHRINE_Z);
    }

    /** The arrival point (a fresh position; callers may mutate it). */
    public static BlockPos spawn() {
        return new BlockPos(SPAWN.getX(), SPAWN.getY(), SPAWN.getZ());
    }

    /** The world position of a template-relative position. */
    public static BlockPos world(int localX, int localY, int localZ) {
        return new BlockPos(SHRINE_X + localX, SHRINE_Y + localY, SHRINE_Z + localZ);
    }

    /** The four beacons as world positions (template order). */
    public static BlockPos[] beacons() {
        BlockPos[] out = new BlockPos[BEACONS.length];
        for (int i = 0; i < BEACONS.length; i++) {
            out[i] = world(BEACONS[i][0], BEACONS[i][1], BEACONS[i][2]);
        }
        return out;
    }

    /** The chest ("two footprints") as a world position. */
    public static BlockPos chest() {
        return world(CHEST[0], CHEST[1], CHEST[2]);
    }

    /** The "This is not a sign" sign as a world position. */
    public static BlockPos sign() {
        return world(SIGN[0], SIGN[1], SIGN[2]);
    }

    /** The two iron golems as world positions. */
    public static BlockPos[] ironGolems() {
        BlockPos[] out = new BlockPos[IRON_GOLEMS.length];
        for (int i = 0; i < IRON_GOLEMS.length; i++) {
            out[i] = world(IRON_GOLEMS[i][0], IRON_GOLEMS[i][1], IRON_GOLEMS[i][2]);
        }
        return out;
    }

    /** True when {@code x} is inside the placed template's X range. */
    public static boolean coversX(int x) {
        return x >= SHRINE_X && x < SHRINE_X + SIZE_X;
    }

    /** True when {@code z} is inside the placed template's Z range. */
    public static boolean coversZ(int z) {
        return z >= SHRINE_Z && z < SHRINE_Z + SIZE_Z;
    }

    /** True when the spawn's feet block is the shrine platform (the property the arrival relies on). */
    public static boolean spawnIsOnPlatform() {
        int belowY = SPAWN.getY() - 1;
        return belowY >= SHRINE_Y && belowY < SHRINE_Y + SIZE_Y
                && coversX(SPAWN.getX()) && coversZ(SPAWN.getZ());
    }

    @Override
    public String toString() {
        return "G15ShrinePlan[origin=(" + SHRINE_X + "," + SHRINE_Y + "," + SHRINE_Z + "), size="
                + SIZE_X + "x" + SIZE_Y + "x" + SIZE_Z + ", spawn=(" + SPAWN.getX() + ","
                + SPAWN.getY() + "," + SPAWN.getZ() + ")]";
    }
}
