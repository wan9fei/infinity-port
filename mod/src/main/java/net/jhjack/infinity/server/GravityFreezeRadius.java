package net.jhjack.infinity.server;

import java.util.concurrent.atomic.AtomicLong;
import net.jhjack.infinity.InfinityConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

/**
 * The positional backstop of the gravity-block freeze (M38), extended by the M39 post-burst hold.
 *
 * <h2>The gap this closes</h2>
 * The M36.8 freeze has three hooks, and all three work at <b>schedule time</b>:
 *
 * <ol>
 *   <li>{@code WorldGenRegion#getBlockTicks()} - a {@code Fallable} tick a feature/structure schedules
 *       while generating is dropped ({@code generation});</li>
 *   <li>{@code LevelTicks#schedule} - dropped while {@code PostProcessGuard} says a chunk promotion is
 *       replaying its post-process ({@code postprocess});</li>
 *   <li>{@code LevelChunk#unpackTicks} - the pending ticks a chunk brings in from generation or a
 *       legacy save ({@code loaded}).</li>
 * </ol>
 *
 * <p>The 2026-11-23 100-hop relay stress test measured that those three are <b>not enough</b>. Two
 * dimensions still produced <b>6,253</b> and <b>16,203</b> {@code FallingBlockEntity}s while the
 * counters reported {@code generation = 204,000 dropped} (the freeze clearly working),
 * {@code postprocess = 46} and <b>{@code loaded = 0}</b>. In other words: something scheduled those
 * ticks on the <b>live</b> level through a path none of the three hooks observe - the most likely
 * candidate is a chunk-promotion / neighbour-update path rewritten by C2ME, which the handover
 * document for the M36.8 work already flagged as a possibility ("a mod that rewrites chunk promotion
 * can also move the shape replay elsewhere").
 *
 * <h2>Why the fix is positional instead of a fourth schedule hook</h2>
 * Chasing the exact fourth path means guessing at another mod's internals, and a future version can
 * move it again. {@code FallingBlock#tick} is the <b>single funnel</b> every path has to go through:
 * whatever scheduled the tick, the block only becomes an entity there. So this class decides at that
 * funnel:
 *
 * <pre>
 *   a falling block in a random dimension stays frozen unless a player is close enough to see it fall
 * </pre>
 *
 * <p>That is exactly the behaviour the user asked for from the start ("generated sand hangs in the
 * air like vanilla's generated floating sand; a player edit makes it fall"), and it is
 * <b>independent of how the tick was scheduled</b>. It is also cheap: the check runs once per
 * <i>potential</i> fall, and a cancelled tick is not rescheduled, so a 16k-block avalanche costs one
 * pass and then stops existing.
 *
 * <h2>M39: the post-burst hold is the first gate</h2>
 *
 * <p>{@link FallBurstTracker} kills a cubic falling-block burst immediately and then arms a
 * {@code guard.fallingBurstHoldTicks} window (default 100 ticks = 5 s). During that window this
 * funnel returns {@code true} for <b>every</b> gravity block of the dimension, even one standing next
 * to a player: the burst must not be able to respawn from a cascade that is already in flight. The
 * only exception is the explicit {@code guard.fallingBurstThawRadius} hole (default 0 = no hole),
 * which exists for servers that want the player's own local edit to still work during the hold.
 * When the hold expires nothing is re-thawed: an already floating block stays floating (vanilla
 * generated-floating-sand behaviour) and the next player-triggered NC update falls normally again,
 * i.e. the ordinary {@code gravityFreezeRadius} rule below takes over.
 *
 * <h2>Why a radius and not "only player-placed blocks"</h2>
 * The game does not record who placed a block. A radius is the honest approximation and it is the
 * same model the existing thaw already uses ({@code gravityThawRadius} wakes frozen blocks around a
 * player's edit). The difference is the size: {@code gravityFreezeRadius} (default 64) is a
 * <b>view</b> radius, not an edit radius - far enough that an avalanche a player caused is never
 * frozen mid-fall, close enough that the unobserved bulk of a dimension never turns into entities.
 */
public final class GravityFreezeRadius {

    private static final AtomicLong FROZEN_BY_DISTANCE = new AtomicLong();
    private static final AtomicLong FROZEN_BY_HOLD = new AtomicLong();

    private GravityFreezeRadius() {}

    /** How many falling-block ticks were cancelled because no player was near (diagnostics). */
    public static long frozenByDistance() {
        return FROZEN_BY_DISTANCE.get();
    }

    /** How many falling-block ticks were cancelled by the M39 post-burst hold (diagnostics). */
    public static long frozenByBurstHold() {
        return FROZEN_BY_HOLD.get();
    }

    /** Clears the counters (tests / server stop). */
    public static void reset() {
        FROZEN_BY_DISTANCE.set(0);
        FROZEN_BY_HOLD.set(0);
    }

    /**
     * The pure decision of the ordinary positional backstop.
     *
     * @param freezeEnabled {@code gravityBlocksFreezeOnWorldgen}
     * @param randomDimension whether the level is an {@code infinity:dim_<id>}
     * @param radius        {@code gravityFreezeRadius}; {@code <= 0} disables the backstop
     * @param nearestPlayerDistanceSqr squared distance to the nearest player, or
     *                                 {@link Double#POSITIVE_INFINITY} when nobody is online
     * @return {@code true} when the falling block must stay where it is
     */
    public static boolean freezeFarFromPlayers(boolean freezeEnabled, boolean randomDimension,
                                               int radius, double nearestPlayerDistanceSqr) {
        if (!freezeEnabled || !randomDimension || radius <= 0) {
            return false;
        }
        double limit = (double) radius * (double) radius;
        return !(nearestPlayerDistanceSqr <= limit);
    }

    /**
     * The decision for one block of one level.
     *
     * <h2>Hot path order (docs/research/84 §5.5)</h2>
     * cached booleans → dimension identity → O(1) hold lookup → (only if not held) the nearest-player
     * distance and numeric radius. Nothing here reads a config file: everything is a memoised boolean
     * or integer, and the hold state is one interned-key map read.
     *
     * @return {@code true} when {@code FallingBlock#tick} must be cancelled
     */
    public static boolean freeze(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return false;
        }
        boolean burstKill = GuardTuning.fallingBurstKill();
        boolean gravityFreeze = InfinityConfig.gravityBlocksFreezeOnWorldgen();
        if (!burstKill && !gravityFreeze) {
            return false;
        }
        if (!RandomDimensions.isRandomDimension(level)) {
            return false;
        }
        // M39 post-burst hold: even a block next to a player stays put, unless an explicit thaw hole
        // was configured (default 0 = no hole).
        if (burstKill && FallBurstTracker.inHold(level)) {
            int thawRadius = GuardTuning.fallingBurstThawRadius();
            if (thawRadius <= 0) {
                FROZEN_BY_HOLD.incrementAndGet();
                return true;
            }
            double nearest = nearestPlayerDistanceSqr(level, pos);
            double limit = (double) thawRadius * (double) thawRadius;
            if (!(nearest <= limit)) {
                FROZEN_BY_HOLD.incrementAndGet();
                return true;
            }
            // The configured hole around a player: let vanilla physics run during the hold.
            return false;
        }
        if (!gravityFreeze) {
            return false;
        }
        int radius = InfinityConfig.gravityFreezeRadius();
        if (radius <= 0) {
            return false;
        }
        double nearest = nearestPlayerDistanceSqr(level, pos);
        if (!freezeFarFromPlayers(true, true, radius, nearest)) {
            return false;
        }
        FROZEN_BY_DISTANCE.incrementAndGet();
        return true;
    }

    /**
     * Squared distance from {@code pos} to the nearest player of {@code level}, or
     * {@link Double#POSITIVE_INFINITY} when the level has nobody inside.
     *
     * <p>Iterates {@link ServerLevel#players()} rather than calling a {@code getNearestPlayer}
     * overload: the overload set differs between versions and this loop is a handful of subtractions
     * for the player counts a server actually has.
     */
    public static double nearestPlayerDistanceSqr(ServerLevel level, BlockPos pos) {
        double best = Double.POSITIVE_INFINITY;
        if (level == null || pos == null) {
            return best;
        }
        for (Player player : level.players()) {
            if (player == null) {
                continue;
            }
            double distance = player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D,
                    pos.getZ() + 0.5D);
            if (distance < best) {
                best = distance;
            }
        }
        return best;
    }
}
