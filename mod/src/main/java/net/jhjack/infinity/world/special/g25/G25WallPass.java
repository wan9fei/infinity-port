package net.jhjack.infinity.world.special.g25;

import java.util.concurrent.atomic.AtomicInteger;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The post-decoration pass of 20w14inf's {@code G25} — {@code /warp wall} (id 545072168).
 *
 * <h2>Original (1.16, deobfuscated {@code G25.Generator.applyBiomeDecoration})</h2>
 * <pre>
 * void applyBiomeDecoration(WorldGenRegion region) {
 *     super.applyBiomeDecoration(region);                       // the ordinary overworld decoration
 *     int chunkX = region.getCenterX();
 *     int chunkZ = region.getCenterZ();
 *     if (chunkX == 0) {                                        // the x = 0 plane
 *         for (k = 0; k &lt; 16; k++)
 *             for (l = 0; l &lt; 256; l++)
 *                 region.setBlock((0, l, 16 * chunkZ + k), BEDROCK, 4);
 *         if (chunkZ == 0) {                                    // the door at (0, surface, 0)
 *             BlockPos surface = region.getHeight(WORLD_SURFACE_WG, (0, 0, 0));
 *             region.setBlock(surface, IRON_DOOR[facing = EAST, half = LOWER], 4);
 *             region.setBlock(surface.above(), IRON_DOOR[half = UPPER], 4);
 *         }
 *     }
 * }
 * </pre>
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li>The terrain is the <b>real</b> overworld generator
 *       ({@link net.jhjack.infinity.world.special.SpecialDimensionSettings#overworldGenerator}), and
 *       this pass runs at the tail of {@code ChunkGenerator#applyBiomeDecoration} — the exact seam of
 *       the original's {@code super} call (see
 *       {@link net.jhjack.infinity.world.special.SpecialDimension#decorate}).</li>
 *   <li>The wall spans the whole 26.3 column, {@code level.getMinY()} (−64) to {@code level.getMaxY()}
 *       (319), instead of the fixed {@code l = 0..255}: "one block thick, floor to ceiling of the
 *       world" is what the original meant, and 26.3's floor/ceiling are at different heights.</li>
 *   <li>The door height is measured <b>before</b> the wall is written. 1.16 measured it afterwards,
 *       when the heightmap already reported the top of the wall (y = 256), i.e. outside the build
 *       limit, so the door was dropped; measuring first is the intended "door at the surface".</li>
 * </ul>
 *
 * <p><b>Threading.</b> Called on the chunk-generation thread for one chunk at a time; it only touches
 * the {@code WorldGenLevel}/ {@code ChunkAccess} it is handed and never keeps state between chunks
 * (the only static state is a bounded diagnostics counter).
 */
public final class G25WallPass {

    /**
     * 26.3's {@code Block.UPDATE_CLIENTS}. The original passed {@code 4} (1.16's
     * {@code UPDATE_CLIENTS}); the value is irrelevant here because a {@code WorldGenRegion} writes
     * straight into the chunk and ignores the flags, but 2 is the honest translation.
     */
    private static final int PLACE_FLAGS = 2;

    /** Bounded INFO diagnostics for the first wall chunks of a session (report evidence). */
    private static final AtomicInteger LOGGED = new AtomicInteger();

    private G25WallPass() {}

    /**
     * Writes the wall plane of one chunk and, in chunk {@code (0, 0)}, the iron door.
     *
     * @return true when the chunk carries the wall (i.e. {@code chunkX == 0})
     */
    public static boolean apply(WorldGenLevel level, ChunkAccess chunk) {
        ChunkPos chunkPos = chunk.getPos();
        if (!G25WallPlan.isWallChunk(chunkPos.x())) {
            return false;
        }

        // Measured before the wall overwrites the column; see the class comment.
        int doorLowerY = G25WallPlan.isDoorChunk(chunkPos.x(), chunkPos.z())
                ? G25WallPlan.doorLowerY(topSolidY(chunk, G25WallPlan.DOOR_X, G25WallPlan.DOOR_Z))
                : -1;

        BlockState bedrock = Blocks.BEDROCK.defaultBlockState();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        // The original's l = 0..255 is "the whole column" (see G25WallPlan#wallMinY/wallMaxY).
        int minY = G25WallPlan.wallMinY(level.getMinY());
        int maxY = G25WallPlan.wallMaxY(level.getMinY(), level.getHeight());
        int placed = 0;

        for (int z = chunkPos.getMinBlockZ(); z <= chunkPos.getMaxBlockZ(); z++) {
            for (int y = minY; y <= maxY; y++) {
                level.setBlock(cursor.set(G25WallPlan.WALL_X, y, z), bedrock, PLACE_FLAGS);
                placed++;
            }
        }

        if (doorLowerY >= 0) {
            placeDoor(level, doorLowerY);
        }

        int logged = LOGGED.incrementAndGet();
        if (logged <= 8) {
            InfinityMod.LOGGER.info("[g25] wall chunk [{}, {}]: {} bedrock block(s) at x={} (y {}..{}){}",
                    chunkPos.x(), chunkPos.z(), placed, G25WallPlan.WALL_X, minY, maxY,
                    doorLowerY < 0 ? "" : ", iron door at (" + G25WallPlan.DOOR_X + ", " + doorLowerY
                            + ", " + G25WallPlan.DOOR_Z + ")");
        } else {
            InfinityMod.LOGGER.debug("[g25] wall chunk [{}, {}] built", chunkPos.x(), chunkPos.z());
        }
        return true;
    }

    /** {@code IRON_DOOR[facing = EAST]}, lower half at {@code doorLowerY}, upper half above it. */
    private static void placeDoor(WorldGenLevel level, int doorLowerY) {
        int lowerY = Math.min(doorLowerY, level.getMaxY() - 1);
        BlockState door = Blocks.IRON_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.EAST)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER);
        level.setBlock(new BlockPos(G25WallPlan.DOOR_X, lowerY, G25WallPlan.DOOR_Z), door,
                PLACE_FLAGS);
        level.setBlock(new BlockPos(G25WallPlan.DOOR_X, lowerY + 1, G25WallPlan.DOOR_Z),
                door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), PLACE_FLAGS);
    }

    /**
     * The topmost non-air block of a column of {@code chunk}, i.e. one below the original's
     * {@code getHeight(WORLD_SURFACE_WG, x, z)}.
     *
     * <p>{@code ChunkAccess#getHeight} primes the heightmap from the chunk's actual block states the
     * first time it is asked (26.3's replacement for the 1.16 heightmap that the decoration kept up to
     * date), so this is the surface as the vanilla decoration left it.
     */
    public static int topSolidY(ChunkAccess chunk, int x, int z) {
        return chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
    }
}
