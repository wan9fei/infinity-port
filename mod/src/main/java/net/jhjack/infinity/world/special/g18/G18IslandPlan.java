package net.jhjack.infinity.world.special.g18;

import net.minecraft.core.BlockPos;

/**
 * Layout of 20w14inf's {@code G18} — {@code /warp content} (the single Skyblock island).
 *
 * <h2>Original ({@code G18.Generator})</h2>
 * <pre>
 * void applyBiomeDecoration(region) {
 *     int i = region.getCenterX(), j = region.getCenterZ();
 *     if (i % 32 == 0 &amp;&amp; j % 32 == 0) {
 *         BlockPos pos = new BlockPos(16 * i + 8, 64, 16 * j + 8);
 *         content.placeInWorld(region, pos, pos, new StructurePlaceSettings(), 4);
 *     }
 * }
 * </pre>
 * An empty world with one small Skyblock island every 32 chunks (512 blocks), the template being
 * {@code content.nbt}: 6×12×7 with a dirt/grass island, a small oak tree and a chest at template
 * position {@code (2, 5, 6)} holding a lava bucket, a beacon, a pufferfish bucket, a pumpkin, sugar
 * cane, a melon slice and a {@code book_box}.
 *
 * <p>With the island at {@code (8, 64, 8)} the chest is at world {@code (10, 69, 14)} and the tree
 * canopy tops out at world {@code y = 75}. {@code (9, 75, 11)} — the "spawn on top of the tree" of the
 * research notes — is in the canopy column, one block above the leaves; the dimension places a 3×3
 * oak-leaf platform under it so the arrival never drops into the void even before the island is
 * generated.
 *
 * <p>No Minecraft registry state: {@code G18IslandPlanTest} checks the spacing, the origin, the spawn
 * and the chest position.
 */
public final class G18IslandPlan {

    /** {@code if (i % 32 == 0 &amp;&amp; j % 32 == 0)}: one island per 32×32 chunks. */
    public static final int SPACING_CHUNKS = 32;

    /** {@code 16 * i + 8}: the island is centred in its chunk. */
    public static final int ORIGIN_OFFSET = 8;

    /** {@code new BlockPos(16 * i + 8, 64, 16 * j + 8)}. */
    public static final int ISLAND_Y = 64;

    /** {@code content.nbt} {@code size}: 6 × 12 × 7. */
    public static final int SIZE_X = 6;
    public static final int SIZE_Y = 12;
    public static final int SIZE_Z = 7;

    /** The arrival point: on top of the island's tree. */
    public static final BlockPos SPAWN = new BlockPos(9, 75, 11);

    /** {@code G18.Generator#getSpawnHeight()} of the original. */
    public static final int SPAWN_HEIGHT = 30;

    /** Template position of the chest inside {@code content.nbt}. */
    public static final int CHEST_X = 2;
    public static final int CHEST_Y = 5;
    public static final int CHEST_Z = 6;

    private G18IslandPlan() {}

    /** True for the chunks that place an island: both coordinates are multiples of 32. */
    public static boolean isIslandChunk(int chunkX, int chunkZ) {
        return Math.floorMod(chunkX, SPACING_CHUNKS) == 0
                && Math.floorMod(chunkZ, SPACING_CHUNKS) == 0;
    }

    /** The north-west corner of the island of a chunk (only meaningful when it is an island chunk). */
    public static BlockPos origin(int chunkX, int chunkZ) {
        return new BlockPos(chunkX * 16 + ORIGIN_OFFSET, ISLAND_Y, chunkZ * 16 + ORIGIN_OFFSET);
    }

    /** The origin of the island the fixed spawn belongs to: chunk (0, 0). */
    public static BlockPos spawnIslandOrigin() {
        return origin(0, 0);
    }

    /** The world position of a template-relative block of the spawn island. */
    public static BlockPos world(int localX, int localY, int localZ) {
        BlockPos origin = spawnIslandOrigin();
        return new BlockPos(origin.getX() + localX, origin.getY() + localY, origin.getZ() + localZ);
    }

    /** The chest of the spawn island (lava bucket, beacon, pufferfish bucket, pumpkin, …). */
    public static BlockPos chest() {
        return world(CHEST_X, CHEST_Y, CHEST_Z);
    }

    /** The arrival point (a fresh position; callers may mutate it). */
    public static BlockPos spawn() {
        return new BlockPos(SPAWN.getX(), SPAWN.getY(), SPAWN.getZ());
    }

    /** True when the spawn's feet block is above the island's footprint. */
    public static boolean spawnIsOverIsland() {
        BlockPos origin = spawnIslandOrigin();
        return SPAWN.getX() >= origin.getX() && SPAWN.getX() < origin.getX() + SIZE_X
                && SPAWN.getZ() >= origin.getZ() && SPAWN.getZ() < origin.getZ() + SIZE_Z
                && SPAWN.getY() > origin.getY();
    }

    /** The distance in blocks between two island origins. */
    public static int spacingBlocks() {
        return SPACING_CHUNKS * 16;
    }

    @Override
    public String toString() {
        return "G18IslandPlan[spacingChunks=" + SPACING_CHUNKS + ", origin=(8," + ISLAND_Y
                + ",8), size=" + SIZE_X + "x" + SIZE_Y + "x" + SIZE_Z + ", spawn=(" + SPAWN.getX()
                + "," + SPAWN.getY() + "," + SPAWN.getZ() + ")]";
    }
}
