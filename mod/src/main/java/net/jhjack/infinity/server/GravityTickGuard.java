package net.jhjack.infinity.server;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.LevelTickAccess;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.ScheduledTick;

/**
 * Freezes gravity blocks that a random dimension's <b>world generation</b> (or a legacy save) scheduled
 * to fall, so they behave like vanilla's generated floating sand: nothing falls until a player or an
 * entity changes a block nearby and vanilla's own neighbour/shape update schedules a fresh tick.
 *
 * <h2>The vanilla contract this restores</h2>
 *
 * <p>26.3 generates a chunk in a {@code ProtoChunk}; {@code ProtoChunk#setBlockState} only stores the
 * state (light + heightmaps), it never calls {@code onPlace} and never runs a neighbour update.
 * {@code FallingBlock} schedules a tick in exactly two places - {@code onPlace} and
 * {@code updateShape} - so a sand block written by world generation has <b>no tick at all</b> and
 * simply hangs in the air (that is the vanilla desert behaviour: floating sand stays until a player
 * places/breaks a block next to it). A random dimension can put sand/gravel/concrete powder into
 * every ground and filler layer, which turns any surviving generation-time tick into a whole-world
 * avalanche.
 *
 * <h2>What this class does</h2>
 *
 * <p>Three narrow filters, all random-dimension only and all behind
 * {@link InfinityConfig#gravityBlocksFreezeOnWorldgen()}:
 *
 * <ol>
 *   <li><b>Generation scheduling</b> ({@code WorldGenRegionMixin#getBlockTicks} wrapper): a
 *       {@code Fallable} block tick that a feature/structure schedules while generating is dropped,
 *       exactly like the same call into a proto chunk would never surface in a live chunk.</li>
 *   <li><b>Promotion replay</b> ({@code GravityScheduleMixin} on {@code LevelTicks#schedule}): the
 *       shape replay of {@code LevelChunk#postProcessGeneration} runs on the live level; under
 *       {@link PostProcessGuard} any gravity block tick it produces is dropped (the existing
 *       {@code LevelChunkPostProcessMixin} redirect already skips the replay, this is the
 *       redirect-independent backstop that also covers C2ME/other mods rewriting that call).</li>
 *   <li><b>Ticks a chunk brings with it</b> ({@code LevelChunkLoadedGravityTicksMixin}): the pending
 *       tick list of a chunk that starts ticking contains generation-scheduled ticks and the
 *       {@code block_ticks} persisted in a legacy save. Those are dropped before they fire. This is
 *       the one that protects an <b>already generated</b> sand dimension from the M36.7 incident
 *       (60,075 block ticks firing at once when the player arrives).</li>
 * </ol>
 *
 * <p>Player edits rely on vanilla shape updates. {@link GravityWake} limits secondary
 * updates from falling entities, so a collapsing column does not wake other columns.
 *
 * <h2>Relationship to {@link FallingBlockGuard}</h2>
 *
 * <p>The M36.7 per-tick budget is kept as the last-resort backstop (an unknown third-party tick
 * source, or a genuinely natural cascade after a player edit, can still be capped). Freezing happens
 * at schedule time, i.e. <b>before</b> a falling entity exists, so it is strictly cheaper and it is
 * the root fix; the budget only limits damage when something still slips through.
 *
 * <h2>Cost</h2>
 *
 * <p>One {@code instanceof Fallable} test per block/fluid tick schedule (the filters run in
 * {@code LevelTicks#schedule}, so a fluid tick pays the same test and returns; no allocation, no
 * map). Player interactions never scan a cube of blocks.
 */
public final class GravityTickGuard {

    /** {@code -Dinfinity.debug.gravityTicks=true} logs the first frozen events with positions. */
    private static final boolean DEBUG = Boolean.getBoolean("infinity.debug.gravityTicks");

    private static final int MAX_DEBUG_LINES = 200;
    private static final int SUMMARY_EVERY = DEBUG ? 1_000 : 100_000;

    /** The schedule origin of a dropped tick, for the evidence log. */
    public enum Source {
        /** {@code WorldGenRegion#getBlockTicks}: a feature/structure scheduled it during generation. */
        GENERATION("generation"),
        /** Shape replay inside {@code LevelChunk#postProcessGeneration} (chunk promotion). */
        POSTPROCESS("postprocess"),
        /** A tick the chunk carried in from generation or from a legacy save (pending tick list). */
        LOADED("loaded");

        private final String label;

        Source(String label) {
            this.label = label;
        }

        /** Label used in the summary log. */
        public String label() {
            return this.label;
        }
    }

    private static final AtomicLong DROPPED_TOTAL = new AtomicLong();
    private static final Map<String, AtomicLong> DROPPED_BY_SOURCE = new ConcurrentHashMap<>();
    private static final AtomicInteger DEBUG_LOGGED = new AtomicInteger();

    private GravityTickGuard() {}

    // ---------------------------------------------------------------------------------------
    // Pure decisions (unit-tested without a Minecraft world)
    // ---------------------------------------------------------------------------------------

    /** The master decision: freezing applies only when enabled and only in a random dimension. */
    public static boolean shouldFreeze(boolean freezeEnabled, boolean randomDimension) {
        return freezeEnabled && randomDimension;
    }

    /**
     * Whether a scheduled tick for {@code scheduledType} must be dropped.
     *
     * <p>{@code scheduledType} is a {@code Block} for block ticks and a {@code Fluid} for fluid ticks;
     * only the {@link Fallable} gravity blocks (sand/gravel/concrete powder/suspicious sand and
     * gravel/dripstone stalactites/scaffolding) are frozen. Fluid ticks are never dropped here - the
     * existing {@code worldgenSilentFluidTicks} policy owns fluids.
     */
    public static boolean shouldDropFallable(boolean freezeEnabled, boolean randomDimension,
                                              Object scheduledType) {
        return shouldFreeze(freezeEnabled, randomDimension)
                && scheduledType instanceof Fallable;
    }

    static boolean isEmptyLakeTick(boolean randomDimension, Block type) {
        return randomDimension && type == Blocks.CAVE_AIR;
    }

    // ---------------------------------------------------------------------------------------
    // Runtime filters (called from mixins)
    // ---------------------------------------------------------------------------------------

    /**
     * Filters gravity, empty lake and redundant vanilla leaf ticks scheduled through a
     * {@code WorldGenRegion}.
     *
     * @return {@code true} when the tick may be scheduled, {@code false} when it must be dropped
     */
    public static boolean allowsGenerationSchedule(WorldGenRegion region, ScheduledTick<Block> tick) {
        if (tick == null || region == null) {
            return true;
        }
        // LakeFeature schedules every carved air position. AirBlock has no tick implementation.
        // Keep the write, the fluid tick and markAboveForPostProcessing, only omit its empty callback.
        boolean random = RandomDimensions.isRandomDimension(region);
        if (isEmptyLakeTick(random, tick.type())) {
            return false;
        }
        if (random && InfinityConfig.worldgenUpdateFreeze() && InfinityConfig.worldgenFreezeRadius() > 0
                && GeneratedLeafDistance.alreadyCurrent(region, tick.pos(), tick.type())) {
            return false;
        }
        if (!shouldDropFallable(InfinityConfig.gravityBlocksFreezeOnWorldgen(), random, tick.type())) {
            return true;
        }
        recorded(Source.GENERATION, 1, region.getLevel(), tick.pos());
        return false;
    }

    /**
     * Filters a gravity-block tick produced by {@code LevelChunk#postProcessGeneration}'s live-level
     * shape replay (or by any other caller while {@link PostProcessGuard} is active on this level).
     *
     * @return {@code true} when the tick may be scheduled, {@code false} when it must be dropped
     */
    public static boolean allowsPostProcessSchedule(ServerLevel level, Object scheduledType,
                                                    BlockPos pos) {
        if (level == null) {
            return true;
        }
        if (!shouldDropFallable(InfinityConfig.gravityBlocksFreezeOnWorldgen(),
                RandomDimensions.isRandomDimension(level), scheduledType)) {
            return true;
        }
        recorded(Source.POSTPROCESS, 1, level, pos);
        return false;
    }

    /**
     * Keep data supplied by other schedulers intact. For a vanilla block queue containing only
     * pending entries, rebuild through its constructor so Lithium or vanilla indexes just the
     * remaining ticks. A later player edit can now wake the same sand position again.
     */
    public static LevelChunkTicks<Block> filterLoadedTicks(ServerLevel level, LevelChunkTicks<Block> original) {
        if (!(original instanceof GravityTickContainer access) || original.getClass() != LevelChunkTicks.class
                || !InfinityConfig.gravityBlocksFreezeOnWorldgen()) return original;
        var pending = access.infinity$pendingTicks();
        if (pending == null || pending.isEmpty() || !RandomDimensions.isRandomDimension(level)
                || original.peek() != null) return original;
        for (var tick : pending) {
            if (tick.type() instanceof Fallable) {
                var filtered = GravityTickContainer.filter(pending);
                recorded(Source.LOADED, filtered.dropped(), level, null);
                return rebuiltBlockTicks(filtered);
            }
        }
        return original;
    }

    @SuppressWarnings("unchecked") // source is the first constructor argument of type LevelChunkTicks<Block>
    static LevelChunkTicks<Block> rebuiltBlockTicks(GravityTickContainer.Filtered filtered) {
        return new LevelChunkTicks<>((java.util.List<SavedTick<Block>>) (java.util.List<?>) filtered.kept());
    }

    // ---------------------------------------------------------------------------------------
    // Evidence / diagnostics
    // ---------------------------------------------------------------------------------------

    /** Total gravity-block schedules dropped since the last {@link #clear()}. */
    public static long droppedTotal() {
        return DROPPED_TOTAL.get();
    }

    /** One-line source breakdown for the watchdog/evidence log. */
    public static String summary() {
        StringBuilder line = new StringBuilder("[gravity] dropped=").append(DROPPED_TOTAL.get());
        for (Source source : Source.values()) {
            line.append(' ').append(source.label()).append('=').append(droppedBy(source));
        }
        return line.toString();
    }

    /** How many ticks of one source were dropped. */
    public static long droppedBy(Source source) {
        AtomicLong counter = DROPPED_BY_SOURCE.get(source.label());
        return counter == null ? 0L : counter.get();
    }

    /** Drops the counters (server stop / unit tests). */
    public static void clear() {
        DROPPED_TOTAL.set(0L);
        DROPPED_BY_SOURCE.clear();
        DEBUG_LOGGED.set(0);
    }

    private static void recorded(Source source, int count, Level level, BlockPos pos) {
        DROPPED_BY_SOURCE.computeIfAbsent(source.label(), key -> new AtomicLong())
                .addAndGet(count);
        long total = DROPPED_TOTAL.addAndGet(count);
        if (DEBUG && DEBUG_LOGGED.getAndIncrement() < MAX_DEBUG_LINES) {
            InfinityMod.LOGGER.info("[gravity] froze {} {} tick(s){} in {}", count, source.label(),
                    pos == null ? "" : " at " + pos, level == null ? "?" : level.dimension().identifier());
        }
        if (total > 0 && total % SUMMARY_EVERY == 0) {
            InfinityMod.LOGGER.info("{}", summary());
        }
    }

    /**
     * A {@link LevelTickAccess} view of a {@code WorldGenRegion}'s block ticks that drops gravity-block
     * ticks during generation.
     *
     * <p>The wrapper is the direct analogue of {@code GenerationFluidFilter.Filtered}: only
     * {@link #schedule} is filtered, every query forwards to the real container so
     * {@code hasScheduledTick} / {@code count} keep reporting the chunk's state.
     */
    public static final class GenerationFilter implements LevelTickAccess<Block> {

        private final LevelTickAccess<Block> delegate;
        private final WorldGenRegion region;

        public GenerationFilter(LevelTickAccess<Block> delegate, WorldGenRegion region) {
            this.delegate = delegate;
            this.region = region;
        }

        @Override
        public void schedule(ScheduledTick<Block> tick) {
            if (allowsGenerationSchedule(this.region, tick)) {
                this.delegate.schedule(tick);
            }
        }

        @Override
        public boolean hasScheduledTick(BlockPos pos, Block type) {
            return this.delegate.hasScheduledTick(pos, type);
        }

        @Override
        public int count() {
            return this.delegate.count();
        }

        @Override
        public boolean willTickThisTick(BlockPos pos, Block type) {
            return this.delegate.willTickThisTick(pos, type);
        }
    }
}
