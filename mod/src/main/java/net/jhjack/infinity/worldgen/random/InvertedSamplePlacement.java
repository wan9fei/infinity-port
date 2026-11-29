package net.jhjack.infinity.worldgen.random;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Places the arrival platform of the {@code /infinity test inverted} sample dimension (M42-G).
 *
 * <p>The inverted dimension has no walkable ground at the player's altitude: the whole landscape hangs
 * from the build limit and the only "floor" is the {@link MirrorTerrain#FLOOR_LAYERS}-block bedrock
 * layer at {@code minY}. Falling from an inverted plain therefore means a ~250-block drop onto
 * bedrock, and spawning on the terrain would either put the player inside the hanging rock or in
 * free fall. A small hand-built ledge is the least invasive way to make the sample enterable:
 *
 * <ul>
 *   <li>feet position is {@link SampleDimensions#platformY} blocks below the first downward-facing
 *       surface of the column (the "ceiling"), so the player stands <b>under</b> the inverted
 *       landscape and sees it above, which is the point of the sample;</li>
 *   <li>the 5x5 stone-brick base sits at feet Y - 1, with four sea lanterns on corner pillars so the
 *       default client lighting shows the ledge and a little of the hanging surface above it;</li>
 *   <li>everything is deterministic from the world seed and the column's own blocks, so a rebuilt
 *       test dimension gets the same ledge.</li>
 * </ul>
 *
 * <p>Only called from {@code TestDimensions} on the server thread, once per requested dimension
 * (and again for a "already exists" request, which is idempotent: the platform blocks are simply
 * re-set).
 */
public final class InvertedSamplePlacement {

    /** Ledge half-width in blocks: 5x5 (feet column in the centre). */
    public static final int RADIUS = 2;

    /** Corner lamp pillars are this tall above the ledge (feet Y). */
    public static final int LAMP_PILLAR_HEIGHT = 3;

    private InvertedSamplePlacement() {}

    /**
     * Builds the arrival ledge of the inverted sample at {@code (x, z)} and returns the feet position.
     *
     * <p>Must run on the server thread with the chunk already loaded (the helper reads the column to
     * find the hanging ceiling).
     */
    public static BlockPos arrival(ServerLevel level, int x, int z) {
        int minY = level.getMinY();
        int maxYExclusive = level.getMaxY() + 1;
        int ceiling = SampleDimensions.ceilingY(minY, maxYExclusive,
                y -> !level.getBlockState(new BlockPos(x, y, z)).isAir());
        int feetY = SampleDimensions.platformY(minY, maxYExclusive, ceiling);
        buildLedge(level, x, feetY, z);
        return new BlockPos(x, feetY, z);
    }

    /** Writes the 5x5 stone-brick base, the corner lantern pillars and clears the walk space. */
    public static void buildLedge(ServerLevel level, int x, int feetY, int z) {
        BlockState bricks = Blocks.STONE_BRICKS.defaultBlockState();
        BlockState lantern = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                level.setBlockAndUpdate(new BlockPos(x + dx, feetY - 1, z + dz), bricks);
                for (int dy = 0; dy <= 2; dy++) {
                    level.setBlockAndUpdate(new BlockPos(x + dx, feetY + dy, z + dz), air);
                }
            }
        }
        // Four corner lamp pillars give the default (dark, skylight-starved) sample some local light
        // without turning it into a lit normal dimension: they are the only light sources.
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                int px = x + sx * RADIUS;
                int pz = z + sz * RADIUS;
                for (int dy = 0; dy < LAMP_PILLAR_HEIGHT; dy++) {
                    level.setBlockAndUpdate(new BlockPos(px, feetY + dy, pz), bricks);
                }
                level.setBlockAndUpdate(new BlockPos(px, feetY + LAMP_PILLAR_HEIGHT, pz), lantern);
            }
        }
    }
}
