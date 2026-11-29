package net.jhjack.infinity.world.special.g35;

import net.minecraft.core.BlockPos;

/**
 * The pure room grid of 20w14inf's {@code G35} — {@code /warp rooms} (id 985130845).
 *
 * <h2>Original (1.16, deobfuscated {@code G35.Generator.applyBiomeDecoration})</h2>
 * <pre>
 * boolean flag  = Math.floorMod(chunkX, 4) == 2;   // "this chunk column is a door column"
 * boolean flag1 = Math.floorMod(chunkZ, 4) == 2;
 * // 1. a brick ceiling over the whole chunk at y = 255, except one block:
 * for (k = 0..15) for (l = 0..15)
 *     if (l != 0 || k != 0 || !flag || !flag1) setBlock(16*chunkX + l, 255, 16*chunkZ + k, BRICKS);
 * // 2. a full-height brick wall on the chunk's minimum-x edge when chunkX % 4 == 0
 * if (chunkX % 4 == 0) {
 *     for (l = 0..15) for (y = 0..255) setBlock(16*chunkX, y, 16*chunkZ + l, BRICKS);
 *     if (flag1) { ...oak door (lower/upper) at the heightmap + wall torches east/west... }
 * }
 * // 3. the same on the minimum-z edge when chunkZ % 4 == 0, door facing south
 * if (chunkZ % 4 == 0) { ... }
 * </pre>
 *
 * <p>So a room is <b>4×4 chunks = 64×64 blocks</b>; the walls sit on the world's chunk-grid lines
 * {@code x = 64n} and {@code z = 64n}, and every wall gets a door at the middle of the room edge
 * ({@code floorMod(axis, 4) == 2}, i.e. 32 blocks into the room) with two wall torches above it.
 * The one skipped ceiling block falls on the chunk corner {@code (16x, 16z)} of every chunk whose
 * both coordinates are {@code 2 mod 4} — a one-block skylight in the middle of each room.
 *
 * <p>This class is the geometry only (no blocks, no level), so it is unit-testable: which chunk
 * columns carry a wall, which ones carry a door, where the skylight is, and where a room's centre
 * is. The 3D placement lives in {@link G35RoomsPass}.
 *
 * <h2>26.3 mapping</h2>
 * The original's ceiling height 255 is the top of the 1.16 world ({@code height = 256}), i.e. "the
 * brick slab is the build limit". 26.3's build limit is 319, so the port keeps the <b>meaning</b>
 * rather than the number: {@link #ceilingY(int)} returns the world's {@code getMaxY()}
 * ({@link #CEILING_Y} stays as the 1.16 reference value). The walls run from the world bottom
 * ({@code getMinY()}, −64 in 26.3, 0 in 1.16) up to the ceiling, so a room is a sealed box from the
 * bedrock floor to the build limit, with the same one-block skylight in the middle of its roof.
 */
public final class G35Grid {

    /** A room is this many chunks wide in both axes. */
    public static final int CHUNKS_PER_ROOM = 4;
    /** The same size in blocks. */
    public static final int BLOCKS_PER_ROOM = 64;
    /** {@code floorMod(chunk, 4) == 2}: the chunk column that carries a door in a wall. */
    public static final int DOOR_OFFSET = 2;
    /** The original's ceiling: 1.16's build limit - 1. 26.3 uses {@link #ceilingY(int)} instead. */
    public static final int CEILING_Y = 255;

    private G35Grid() {}

    /**
     * The y of the brick ceiling in a world whose build limit is {@code worldMaxY}: the ceiling is the
     * top of the world, like the original's {@code y = 255} in a 256-high world.
     */
    public static int ceilingY(int worldMaxY) {
        return worldMaxY;
    }

    /**
     * The y of the door's lower half: the first air block above the topmost non-air block of the
     * wall column, i.e. the original's {@code getHeightmapPos(WORLD_SURFACE_WG, (16i, 0, 16j))}.
     */
    public static int doorLowerY(int topSolidY) {
        return topSolidY + 1;
    }

    /** True when the chunk's minimum-x edge is a brick wall ({@code chunkX % 4 == 0}). */
    public static boolean xWall(int chunkX) {
        return Math.floorMod(chunkX, CHUNKS_PER_ROOM) == 0;
    }

    /** True when the chunk's minimum-z edge is a brick wall ({@code chunkZ % 4 == 0}). */
    public static boolean zWall(int chunkZ) {
        return Math.floorMod(chunkZ, CHUNKS_PER_ROOM) == 0;
    }

    /** True when the chunk carries the door of a north/south wall ({@code chunkX % 4 == 2}). */
    public static boolean xDoorColumn(int chunkX) {
        return Math.floorMod(chunkX, CHUNKS_PER_ROOM) == DOOR_OFFSET;
    }

    /** True when the chunk carries the door of an east/west wall ({@code chunkZ % 4 == 2}). */
    public static boolean zDoorColumn(int chunkZ) {
        return Math.floorMod(chunkZ, CHUNKS_PER_ROOM) == DOOR_OFFSET;
    }

    /** True when this chunk has the door of its minimum-x wall (facing east), as in the original. */
    public static boolean hasXWallDoor(int chunkX, int chunkZ) {
        return xWall(chunkX) && zDoorColumn(chunkZ);
    }

    /** True when this chunk has the door of its minimum-z wall (facing south), as in the original. */
    public static boolean hasZWallDoor(int chunkX, int chunkZ) {
        return zWall(chunkZ) && xDoorColumn(chunkX);
    }

    /**
     * The original's one-block ceiling hole: the corner block {@code (16x, 255, 16z)} is skipped
     * exactly when both chunk coordinates are {@code 2 mod 4}, i.e. once in the middle of a room.
     *
     * <p>In the original this reads like a leftover of the door condition ({@code flag} is the
     * <i>z</i>-door test but the <i>x</i>-wall branch uses it for the x edge); the port keeps it
     * verbatim because it is what the wiki calls the ceiling skylight.
     */
    public static boolean ceilingSkylight(int chunkX, int chunkZ) {
        return xDoorColumn(chunkX) && zDoorColumn(chunkZ);
    }

    /** The room index a block coordinate is in ({@code floorDiv(block, 64)}). */
    public static int roomIndex(int blockCoord) {
        return Math.floorDiv(blockCoord, BLOCKS_PER_ROOM);
    }

    /** The horizontal centre of room {@code (roomX, roomZ)}; y is a placeholder. */
    public static BlockPos roomCenter(int roomX, int roomZ) {
        return new BlockPos(roomX * BLOCKS_PER_ROOM + BLOCKS_PER_ROOM / 2, 0,
                roomZ * BLOCKS_PER_ROOM + BLOCKS_PER_ROOM / 2);
    }
}
