package net.jhjack.infinity.world.special.g35;

import java.util.concurrent.atomic.AtomicInteger;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The post-decoration pass of 20w14inf's {@code G35} — {@code /warp rooms} (id 985130845).
 *
 * <h2>Original (1.16, deobfuscated {@code G35.Generator.applyBiomeDecoration})</h2>
 * <pre>
 * void applyBiomeDecoration(WorldGenRegion region) {
 *     super.applyBiomeDecoration(region);                    // ordinary overworld decoration
 *     int i = region.getCenterX();
 *     int j = region.getCenterZ();
 *     boolean flag  = Math.floorMod(i, 4) == 2;              // "door column" on x
 *     boolean flag1 = Math.floorMod(j, 4) == 2;              // "door column" on z
 *     // 1. the ceiling of the whole chunk at y = 255, minus one block
 *     for (k = 0..15) for (l = 0..15)
 *         if (l != 0 || k != 0 || !flag || !flag1)
 *             setBlock(16*i + l, 255, 16*j + k, BRICKS);
 *     // 2. the minimum-x wall on the chunk line, 0..255
 *     if (i % 4 == 0) {
 *         for (i1 = 0..15) for (k1 = 0..255) setBlock(16*i, k1, 16*j + i1, BRICKS);
 *         if (flag1) { oak door (EAST) at the heightmap + two wall torches east/west }
 *     }
 *     // 3. the minimum-z wall, same deal, door facing SOUTH
 *     if (j % 4 == 0) { ... }
 * }
 * </pre>
 *
 * <p>See {@link G35Grid} for the grid arithmetic and the height mapping (26.3 ceiling = build limit).
 *
 * <h2>Door height, a deliberate deviation</h2>
 * The original queries {@code getHeight(WORLD_SURFACE_WG, (16i, 0, 16j))} <b>after</b> the brick wall
 * and ceiling have been written, so the 1.16 heightmap reports the top of the wall (y = 256) — outside
 * the build limit, which drops the door and its torches without an error. The port measures the
 * terrain surface <b>before</b> it writes the wall, so the oak doors and torches are where the wiki
 * shows them: at ground level in the middle of each room edge. Everything else (facing, halves, torch
 * positions, both doors sharing the {@code (16i, 16j)} column) is the original's.
 *
 * <h2>Threading</h2>
 * Stateless apart from a bounded diagnostics counter; it only touches the level/chunk it is handed.
 * The wall torches of a south-facing door land one block north of the door, i.e. in the previous
 * chunk, exactly like the original — that column is inside the decoration region's write zone.
 */
public final class G35RoomsPass {

    /** 26.3's {@code Block.UPDATE_CLIENTS} (the original's {@code 4}; worldgen ignores the flags). */
    private static final int PLACE_FLAGS = 2;

    /** The chunk side in blocks (the original's {@code 16 * chunkX} arithmetic). */
    private static final int CHUNK = 16;

    /** Bounded INFO diagnostics for the first room chunks of a session (report evidence). */
    private static final AtomicInteger LOGGED = new AtomicInteger();

    private G35RoomsPass() {}

    /** Writes the room grid of one chunk: the original's three loops. */
    public static void apply(WorldGenLevel level, ChunkAccess chunk) {
        ChunkPos chunkPos = chunk.getPos();
        int chunkX = chunkPos.x();
        int chunkZ = chunkPos.z();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        int minY = level.getMinY();
        int maxY = level.getMaxY();
        int ceilingY = G35Grid.ceilingY(maxY);

        BlockState bricks = Blocks.BRICKS.defaultBlockState();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        boolean xDoor = G35Grid.hasXWallDoor(chunkX, chunkZ);
        boolean zDoor = G35Grid.hasZWallDoor(chunkX, chunkZ);
        // Both door kinds sit on the same column (16i, 16j); measured before the wall covers it.
        int doorLowerY = (xDoor || zDoor)
                ? G35Grid.doorLowerY(topSolidY(chunk, minX, minZ))
                : -1;

        // 1. The ceiling of the whole chunk, minus the original's one-block skylight.
        boolean skylight = G35Grid.ceilingSkylight(chunkX, chunkZ);
        for (int dz = 0; dz < CHUNK; dz++) {
            for (int dx = 0; dx < CHUNK; dx++) {
                if (skylight && dx == 0 && dz == 0) {
                    continue;
                }
                level.setBlock(cursor.set(minX + dx, ceilingY, minZ + dz), bricks, PLACE_FLAGS);
            }
        }

        // 2. The minimum-x wall, with its door at the middle of the room edge.
        if (G35Grid.xWall(chunkX)) {
            for (int dz = 0; dz < CHUNK; dz++) {
                for (int y = minY; y <= ceilingY; y++) {
                    level.setBlock(cursor.set(minX, y, minZ + dz), bricks, PLACE_FLAGS);
                }
            }
            if (xDoor) {
                placeDoor(level, minX, minZ, Direction.EAST, doorLowerY, maxY);
            }
        }

        // 3. The minimum-z wall, same deal, door facing south.
        if (G35Grid.zWall(chunkZ)) {
            for (int dx = 0; dx < CHUNK; dx++) {
                for (int y = minY; y <= ceilingY; y++) {
                    level.setBlock(cursor.set(minX + dx, y, minZ), bricks, PLACE_FLAGS);
                }
            }
            if (zDoor) {
                placeDoor(level, minX, minZ, Direction.SOUTH, doorLowerY, maxY);
            }
        }

        int logged = LOGGED.incrementAndGet();
        if (logged <= 12) {
            InfinityMod.LOGGER.info(
                    "[g35] room chunk [{}, {}] ceiling={} (y {}..{}) walls={}{} door={} skylight={}",
                    chunkX, chunkZ, ceilingY, minY, ceilingY, G35Grid.xWall(chunkX) ? "x" : "-",
                    G35Grid.zWall(chunkZ) ? "z" : "-", doorOf(chunkX, chunkZ), skylight);
        } else {
            InfinityMod.LOGGER.debug("[g35] room chunk [{}, {}]", chunkX, chunkZ);
        }
    }

    /** {@code east}/{@code south}/{@code none}: which wall of the chunk carries the door. */
    static String doorOf(int chunkX, int chunkZ) {
        if (G35Grid.hasXWallDoor(chunkX, chunkZ)) {
            return "east";
        }
        if (G35Grid.hasZWallDoor(chunkX, chunkZ)) {
            return "south";
        }
        return "none";
    }

    /**
     * The original's door: lower half at the first air block above the terrain surface, upper half
     * above it, and one wall torch on each side of the wall two blocks above the door's lower half.
     */
    private static void placeDoor(WorldGenLevel level, int x, int z, Direction facing,
                                  int doorLowerY, int maxY) {
        int lowerY = Math.min(doorLowerY, maxY);
        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, facing);
        level.setBlock(new BlockPos(x, lowerY, z),
                door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), PLACE_FLAGS);

        int upperY = Math.min(lowerY + 1, maxY);
        level.setBlock(new BlockPos(x, upperY, z),
                door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), PLACE_FLAGS);

        int torchY = Math.min(upperY + 1, maxY);
        BlockPos above = new BlockPos(x, torchY, z);
        if (facing.getAxis() == Direction.Axis.X) {
            level.setBlock(above.east(), torch(Direction.EAST), PLACE_FLAGS);
            level.setBlock(above.west(), torch(Direction.WEST), PLACE_FLAGS);
        } else {
            level.setBlock(above.north(), torch(Direction.NORTH), PLACE_FLAGS);
            level.setBlock(above.south(), torch(Direction.SOUTH), PLACE_FLAGS);
        }
    }

    /** {@code WALL_TORCH} facing {@code direction} (the property's value is the direction it faces). */
    private static BlockState torch(Direction direction) {
        return Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, direction);
    }

    /**
     * The topmost non-air block of a column of {@code chunk}, i.e. one below the original's
     * {@code getHeight(WORLD_SURFACE_WG, x, z)}.
     *
     * <p>{@code ChunkAccess#getHeight} primes the heightmap from the chunk's actual block states the
     * first time it is asked, so this is the decorated surface, trees included.
     */
    public static int topSolidY(ChunkAccess chunk, int x, int z) {
        return chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
    }
}
