package net.jhjack.infinity.server;

import net.jhjack.infinity.InfinityConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelAccessor;

/**
 * Skips item entities that no player could observe.
 *
 * <h2>Why this is not "removing drops"</h2>
 *
 * <p>M27 made world generation silent and kept only single enclosed cave sources as generation-time
 * fluid ticks (see {@link GenerationFluidFilter}). A cave spring still flows, which is what the user
 * asked for, but a random dimension decorates its caves as densely as its surface: a single spring
 * can wash dozens of flower pots / torches / saplings. In a forceloaded or spawn-loaded dimension with
 * nobody inside, those washes still call {@code Block.dropResources} and pile up item entities for
 * five minutes; that is the memory/entity load the M16 freeze was fighting. The blocks still
 * disappear, the water still flows and the spring still behaves like vanilla - only the item entities
 * that would spawn more than {@value #DISTANCE} blocks away from every player are skipped. A player
 * standing in the area sees exactly the vanilla drops, because every observed position is outside
 * the suppression.
 *
 * <p>The rule is deliberately a pure distance/test:
 *
 * <ul>
 *   <li>only random {@code infinity:dim_<id>} dimensions;</li>
 *   <li>only when no player of that dimension is within {@value #DISTANCE} blocks of the destroyed
 *       block (horizontal and vertical distance, the same {@code distanceToSqr} the game uses);</li>
 *   <li>the vanilla levels, the G dimensions and the test dimensions are untouched;</li>
 *   <li>player mining never goes through the suppressed call sites
 *       ({@code Block#playerDestroy} and {@code Level#destroyBlock(pos, false, player)}), so a
 *       player's own block always drops.</li>
 * </ul>
 *
 * <p>This is the observable-feature boundary: an item entity 129 blocks away is outside the
 * simulation/render distance of every player in that dimension, cannot be picked up and will despawn
 * before anyone can reach it. Suppressing it changes nothing a player can see, while it removes the
 * unobserved item flood that is the actual lag source. {@code -Dinfinity.unobservedDrops=false}
 * restores the raw behaviour for A/B measurements.
 */
public final class UnobservedDrops {

    /** Suppression radius in blocks; 128 = the far edge of the largest supported simulation view. */
    public static final double DISTANCE = 128.0;

    private static final double DISTANCE_SQR = DISTANCE * DISTANCE;

    private UnobservedDrops() {}

    /** Whether the unobserved-item gate is active for this level and position. */
    public static boolean shouldSuppress(LevelAccessor level, BlockPos pos) {
        if (!InfinityConfig.unobservedDrops()) {
            return false;
        }
        ServerLevel server = serverLevelOf(level);
        if (server == null || !RandomDimensions.isRandomDimension(server)) {
            return false;
        }
        return !hasPlayerWithin(server, pos, DISTANCE_SQR);
    }

    /**
     * Whether any player of {@code level} is within {@code distanceSqr} of {@code pos}.
     *
     * <p>Only players of the same dimension count: an item entity in {@code dim_59} is not observable
     * by a player standing in the overworld, and {@link ServerLevel#players()} is already per level.
     */
    public static boolean hasPlayerWithin(ServerLevel level, BlockPos pos, double distanceSqr) {
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)
                    <= distanceSqr) {
                return true;
            }
        }
        return false;
    }

    /** Resolves the {@link ServerLevel} behind a {@link LevelAccessor} (including a WorldGenRegion). */
    private static ServerLevel serverLevelOf(LevelAccessor level) {
        if (level instanceof ServerLevel serverLevel) {
            return serverLevel;
        }
        if (level instanceof WorldGenRegion region) {
            return region.getLevel();
        }
        return null;
    }
}
