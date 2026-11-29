package net.jhjack.infinity.world;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimensionIds;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.server.PerformanceGuardMath;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.jhjack.infinity.worldgen.RandomFeatureFactory;
import net.jhjack.infinity.worldgen.random.DecoratorPalette;
import net.jhjack.infinity.worldgen.shape.ShapeCost;
import net.jhjack.infinity.worldgen.shape.ShapeFeature;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import org.jspecify.annotations.Nullable;

/**
 * The performance instrumentation of the port: how long a level build takes, how long one chunk's
 * decoration takes, and how expensive the generated features of a dimension are expected to be.
 *
 * <h2>Why this class exists</h2>
 * The user's report was "a new dimension takes seconds to build, then the server drops to 1 TPS",
 * followed by {@code Can't keep up! Running 49104ms} and a quarantined dimension. The three costs that
 * can produce that are (a) the level build itself (registries, generator, {@code SpawnFinder} forcing
 * chunk {@code [0,0]}), (b) one chunk's {@code applyBiomeDecoration} and (c) a single feature being
 * absurdly expensive — in practice 20w14's {@code ShapeFeature}, which can write 24k blocks per
 * placement and is repeated up to 49× by the decorator. This class measures all three and prints a
 * per-dimension cost estimate so the log names the guilty content instead of just "it lagged".
 *
 * <h2>The two log levels</h2>
 * <ul>
 *   <li><b>always</b>: one {@code [perf] built …} INFO line per level build, a throttled WARN for a chunk
 *       above {@code slowChunkLogMs} (default 250 ms; at most one line per dimension per 5 s, with the
 *       suppressed count), one WARN per clipped shape (from {@link ShapeFeature}), and a WARN for a
 *       build above 10 s with its stage boundaries;</li>
 *   <li><b>with {@code -Dinfinity.debug.perf=true}</b>: the same lines even when below their
 *       thresholds, plus the top-cost features of every dimension and one INFO line per chunk.</li>
 * </ul>
 *
 * <p>Nothing here reads a config file per chunk: {@link #debug()}, {@link #slowChunkLogMs()} and
 * {@link #estimateEnabled()} resolve once, in the static initialiser, with a fallback to the
 * documented defaults so a unit-test JVM (no Fabric loader) can load the class.
 *
 * <h2>Threads</h2>
 * 26.3 decorates chunks on the {@code Worker-Main-*} pool (the {@code [shape]} lines of the reference
 * log prove it), so the per-chunk timer is a {@link ThreadLocal} stack and every cache here is a
 * {@link ConcurrentHashMap}. The build calls happen on the server thread.
 */
public final class PerformanceLog {

    /** {@code -Dinfinity.debug.perf=true}: verbose diagnostics even below the thresholds. */
    public static final String DEBUG_PROPERTY = InfinityConfig.PERF_DEBUG_PROPERTY;

    /** Fallback of {@code slowChunkLogMs} when the config cannot be read. */
    public static final int DEFAULT_SLOW_CHUNK_MS = ShapeCost.DEFAULT_SLOW_CHUNK_MS;

    /**
     * How many ticks after a level was built the performance guard must ignore it.
     *
     * <p>The canonical value lives in {@link PerformanceGuardMath#IGNORE_BUILD_TICKS} (it is the
     * guard's rule) and is equal to {@code PerformanceGuard.WINDOW_TICKS}: after this many ticks the
     * build spike has aged out of the guard's rolling window, so a dimension is never quarantined for
     * its own construction cost.
     */
    public static final int IGNORE_BUILD_TICKS = PerformanceGuardMath.IGNORE_BUILD_TICKS;

    /** A build slower than this is logged at WARN with its stage boundaries. */
    public static final long SLOW_BUILD_WARN_MS = 10_000L;

    /** Upper bound of the per-biome cost cache (one entry per 1.16 biome id seen). */
    private static final int MAX_CACHED_BIOMES = 4096;

    /** Minimum spacing between two slow-chunk WARN lines of the same dimension. */
    private static final long SLOW_CHUNK_WARN_INTERVAL_NANOS = 5_000_000_000L;

    private static final long NANOS_PER_MILLI = 1_000_000L;

    private static final boolean DEBUG = resolveDebug();
    private static final int SLOW_CHUNK_MS = resolveSlowChunkMs();
    private static final boolean ESTIMATE = resolveEstimate();

    /** Monotonic counter of level builds; the guard drops the tick in which it changes. */
    private static final AtomicInteger BUILDS = new AtomicInteger();
    /** {@code id -> MinecraftServer#getTickCount()} of the last build of that level. */
    private static final Map<Integer, Long> BUILT_AT_TICK = new ConcurrentHashMap<>();
    /** Per old-biome-id cost, computed once (the feature plan is cached by the factory already). */
    private static final Map<Integer, BiomeCost> BIOME_COSTS = new ConcurrentHashMap<>();
    /** Per-dimension throttle of the slow-chunk WARN (a pathological dimension logs per chunk). */
    private static final Map<Integer, SlowChunkThrottle> SLOW_CHUNKS = new ConcurrentHashMap<>();
    /** Per-dimension throttle of the debug INFO chunk line: at most one per second, so a verbose run cannot flood the log. */
    private static final Map<Integer, SlowChunkThrottle> DEBUG_CHUNKS = new ConcurrentHashMap<>();
    private static final long DEBUG_CHUNK_INTERVAL_NANOS = 1_000_000_000L;
    /** Start times of the decoration calls in flight on this thread. */
    private static final ThreadLocal<ArrayDeque<Long>> DECORATION =
            ThreadLocal.withInitial(ArrayDeque::new);

    static {
        try {
            if (DEBUG) {
                InfinityMod.LOGGER.info("[perf] verbose diagnostics ON (-D{}=true): every chunk "
                                + "decoration, every build stage and the top-cost features are logged",
                        DEBUG_PROPERTY);
            } else {
                InfinityMod.LOGGER.info("[perf] diagnostics: slow-chunk WARN above {} ms, feature "
                        + "estimate {}; add -D{}=true to the JVM arguments for full timings",
                        SLOW_CHUNK_MS, ESTIMATE ? "on" : "off", DEBUG_PROPERTY);
            }
        } catch (Throwable ignored) {
            // A unit-test JVM has no logger backend; the diagnostics must never make it fail.
        }
    }

    private PerformanceLog() {}

    // ---------------------------------------------------------------------------------------
    // Resolved switches
    // ---------------------------------------------------------------------------------------

    /** Whether {@code -Dinfinity.debug.perf=true} is set (verbose diagnostics). */
    public static boolean debug() {
        return DEBUG;
    }

    /** A chunk whose decoration exceeds this many milliseconds is logged at WARN. */
    public static int slowChunkLogMs() {
        return SLOW_CHUNK_MS;
    }

    /** Whether the per-dimension cost estimate is logged on level build. */
    public static boolean estimateEnabled() {
        return ESTIMATE;
    }

    private static boolean resolveDebug() {
        try {
            return InfinityConfig.perfDebug();
        } catch (Throwable t) {
            return false;
        }
    }

    private static int resolveSlowChunkMs() {
        try {
            return InfinityConfig.slowChunkLogMs();
        } catch (Throwable t) {
            return DEFAULT_SLOW_CHUNK_MS;
        }
    }

    private static boolean resolveEstimate() {
        try {
            return InfinityConfig.featureEstimateLog();
        } catch (Throwable t) {
            return true;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Build events (DimensionManager -> here -> PerformanceGuard)
    // ---------------------------------------------------------------------------------------

    /** How many levels were built in this server session (the guard watches the delta per tick). */
    public static int buildCount() {
        return BUILDS.get();
    }

    /**
     * The server tick at which {@code id} was built, or {@code null} when this session did not build it
     * (the guard then treats the level as old rather than as a fresh build).
     */
    public static @Nullable Long builtAtTick(int id) {
        return BUILT_AT_TICK.get(id);
    }

    /**
     * Records and logs one finished level build.
     *
     * <p>Called from {@code DimensionManager#build} / {@code #buildSpecial} only, with the two stage
     * boundaries that can be measured there:
     *
     * <pre>
     * started ───────────────── levelAt ──────────── spawnAt
     *   registries, biomes, generator, ServerLevel   SpawnFinder (forces chunk [0,0])
     * </pre>
     *
     * @param id         the 20w14 dimension id
     * @param tick       {@code MinecraftServer#getTickCount()} at completion
     * @param startedAt  {@link System#nanoTime()} when the build began
     * @param levelAt    {@link System#nanoTime()} right after the {@code ServerLevel} was created
     * @param spawnAt    {@link System#nanoTime()} right after the arrival point was resolved
     * @param biomeCount number of biomes of the dimension's plan
     * @param spec       the dimension spec, or {@code null} for a special (G-series) dimension, which
     *                   does not use the 32 random features
     */
    public static void levelBuilt(int id, long tick, long startedAt, long levelAt, long spawnAt,
                                  int biomeCount, @Nullable DimensionSpec spec) {
        BUILDS.incrementAndGet();
        BUILT_AT_TICK.put(id, tick);
        long finishedAt = System.nanoTime();
        long totalMs = (finishedAt - startedAt) / NANOS_PER_MILLI;
        long setupMs = (levelAt - startedAt) / NANOS_PER_MILLI;
        long spawnMs = (spawnAt - levelAt) / NANOS_PER_MILLI;
        String name = DimensionManager.dimensionName(id);

        InfinityMod.LOGGER.info("[perf] built {} in {} ms (features={}/biome, biomes={}, setup={} ms, "
                        + "spawn/chunk[0,0]={} ms)",
                name, totalMs, RandomFeatureFactory.FEATURE_COUNT, biomeCount, setupMs, spawnMs);

        // The estimate is only computed when it is going to be printed: it walks the (cached) 32-draw
        // plan of every biome of the dimension, which is cheap but not free.
        CostEstimate estimate = spec != null && (ESTIMATE || DEBUG) ? estimate(spec) : null;
        if (estimate != null) {
            if (estimate.shapeDraws() == 0) {
                InfinityMod.LOGGER.info("[perf] {} estimate: no shape features", name);
            } else {
                InfinityMod.LOGGER.info("[perf] {} estimate: {}", name, estimate.describe());
            }
        }
        if (totalMs >= SLOW_BUILD_WARN_MS || DEBUG) {
            InfinityMod.LOGGER.warn("[perf] SLOW level build {}: total={} ms (setup={} ms, "
                            + "SpawnFinder={} ms){}",
                    name, totalMs, setupMs, spawnMs, totalMs >= SLOW_BUILD_WARN_MS
                            ? " — one build above " + SLOW_BUILD_WARN_MS + " ms stalls that tick; the "
                                    + "guard ignores the dimension for its first "
                                    + IGNORE_BUILD_TICKS + " ticks"
                            : " (debug)");
        }
        if (estimate != null && DEBUG) {
            InfinityMod.LOGGER.info("[perf] {} top cost: {}", name, estimate.topDetail());
        }
    }

    // ---------------------------------------------------------------------------------------
    // Feature cost estimate
    // ---------------------------------------------------------------------------------------

    /**
     * The 32 random features of one dimension, priced per chunk.
     *
     * <p>Both the capped and the raw ("what 20w14 would have done") numbers are reported, so the log
     * shows what {@code shapeMaxCount} is worth on this dimension.
     *
     * @param biomes               how many biomes the dimension has
     * @param shapeDraws           how many of the 32 draws of the worst biome contain a shape
     * @param countPerChunk        the summed decorator count of those draws, after {@code shapeMaxCount}
     * @param rawCountPerChunk     the same sum before the cap (equal when the cap is off)
     * @param maxBlocksPerChunk    upper bound of block writes per chunk in that biome
     * @param rawMaxBlocksPerChunk the same bound before the cap
     * @param worstBiomeId         the 1.16 id of that biome
     * @param top                  the individual cost entries, most expensive first
     */
    public record CostEstimate(int biomes, int shapeDraws, int countPerChunk, int rawCountPerChunk,
                               long maxBlocksPerChunk, long rawMaxBlocksPerChunk, int worstBiomeId,
                               List<String> top) {

        /** One-line form, for callers that log the estimate themselves. */
        public String describe() {
            if (this.shapeDraws == 0) {
                return "no shape features";
            }
            return "shapes=" + this.shapeDraws
                    + " count=" + this.rawCountPerChunk + "->" + this.countPerChunk
                    + " blocks/chunk=" + this.rawMaxBlocksPerChunk + "->" + this.maxBlocksPerChunk
                    + " worst=_generated:" + this.worstBiomeId;
        }

        /** The per-draw breakdown, for the debug switch. */
        public String topDetail() {
            return this.top.isEmpty() ? "none" : String.join("; ", this.top);
        }
    }

    /**
     * The cost of one 1.16 biome id: all 32 draws of {@link RandomFeatureFactory#plan(int)} priced.
     *
     * <p>{@code blocks} is an <b>upper bound</b>: a selector that can place two different shapes is
     * priced as if both were placed. That is the honest number for "worst chunk of this biome", which
     * is what the user needs, and it never under-reports.
     *
     * @param countPerChunk    shape placements per chunk after {@code shapeMaxCount}
     * @param blocks           block writes per chunk after both caps
     * @param rawCountPerChunk shape placements per chunk before {@code shapeMaxCount}
     * @param rawBlocks        block writes per chunk with the original 20w14 counts
     */
    public record BiomeCost(int oldId, int shapeDraws, int countPerChunk, long blocks,
                            int rawCountPerChunk, long rawBlocks, List<String> top) {}

    /** The (cached) cost of one 1.16 biome id. */
    public static BiomeCost biomeCost(int oldId) {
        BiomeCost cached = BIOME_COSTS.get(oldId);
        if (cached != null) {
            return cached;
        }
        BiomeCost computed = computeBiomeCost(oldId);
        if (BIOME_COSTS.size() < MAX_CACHED_BIOMES) {
            BIOME_COSTS.put(oldId, computed);
        }
        return computed;
    }

    private static BiomeCost computeBiomeCost(int oldId) {
        List<RandomFeatureFactory.Prepared> plan = RandomFeatureFactory.plan(oldId);
        int shapeDraws = 0;
        int countPerChunk = 0;
        int rawCountPerChunk = 0;
        long blocks = 0L;
        long rawBlocks = 0L;
        List<TopCost> entries = new ArrayList<>(2);
        for (RandomFeatureFactory.Prepared prepared : plan) {
            Feature root = prepared.feature().feature().value();
            List<ShapeFeature> shapes = ShapeFeature.collect(root);
            if (shapes.isEmpty()) {
                continue;
            }
            int placements = placementsPerChunk(prepared.feature().placement());
            int rawPlacements = rawPlacementsPerChunk(prepared.feature().placement());
            long perPlacement = 0L;
            StringBuilder name = new StringBuilder("shape(");
            for (int i = 0; i < shapes.size(); i++) {
                ShapeFeature shape = shapes.get(i);
                if (i > 0) {
                    name.append('+');
                }
                name.append(shape.metric().id()).append(" r=").append(format(shape.radiusMax()));
                perPlacement += ShapeCost.worstCaseBlocks(shape);
            }
            name.append(')');
            long cost = perPlacement * placements;
            shapeDraws++;
            countPerChunk += placements;
            rawCountPerChunk += rawPlacements;
            blocks += cost;
            rawBlocks += perPlacement * rawPlacements;
            entries.add(new TopCost(prepared.featureIndex(), name.toString(), placements,
                    rawPlacements, cost));
        }
        entries.sort(Comparator.comparingLong(TopCost::blocks).reversed());
        List<String> top = new ArrayList<>(entries.size());
        for (TopCost entry : entries) {
            top.add(entry.describe());
        }
        return new BiomeCost(oldId, shapeDraws, countPerChunk, blocks, rawCountPerChunk, rawBlocks,
                List.copyOf(top));
    }

    /**
     * How many times a decorator can place its feature in one chunk: the {@code CountPlacement} bound,
     * or 1 when the pipeline has none ({@code nope}, rarity filters, …).
     */
    private static int placementsPerChunk(List<PlacementModifier> placement) {
        int placements = 1;
        for (PlacementModifier modifier : placement) {
            if (modifier instanceof CountPlacement count) {
                placements = Math.max(placements, count.count().maxInclusive());
            }
        }
        return placements;
    }

    /**
     * The same count before {@code shapeMaxCount}: a clamped provider still knows its delegate, so the
     * original 20w14 maximum is recoverable without re-running the draw.
     */
    private static int rawPlacementsPerChunk(List<PlacementModifier> placement) {
        int placements = 1;
        for (PlacementModifier modifier : placement) {
            if (modifier instanceof CountPlacement count) {
                int max = count.count() instanceof DecoratorPalette.ClampedIntProvider clamped
                        ? clamped.delegate().maxInclusive()
                        : count.count().maxInclusive();
                placements = Math.max(placements, max);
            }
        }
        return placements;
    }

    private record TopCost(int featureIndex, String name, int placements, int rawPlacements,
                           long blocks) {
        private String describe() {
            String count = this.rawPlacements == this.placements
                    ? "x" + this.placements
                    : "x" + this.rawPlacements + "->" + this.placements;
            return "#" + this.featureIndex + " " + this.name + " " + count + " ≈" + this.blocks
                    + " blocks";
        }
    }

    /**
     * Prices one dimension: every biome of its plan is priced and the most expensive one wins, because a
     * chunk is decorated with exactly one biome's feature list.
     */
    public static CostEstimate estimate(DimensionSpec spec) {
        DimensionManager.BiomePlan plan = DimensionManager.biomePlan(spec);
        BiomeCost worst = null;
        for (int oldId : plan.oldIds()) {
            BiomeCost cost = biomeCost(oldId);
            if (worst == null || cost.rawBlocks() > worst.rawBlocks()) {
                worst = cost;
            }
        }
        if (worst == null) {
            return new CostEstimate(plan.keys().size(), 0, 0, 0, 0L, 0L, 0, List.of());
        }
        return new CostEstimate(plan.keys().size(), worst.shapeDraws(), worst.countPerChunk(),
                worst.rawCountPerChunk(), worst.blocks(), worst.rawBlocks(), worst.oldId(), worst.top());
    }

    // ---------------------------------------------------------------------------------------
    // Chunk decoration timing (ChunkGeneratorTimingMixin)
    // ---------------------------------------------------------------------------------------

    /** Starts the per-chunk decoration timer on this thread. */
    public static void decorationStarted() {
        if (!DEBUG && SLOW_CHUNK_MS <= 0) {
            return;
        }
        ArrayDeque<Long> stack = DECORATION.get();
        if (stack.size() > 8) {
            // A previous decoration returned abnormally; do not let the stale frames pile up.
            stack.clear();
        }
        stack.push(System.nanoTime());
    }

    /**
     * Stops the timer and logs the chunk when it was slow (WARN) or when the debug switch is on (INFO).
     *
     * <p>Only {@code infinity:dim_<id>} levels are reported: the overworld's or the nether's decoration
     * is vanilla's business, and logging it would drown the signal.
     *
     * <p>A pathological dimension would otherwise print one WARN per chunk (hundreds per second), so the
     * slow-chunk WARN is throttled to one line per dimension per
     * {@link #SLOW_CHUNK_WARN_INTERVAL_NANOS} and reports how many were suppressed. The debug line is
     * not throttled: turning the switch on is an explicit request for every chunk.
     */
    public static void decorationFinished(WorldGenLevel level, ChunkAccess chunk) {
        if (!DEBUG && SLOW_CHUNK_MS <= 0) {
            return;
        }
        ArrayDeque<Long> stack = DECORATION.get();
        Long startedAt = stack.poll();
        if (startedAt == null) {
            return;
        }
        long millis = (System.nanoTime() - startedAt) / NANOS_PER_MILLI;
        Identifier dimension = dimensionOf(level);
        if (dimension == null) {
            return;
        }
        Integer id = DimensionIds.parse(dimension.getNamespace(), dimension.getPath());
        if (id == null) {
            return;
        }
        ChunkPos pos = chunk.getPos();
        if (millis >= SLOW_CHUNK_MS) {
            SlowChunkThrottle throttle = SLOW_CHUNKS.computeIfAbsent(id, key -> new SlowChunkThrottle());
            int suppressed = throttle.recordAndReset(SLOW_CHUNK_WARN_INTERVAL_NANOS);
            if (suppressed >= 0) {
                String detail = describeChunk(level, chunk);
                if (suppressed > 0) {
                    InfinityMod.LOGGER.warn("[perf] slow chunk {} in {} took {} ms{} (+{} slow chunk(s) "
                                    + "in this dimension not logged in the last {} s)",
                            pos, dimension, millis, detail, suppressed,
                            SLOW_CHUNK_WARN_INTERVAL_NANOS / 1_000_000_000L);
                } else {
                    InfinityMod.LOGGER.warn("[perf] slow chunk {} in {} took {} ms{}", pos, dimension,
                            millis, detail);
                }
            }
        } else if (DEBUG) {
            SlowChunkThrottle throttle = DEBUG_CHUNKS.computeIfAbsent(id, key -> new SlowChunkThrottle());
            int suppressed = throttle.recordAndReset(DEBUG_CHUNK_INTERVAL_NANOS);
            if (suppressed >= 0) {
                InfinityMod.LOGGER.info("[perf] chunk {} in {} took {} ms (threshold {} ms, {} more in 1 s){}",
                        pos, dimension, millis, SLOW_CHUNK_MS, suppressed, describeChunk(level, chunk));
            }
        }
    }

    /**
     * A per-dimension throttle for chunk log lines.
     *
     * <p>{@link #recordAndReset(long)} returns the number of suppressed chunks (or {@code -1} when
     * the previous line is too recent) and always counts the chunk it was called for.
     */
    private static final class SlowChunkThrottle {
        private long lastWarnNanos;
        private int suppressed;

        private synchronized int recordAndReset(long intervalNanos) {
            long now = System.nanoTime();
            this.suppressed++;
            if (this.lastWarnNanos != 0L && now - this.lastWarnNanos < intervalNanos) {
                return -1;
            }
            int reported = this.suppressed - 1;
            this.suppressed = 0;
            this.lastWarnNanos = now;
            return reported;
        }
    }

    /**
     * {@code ", biome=… top=…"} for a chunk, or {@code ""} when the biome cannot be read.
     *
     * <p>The biome is what selects the feature list, so naming it turns "this chunk was slow" into
     * "this biome's shape feature was slow". Only called for a slow or debug-logged chunk.
     */
    private static String describeChunk(WorldGenLevel level, ChunkAccess chunk) {
        try {
            BlockPos probe = chunk.getPos().getMiddleBlockPosition(level.getMinY() + 8);
            Holder<Biome> holder = level.getBiome(probe);
            ResourceKey<Biome> key = holder.unwrapKey().orElse(null);
            int oldId = RandomBiomeRegistry.oldIdOf(key);
            if (oldId == RandomBiomeRegistry.UNKNOWN_OLD_ID) {
                return ", biome=" + (key == null ? "?" : key.identifier());
            }
            BiomeCost cost = biomeCost(oldId);
            if (cost.shapeDraws() == 0) {
                return ", biome=" + key.identifier() + ", no shape features";
            }
            return ", biome=" + key.identifier() + ", shapes=" + cost.shapeDraws()
                    + " count=" + cost.countPerChunk() + ", top=" + cost.top().get(0);
        } catch (Throwable t) {
            return "";
        }
    }

    private static @Nullable Identifier dimensionOf(WorldGenLevel level) {
        try {
            ServerLevel serverLevel = level.getLevel();
            return serverLevel == null ? null : serverLevel.dimension().identifier();
        } catch (Throwable t) {
            return null;
        }
    }

    private static String format(float value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
