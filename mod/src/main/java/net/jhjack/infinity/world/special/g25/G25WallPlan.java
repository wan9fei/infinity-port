package net.jhjack.infinity.world.special.g25;

import java.util.List;
import net.minecraft.core.BlockPos;

/**
 * The registry-free rules of 20w14inf's {@code G25} ({@code /warp wall}): the bedrock wall at
 * {@code x = 0}, its iron door at {@code (0, surface, 0)} and the red/blue half colours.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G25 extends NormalDimension {                     // ordinary overworld terrain
 *     private static final Vector3f RED  = new Vector3f(1, 0, 0);
 *     private static final Vector3f BLUE = new Vector3f(0, 0, 1);
 *
 *     static Vector3f getHalfColor(BlockPos pos) {
 *         if (pos.getX() &gt; 0) return RED;
 *         return pos.getX() &lt; 0 ? BLUE : b;               // b = the inherited default tint
 *     }
 *     Vector3f getExtraTint(BlockState state, BlockPos pos) { return getHalfColor(pos); }
 *     &lt;T extends LivingEntity&gt; Vector3f getEntityExtraTint(T entity) { return getHalfColor(entity.blockPosition()); }
 *
 *     static class Generator extends OverworldLevelSource {
 *         void applyBiomeDecoration(WorldGenRegion region) {
 *             super.applyBiomeDecoration(region);
 *             if (region.getCenterX() == 0) {
 *                 for (int k = 0; k &lt; 16; k++)              // the whole chunk column at x = 0
 *                   for (int l = 0; l &lt; 256; l++)
 *                     region.setBlock((0, l, 16 * chunkZ + k), BEDROCK, 4);
 *                 if (chunkZ == 0) {
 *                     BlockPos surface = region.getHeight(WORLD_SURFACE_WG, (0, 0, 0));
 *                     BlockState door = IRON_DOOR[facing = EAST, half = LOWER];
 *                     region.setBlock(surface, door, 4);
 *                     region.setBlock(surface.above(), door[half = UPPER], 4);
 *                 }
 *             }
 *         }
 *     }
 * }
 * </pre>
 *
 * <p>So the wall is a one-block-thick plane of bedrock at {@code x = 0} spanning the whole world
 * height, with an iron door at the world surface of {@code (0, 0)}. The colour half is <b>not</b>
 * terrain: it is a per-block/per-entity tint, which the port implements in its own client mixins
 * ({@code net.jhjack.infinity.mixin.batche}).
 */
public final class G25WallPlan {

    /** The plane of the wall. */
    public static final int WALL_X = 0;

    /** The column that carries the door. */
    public static final int DOOR_X = 0;
    public static final int DOOR_Z = 0;

    /**
     * The arrival column: two blocks east of the wall, on the red side, so the visitor sees the door
     * (the original spawns on the overworld surface; the wall makes the {@code (0, 0)} column
     * unstandable, so the port moves the arrival next to it).
     */
    public static final int SPAWN_X = 2;
    public static final int SPAWN_Z = 0;

    /** The original's {@code RED} ({@code 1, 0, 0}) as a packed ARGB tint. */
    public static final int RED_TINT = 0xFFFF0000;

    /** The original's {@code BLUE} ({@code 0, 0, 1}) as a packed ARGB tint. */
    public static final int BLUE_TINT = 0xFF0000FF;

    /** The inherited tint ({@code b}): no multiplication, so white. */
    public static final int NO_TINT = 0xFFFFFFFF;

    private G25WallPlan() {}

    /** True for the chunks the wall is written in ({@code region.getCenterX() == 0}). */
    public static boolean isWallChunk(int chunkX) {
        return chunkX == WALL_X;
    }

    /** True for the chunk that also carries the door. */
    public static boolean isDoorChunk(int chunkX, int chunkZ) {
        return chunkX == (WALL_X >> 4) && chunkZ == (DOOR_Z >> 4);
    }

    /** True for the blocks of the wall plane. */
    public static boolean isWall(int x) {
        return x == WALL_X;
    }

    /** {@code pos.getX() > 0}: the red half. */
    public static boolean isRedSide(int x) {
        return x > 0;
    }

    /** {@code pos.getX() < 0}: the blue half. */
    public static boolean isBlueSide(int x) {
        return x < 0;
    }

    /**
     * The {@code getExtraTint} of the original, as a packed ARGB colour: red east of the wall, blue
     * west of it, and no tint at all on {@code x == 0} (the original returns the inherited vector).
     */
    public static int tintFor(int x) {
        if (isRedSide(x)) {
            return RED_TINT;
        }
        return isBlueSide(x) ? BLUE_TINT : NO_TINT;
    }

    /** True when {@link #tintFor(int)} changes the colour (i.e. the position is inside a coloured half). */
    public static boolean hasTint(int x) {
        return x != WALL_X;
    }

    /**
     * The y of the door's lower half: the first air block above the topmost non-air block.
     *
     * <p>In 1.16 the original asked for {@code getHeight(WORLD_SURFACE_WG, (0, 0, 0))} <b>after</b> the
     * bedrock wall had been written, so the answer was the top of the 0..255 wall (y = 256) — outside
     * the build limit, which drops the door silently. The port measures the terrain surface
     * <i>before</i> it writes the wall ({@link G25WallPass#apply}), so the door really is a door at
     * ground level; that is the one deliberate geometry deviation of this dimension (see the report).
     *
     * @param topSolidY the topmost non-air block of the {@code (0, 0)} column
     */
    public static int doorLowerY(int topSolidY) {
        return topSolidY + 1;
    }

    /** The y of the door's upper half. */
    public static int doorUpperY(int topSolidY) {
        return topSolidY + 2;
    }

    /** The y of the arrival point: the first air block above the topmost non-air block. */
    public static int spawnY(int topSolidY) {
        return topSolidY + 1;
    }

    /**
     * The columns the arrival point is searched in, nearest to the door first.
     *
     * <p>All candidates are east of the wall (the red side, {@code x > 0}), so the visitor never lands
     * on the wall top — the generic spawn search would, because the wall is bedrock all the way to
     * {@code level.getMaxY()}. The first candidate whose surface is dry ({@link #isDryColumn}) wins;
     * if the whole coast is flooded, the first one is used anyway and the visitor arrives swimming.
     */
    public static List<BlockPos> spawnCandidates() {
        return List.of(
                new BlockPos(SPAWN_X, 0, SPAWN_Z),
                new BlockPos(SPAWN_X, 0, 4),
                new BlockPos(SPAWN_X, 0, -4),
                new BlockPos(SPAWN_X, 0, 8),
                new BlockPos(SPAWN_X, 0, -8),
                new BlockPos(SPAWN_X + 2, 0, SPAWN_Z),
                new BlockPos(SPAWN_X + 6, 0, SPAWN_Z),
                new BlockPos(SPAWN_X + 10, 0, SPAWN_Z));
    }

    /**
     * True when a column is dry land: its {@code WORLD_SURFACE} height (the first air y, i.e. the
     * topmost non-air block + 1) is at least two blocks above the sea level.
     *
     * <p>The margin is what makes the test usable without a second heightmap: a flooded column's
     * topmost non-air block is the sea itself, so its height is exactly {@code seaLevel + 1} and is
     * rejected, while a beach whose ground blocks are at sea level reports {@code seaLevel + 2}.
     */
    public static boolean isDryColumn(int firstAirY, int seaLevel) {
        return firstAirY > seaLevel + 1;
    }

    /** The lowest y of the wall in a 26.3 world (the original's {@code l = 0}). */
    public static int wallMinY(int worldMinY) {
        return worldMinY;
    }

    /** The highest y of the wall in a 26.3 world (the original's {@code l < 256}). */
    public static int wallMaxY(int worldMinY, int worldHeight) {
        return worldMinY + worldHeight - 1;
    }

    /** True for a block position inside the wall plane and the world. */
    public static boolean isWallBlock(int x, int y, int z, int worldMinY, int worldHeight) {
        return isWall(x) && y >= wallMinY(worldMinY) && y <= wallMaxY(worldMinY, worldHeight);
    }

    /** {@code wall(x=0, door=(0,y,0), red +x / blue -x)} as a one-liner. */
    public static String describe() {
        return "wall(x=" + WALL_X + ", door=(" + DOOR_X + ",," + DOOR_Z + "), +x=red, -x=blue)";
    }
}
