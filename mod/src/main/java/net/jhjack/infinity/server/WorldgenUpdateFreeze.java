package net.jhjack.infinity.server;

import java.util.concurrent.atomic.AtomicLong;
import net.jhjack.infinity.InfinityConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/**
 * Keeps a random dimension's generated blocks and fluids <b>static until a player is close enough to
 * observe them</b> (M38).
 *
 * <h2>Why this exists</h2>
 * {@code worldgenSilentUpdates} already makes generation-time writes silent (the {@code WorldGenRegion}
 * mixin strips the neighbour-update flags), and {@code worldgenSilentFluidTicks} filters the fluid
 * ticks generation schedules explicitly. The 2026-11-23 stress test showed those two are not enough:
 * water in a generated dimension was still flowing, and support-dependent blocks (carpet, doors,
 * lanterns, ...) were still popping off. The mechanism is the same as the falling-block gap in
 * {@link GravityFreezeRadius}: a path that runs on the <b>live</b> level after the write
 * (chunk promotion, a neighbour update from a structure/feature step, a foreign mod's rewrite of
 * promotion) is outside the generation scope, so the silent-write policy never sees it.
 *
 * <h2>The two funnels</h2>
 * Both are single dispatch points every path must go through, exactly like
 * {@code FallingBlock#tick}:
 *
 * <ul>
 *   <li>{@code BlockBehaviour.BlockStateBase#updateShape} - the public method that delegates to the
 *       block's own {@code updateShape}; a support-dependent block that decides "I can no longer
 *       survive" returns {@code AIR} from here. Freezing means: <b>if the vanilla result is air and
 *       the original block was not, keep the original block</b>. That is deliberately narrow -
 *       legitimate shape recalculation (stairs, fences, walls, redstone dust) is untouched, only the
 *       "pop off" transition is suppressed.</li>
 *   <li>{@code FluidState#tick} - the fluid tick funnel (the same method {@code FluidStateMixin} already
 *       hooks for the post-process fix). Freezing means: a fluid tick far from every player is
 *       cancelled, so a generated ocean/lake/waterlogged block never starts spreading.</li>
 * </ul>
 *
 * <h2>Why a distance and not "only generation-written blocks"</h2>
 * The game does not persist "who wrote this block". A radius is the same honest approximation the
 * existing thaw already uses, and it matches the user's model: a random dimension is a static diorama
 * until somebody walks into it. The radius is a <b>view</b> radius (default 64 blocks), deliberately
 * much larger than {@code gravityThawRadius} (an edit radius) - a player who digs next to a sand wall
 * must not freeze their own avalanche mid-air.
 *
 * <p>Because a cancelled tick/schedule is never replayed, approaching a frozen area does <b>not</b>
 * resurrect old work: the area simply starts behaving normally for <i>new</i> neighbour updates. That
 * is what keeps an approach from turning into a tick flood.
 */
public final class WorldgenUpdateFreeze {

    private static final AtomicLong SHAPE_FROZEN = new AtomicLong();
    private static final AtomicLong FLUID_FROZEN = new AtomicLong();
    private static final AtomicLong CORAL_FROZEN = new AtomicLong();
    private static final AtomicLong COPPER_FROZEN = new AtomicLong();

    private WorldgenUpdateFreeze() {}

    /** How many {@code updateShape} pop-offs were suppressed (diagnostics). */
    public static long shapeFrozen() {
        return SHAPE_FROZEN.get();
    }

    /** How many fluid ticks were cancelled because no player was near (diagnostics). */
    public static long fluidFrozen() {
        return FLUID_FROZEN.get();
    }

    /** Suppressed dry checks, including attempts to schedule the next link in a chain. */
    public static long coralFrozen() { return CORAL_FROZEN.get(); }

    public static boolean freezeCoral(BlockGetter reader, BlockPos pos) {
        // WorldGenRegion and parallel chunk builders must not traverse the live player list.
        if (reader instanceof ServerLevel level && level.getServer().isSameThread() && unobserved(level, pos)) {
            CORAL_FROZEN.incrementAndGet();
            return true;
        }
        return false;
    }

    public static boolean inertTrialBlock(BlockState state) {
        return (state.is(Blocks.TRIAL_SPAWNER) || state.is(Blocks.VAULT))
                && !state.hasAnalogOutputSignal() && !state.isSignalSource();
    }

    /** The direct and through-conductor comparator reads can both cross a chunk border. */
    public static boolean trialScanCrossesChunk(Block source, BlockPos origin, BlockPos target) {
        return (source == Blocks.TRIAL_SPAWNER || source == Blocks.VAULT)
                && (origin.getX() >> 4 != target.getX() >> 4 || origin.getZ() >> 4 != target.getZ() >> 4);
    }

    public static long copperFrozen() { return COPPER_FROZEN.get(); }

    public static boolean freezeCopper(ServerLevel level, BlockPos pos) {
        if (!level.getServer().isSameThread() || !unobserved(level, pos)) return false;
        COPPER_FROZEN.incrementAndGet();
        return true;
    }

    /** Clears diagnostic counters. */
    public static void reset() {
        SHAPE_FROZEN.set(0);
        FLUID_FROZEN.set(0);
        CORAL_FROZEN.set(0);
        COPPER_FROZEN.set(0);
        FireSpreadBudget.reset();
    }

    // ---------------------------------------------------------------------------------------
    // Pure decisions
    // ---------------------------------------------------------------------------------------

    /**
     * Whether an {@code updateShape} result must be replaced by the original block.
     *
     * @param freezeEnabled  {@code worldgenUpdateFreeze}
     * @param randomDimension whether the level is an {@code infinity:dim_<id>}
     * @param radius         {@code worldgenFreezeRadius}; {@code <= 0} disables the freeze
     * @param resultIsAir    whether the vanilla {@code updateShape} answered with air
     * @param originalIsAir  whether the block that is being updated is itself air (then there is
     *                       nothing to preserve)
     * @param nearestPlayerDistanceSqr squared distance to the nearest player, or
     *                                 {@link Double#POSITIVE_INFINITY} when nobody is online
     * @return {@code true} when the original state must be kept instead of the air result
     */
    public static boolean keepBlock(boolean freezeEnabled, boolean randomDimension, int radius,
                                    boolean resultIsAir, boolean originalIsAir,
                                    double nearestPlayerDistanceSqr) {
        if (!freezeEnabled || !randomDimension || radius <= 0) {
            return false;
        }
        if (!resultIsAir || originalIsAir) {
            // Only the "the block decided it cannot survive" transition is suppressed. Every other
            // shape answer (stairs, fences, walls, redstone) is vanilla and must stay vanilla.
            return false;
        }
        return farFromPlayers(radius, nearestPlayerDistanceSqr);
    }

    /**
     * Whether a fluid tick must be cancelled.
     *
     * @param freezeEnabled  {@code worldgenUpdateFreeze}
     * @param randomDimension whether the level is an {@code infinity:dim_<id>}
     * @param radius         {@code worldgenFreezeRadius}; {@code <= 0} disables the freeze
     * @param nearestPlayerDistanceSqr squared distance to the nearest player
     */
    public static boolean freezeFluidTick(boolean freezeEnabled, boolean randomDimension, int radius,
                                          double nearestPlayerDistanceSqr) {
        if (!freezeEnabled || !randomDimension || radius <= 0) {
            return false;
        }
        return farFromPlayers(radius, nearestPlayerDistanceSqr);
    }

    /**
     * Whether a fluid tick must be cancelled, exempting natural single enclosed cave springs
     * (and downstream flowing fluid blocks) so generated cave waterfalls still flow.
     */
    public static boolean freezeFluidTick(boolean freezeEnabled, boolean randomDimension, int radius,
                                          double nearestPlayerDistanceSqr,
                                          boolean isSource, boolean caveSingleSource) {
        if (!freezeFluidTick(freezeEnabled, randomDimension, radius, nearestPlayerDistanceSqr)) {
            return false;
        }
        return isSource && !caveSingleSource;
    }

    /** A player inside the radius means "observed": the block/fluid may behave normally. */
    private static boolean farFromPlayers(int radius, double nearestPlayerDistanceSqr) {
        double limit = (double) radius * (double) radius;
        return !(nearestPlayerDistanceSqr <= limit);
    }

    /** Same observation boundary as shape/flow freezing. Used only by random terrain. */
    public static boolean unobserved(ServerLevel level, BlockPos pos) {
        if (!InfinityConfig.worldgenUpdateFreeze() || !RandomDimensions.isRandomDimension(level)) {
            return false;
        }
        int radius = InfinityConfig.worldgenFreezeRadius();
        return radius > 0 && farFromPlayers(radius, GravityFreezeRadius.nearestPlayerDistanceSqr(level, pos));
    }

    // ---------------------------------------------------------------------------------------
    // The in-game entry points
    // ---------------------------------------------------------------------------------------

    /**
     * The {@code updateShape} decision for one block of one level.
     *
     * <p>Only a {@link ServerLevel} has players to measure against; a {@code WorldGenRegion} (a
     * chunk being generated) is already covered by the silent-write policy, so it is left alone.
     *
     * @param level        the level reader the shape update runs on
     * @param pos          the position of the block being updated
     * @param original     the block's current state (what the caller asked about)
     * @param result       what the block's own {@code updateShape} answered
     * @return {@code true} when {@code original} must be kept instead of {@code result}
     */
    public static boolean keepBlock(LevelReader level, BlockPos pos, BlockState original,
                                    BlockState result) {
        if (level == null || pos == null || original == null || result == null
                || !result.isAir() || original.isAir()) {
            return false;
        }
        // Check order matters: this runs from updateShape, i.e. thousands of times during chunk
        // promotion. The cheap decisions (a cached switch, an instanceof, the dimension key) come
        // first; the radius read is last and is memoised (see IntSwitch).
        if (!InfinityConfig.worldgenUpdateFreeze()) {
            return false;
        }
        if (!(level instanceof ServerLevel server)) {
            return false;
        }
        if (!RandomDimensions.isRandomDimension(server)) {
            return false;
        }
        int radius = InfinityConfig.worldgenFreezeRadius();
        if (radius <= 0) {
            return false;
        }
        if (!farFromPlayers(radius, GravityFreezeRadius.nearestPlayerDistanceSqr(server, pos))) {
            return false;
        }
        SHAPE_FROZEN.incrementAndGet();
        return true;
    }

    /** The fluid-tick decision for one fluid block of one level. */
    public static boolean freezeFluid(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return false;
        }
        if (!InfinityConfig.worldgenUpdateFreeze()) {
            return false;
        }
        if (!RandomDimensions.isRandomDimension(level)) {
            return false;
        }
        int radius = InfinityConfig.worldgenFreezeRadius();
        if (radius <= 0) {
            return false;
        }
        FluidState state = level.getFluidState(pos);
        // Flowing water/lava and observed sources always tick. Avoid reading neighbour
        // chunks to classify cave springs on these paths, especially across chunk edges.
        if (state.isEmpty() || !state.isSource()
                || !farFromPlayers(radius, GravityFreezeRadius.nearestPlayerDistanceSqr(level, pos))) {
            return false;
        }
        if (GenerationFluidFilter.isCaveSingleSource(level, pos, state.getType())) {
            return false;
        }
        FLUID_FROZEN.incrementAndGet();
        return true;
    }
}
