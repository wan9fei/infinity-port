package net.jhjack.infinity.server;

import java.util.concurrent.atomic.AtomicInteger;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.ticks.LevelTickAccess;
import net.minecraft.world.ticks.ScheduledTick;

/**
 * Keeps a random dimension's generation-time fluid ticks down to the one case the user asked to
 * preserve: a single, enclosed cave source.
 *
 * <h2>Why silencing writes is not enough</h2>
 *
 * <p>M27 first made generation writes into live chunks behave like proto-chunk writes
 * ({@code WorldGenRegionMixin}). That removed every <i>side effect of a write</i>, but vanilla
 * features also schedule ticks <b>explicitly</b> while generating. The two that matter are
 * {@code SpringFeature} (places a water/lava source and calls
 * {@code level.scheduleTick(origin, fluid, 0)}) and {@code GeodeFeature} (schedules every fluid next
 * to a crack). Lush dimensions additionally merge the vanilla {@code spring_water}/{@code
 * spring_lava} placed features, and the 20w14 palette reproduces index 28's {@code spring} with a
 * random valid-block set - so a random dimension can schedule dozens of springs per chunk area. Each
 * scheduled spring spreads, the spread schedules more ticks, and the water washes every flower pot /
 * torch / sapling it reaches: the measured 3 208-item burst in {@code dim_59} right after level
 * creation came from exactly this path (the drop stack was
 * {@code WaterFluid#beforeDestroyingBlock <- FlowingFluid#spreadTo <- ... <- FluidState#tick},
 * i.e. a scheduled tick, not an {@code onPlace} side effect).
 *
 * <h2>The rule</h2>
 *
 * <p>{@code WorldGenRegion#getFluidTicks()} is wrapped for random dimensions. A scheduled fluid tick
 * is <b>dropped</b> unless it is the single enclosed source described below. Dropping the schedule is
 * not "freezing water": the block is still a normal water/lava block. The first player-caused
 * neighbour update (mining next to it, placing a block, breaking a dam) calls
 * {@code LiquidBlock#neighborChanged} on the live level, which schedules a tick through the ordinary
 * {@code ServerLevel} tick container - outside world generation, therefore not filtered - and the
 * fluid then flows exactly like vanilla. Buckets, waterfalls built by the player and flooding a
 * dug-out valley all keep working.
 *
 * <p>A source is allowed when <b>all</b> of these hold:
 *
 * <ul>
 *   <li>the fluid at the scheduled position is a <b>source</b> of the scheduled type;</li>
 *   <li>it has a <b>solid ceiling</b> directly above it (this is what makes it a cave source; a
 *       surface lake, a water shape's top layer and a spring on open ground all fail here);</li>
 *   <li>it has <b>no same-fluid horizontal neighbour</b> (so it is a single source, not part of an
 *       ocean, lake, aquifer or decorative water solid).</li>
 * </ul>
 *
 * <p>This keeps the classic cave waterfall (a lone source embedded in stone with one open side) and
 * drops every other generation-time schedule. The rule is deliberately cheap: it runs only when
 * generation schedules a fluid tick, i.e. a handful of times per chunk, never per tick.
 *
 * <p>The filter is disabled when {@link InfinityConfig#worldgenSilentFluidTicks()} is false (A/B
 * testing) or when the region is not a random {@code infinity:dim_<id>} dimension (overworld, nether,
 * end, the 43 G dimensions and every {@code /infinity test} dimension are untouched).
 */
public final class GenerationFluidFilter {

    /** Debug switch: {@code -Dinfinity.debug.genFluidTicks=true} logs suppressed schedules. */
    private static final boolean DEBUG =
            Boolean.getBoolean("infinity.debug.genFluidTicks");

    private static final AtomicInteger LOGGED = new AtomicInteger();
    private static final AtomicInteger ALLOWED = new AtomicInteger();

    private GenerationFluidFilter() {}

    /** Whether generation is allowed to schedule this fluid tick at all. */
    public static boolean allows(WorldGenRegion region, ScheduledTick<Fluid> tick) {
        if (tick == null || region == null) {
            return true;
        }
        if (!InfinityConfig.worldgenSilentFluidTicks()) {
            return true;
        }
        if (!RandomDimensions.isRandomDimension(region)) {
            return true;
        }
        if (isCaveSingleSource(region, tick.pos(), tick.type())) {
            if (DEBUG && ALLOWED.incrementAndGet() <= 40) {
                InfinityMod.LOGGER.info("[gen-fluid] allowed cave source {} at {} in {}",
                        tick.type(), tick.pos(), region.getLevel().dimension().identifier());
            }
            return true;
        }
        debugSuppressed(region, tick);
        return false;
    }

    /**
     * The preserved case: one source of {@code type}, under a solid ceiling, with no same-fluid
     * horizontal neighbour.
     */
    public static boolean isCaveSingleSource(WorldGenRegion region, BlockPos pos, Fluid type) {
        return isCaveSingleSource((BlockGetter) region, pos, type);
    }

    /**
     * Checks whether {@code pos} in {@code level} is a single enclosed cave source: a source block of
     * {@code type} under a solid ceiling with no horizontal same-fluid neighbour.
     */
    public static boolean isCaveSingleSource(BlockGetter level, BlockPos pos, Fluid type) {
        if (level == null || pos == null || type == null) {
            return false;
        }
        FluidState state = level.getFluidState(pos);
        if (state.isEmpty() || !state.getType().isSame(type) || !state.isSource()) {
            return false;
        }
        BlockState above = level.getBlockState(pos.above());
        if (!above.isSolid()) {
            return false;
        }
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if (level.getFluidState(pos.relative(direction)).getType().isSame(type)) {
                return false;
            }
        }
        return true;
    }

    private static void debugSuppressed(WorldGenRegion region, ScheduledTick<Fluid> tick) {
        if (!DEBUG || LOGGED.incrementAndGet() > 40) {
            return;
        }
        StackTraceElement[] stack = new Throwable().getStackTrace();
        StringBuilder caller = new StringBuilder();
        for (StackTraceElement frame : stack) {
            String name = frame.getClassName();
            if (name.startsWith("net.jhjack.infinity.server.GenerationFluidFilter")
                    || name.startsWith("java.lang.Throwable")) {
                continue;
            }
            caller.append(name).append('#').append(frame.getMethodName())
                    .append(':').append(frame.getLineNumber()).append(" <- ");
            if (caller.length() > 220) {
                break;
            }
        }
        InfinityMod.LOGGER.info("[gen-fluid] suppressed {} at {} in {} from {}",
                tick.type(), tick.pos(), region.getLevel().dimension().identifier(), caller);
    }

    /**
     * A {@link LevelTickAccess} view that filters generation-time fluid schedules.
     *
     * <p>Only {@link #schedule} is filtered; the query methods forward to the real container so
     * {@code hasScheduledTick} and {@code count} keep reporting the chunk's actual state.
     */
    public static final class Filtered implements LevelTickAccess<Fluid> {

        private final LevelTickAccess<Fluid> delegate;
        private final WorldGenRegion region;

        public Filtered(LevelTickAccess<Fluid> delegate, WorldGenRegion region) {
            this.delegate = delegate;
            this.region = region;
        }

        @Override
        public void schedule(ScheduledTick<Fluid> tick) {
            if (allows(this.region, tick)) {
                this.delegate.schedule(tick);
            }
        }

        @Override
        public boolean hasScheduledTick(BlockPos pos, Fluid type) {
            return this.delegate.hasScheduledTick(pos, type);
        }

        @Override
        public int count() {
            return this.delegate.count();
        }

        @Override
        public boolean willTickThisTick(BlockPos pos, Fluid type) {
            return this.delegate.willTickThisTick(pos, type);
        }
    }
}
