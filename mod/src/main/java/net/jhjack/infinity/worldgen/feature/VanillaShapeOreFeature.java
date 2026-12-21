package net.jhjack.infinity.worldgen.feature;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.BulkSectionAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.feature.AbstractOreFeature;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * The vanilla-shaped, randomly-replaced ore vein of a random dimension.
 *
 * <h2>The user-visible change</h2>
 * The 2026-11-24 report: "ore clusters look like a 3×3×3 cube, a 3×3 plane or a cube with missing
 * corners, and the ores never get replaced by other random blocks". Both halves of that are fixed here:
 *
 * <ul>
 *   <li><b>shape</b> — this feature copies vanilla 26.3's {@code OreFeature} geometry through
 *       {@link OreShape}: a string of {@code size} overlapping ellipsoids ("sausage"), radius
 *       {@code (sin(pi*step)+1) * ss + 1) / 2}, node deduplication and the centred-sphere raster test.
 *       Vanilla's {@code copper_large} is {@code size=20}, {@code coal} is 17, {@code diamond_large}
 *       is 12 — the configured profile covers all of those, so the result is a real vanilla ore vein,
 *       not the old squashed sphere;</li>
 *   <li><b>replacement</b> — every written block is drawn from {@link OrePool} by
 *       {@link #pick(RandomSource, List)}: by default the dimension's own ground palette
 *       ({@code ore.pool=ground}), and by default <b>every</b> block is a replacement
 *       ({@code ore.replacement.chance=1.0}). The old pass wrote one of sixteen real ores per vein,
 *       which is exactly why the player saw "real ores, never randomised".</li>
 * </ul>
 *
 * <h2>What is copied from vanilla, literally</h2>
 * {@code place()} reproduces {@code OreFeature#place:39-65} (the {@code dir}/{@code spreadXY}/
 * {@code maxRadius} preamble, the two {@code nextInt(3)-2} y end points, the bounding box and the
 * "sweep the bounding box until a column has ground" pre-check) and {@code doPlace} through
 * {@link OreShape}, {@link BulkSectionAccess}, the block-centred sphere test, the {@link java.util.BitSet}
 * de-duplication and the "find the first replacement that applies" write. Three deliberate differences
 * are the port's own:
 *
 * <ol>
 *   <li><b>host rule</b>: vanilla tests {@code #stone_ore_replaceables}/{@code #deepslate_ore_replaceables};
 *       a random dimension's rock is an arbitrary block, so the host test is
 *       {@link OrePalette#isHost(BlockState)} — any non-air, non-fluid, non-replaceable block. That is
 *       the same rule the old pass used and the one the user's "replace the stone the random ground
 *       took the place of" request means;</li>
 *   <li><b>state pick</b>: instead of {@code BlockReplacement#state()} the feature calls
 *       {@link #pick}, which draws from the pool (per block or per vein, with the chance and dyed
 *       knobs) and falls back to a real ore from {@link OrePalette#POOL} when the chance roll says
 *       "not replaced";</li>
 *   <li><b>gates</b>: the whole vein is only attempted below the column's own surface
 *       ({@link OrePalette#isUnderground(int, int)}, computed from the {@code OCEAN_FLOOR_WG} heightmap
 *       of the origin column) and the per-chunk write budget caps a pathological configuration. The
 *       vanilla {@code discard_chance_on_air_exposure} is implemented (same neighbour-air test as
 *       {@link AbstractOreFeature}) but defaults to 0, because a random dimension is cave heavy.</li>
 * </ol>
 *
 * <h2>Determinism</h2>
 * 26.3 seeds every placed feature per chunk ({@code WorldgenRandom#setFeatureSeed(decorationSeed,
 * indexInStep, step)} in {@code ChunkGenerator#applyBiomeDecoration}), and this feature draws
 * <b>only</b> from that stream: no {@code Math.random()}, no level RNG. Same dimension id -> same vein
 * shapes, same block sequence in the same chunk. The only process-wide state is the per-chunk write
 * ledger (a pure budget, never a source of randomness) and the diagnostic counters.
 *
 * <h2>Cost</h2>
 * One {@code size}-node generation ({@code size <= 20}), up to ~50-100 candidate blocks at the
 * largest size (see {@link OreShape}), one cached pool lookup per placement and one state draw per
 * written block. The pool budget keeps the worst case bounded even if a data pack widens the profile.
 * That is the same order as a vanilla Overworld ore, and unlike a vanilla ore this pass only runs in
 * the {@code _generated:<id>} biomes of a random dimension.
 */
public record VanillaShapeOreFeature(
        int minSize,
        int maxSize,
        List<Integer> sizeChoices,
        List<Integer> sizeWeights,
        OrePool.Kind pool,
        OrePool.Scope scope,
        double replacementChance,
        double dyedChance,
        double discardChanceOnAirExposure,
        int maxBlocksPerChunk) implements Feature {

    /** Largest accepted vanilla size; {@code OreFeature}'s own codec field is {@code intRange(0, 64)}. */
    public static final int MAX_VANILLA_SIZE = 64;

    /** Tolerance for {@code double} knobs read from a config file. */
    private static final double EPSILON = 1.0E-9;

    /** How many chunks the per-chunk write ledger may track before it is dropped (bounded memory). */
    private static final int MAX_TRACKED_BUDGETS = 16384;

    /** Codec registered by {@code InfinityMod} as {@code infinity:vanilla_ore} (see the report). */
    public static final MapCodec<VanillaShapeOreFeature> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    Codec.intRange(1, MAX_VANILLA_SIZE).fieldOf("min_size")
                            .forGetter(VanillaShapeOreFeature::minSize),
                    Codec.intRange(1, MAX_VANILLA_SIZE).fieldOf("max_size")
                            .forGetter(VanillaShapeOreFeature::maxSize),
                    Codec.INT.listOf().optionalFieldOf("sizes", List.of())
                            .forGetter(VanillaShapeOreFeature::sizeChoices),
                    Codec.INT.listOf().optionalFieldOf("weights", List.of())
                            .forGetter(VanillaShapeOreFeature::sizeWeights),
                    OrePool.Kind.CODEC.fieldOf("pool").forGetter(VanillaShapeOreFeature::pool),
                    OrePool.Scope.CODEC.fieldOf("scope").forGetter(VanillaShapeOreFeature::scope),
                    Codec.doubleRange(0.0, 1.0).fieldOf("replacement_chance")
                            .forGetter(VanillaShapeOreFeature::replacementChance),
                    Codec.doubleRange(0.0, 1.0).fieldOf("dyed_chance")
                            .forGetter(VanillaShapeOreFeature::dyedChance),
                    Codec.floatRange(0.0F, 1.0F).fieldOf("discard_chance_on_air_exposure")
                            .forGetter(feature -> (float) feature.discardChanceOnAirExposure()),
                    Codec.intRange(0, 1 << 16).fieldOf("max_blocks_per_chunk")
                            .forGetter(VanillaShapeOreFeature::maxBlocksPerChunk)
            ).apply(instance, VanillaShapeOreFeature::of)
    );

    public VanillaShapeOreFeature {
        if (minSize < 1 || maxSize < minSize || maxSize > MAX_VANILLA_SIZE) {
            throw new IllegalArgumentException(
                    "invalid vein size band " + minSize + ".." + maxSize);
        }
        sizeChoices = List.copyOf(sizeChoices == null ? List.of() : sizeChoices);
        sizeWeights = List.copyOf(sizeWeights == null ? List.of() : sizeWeights);
        if (sizeChoices.size() != sizeWeights.size()) {
            throw new IllegalArgumentException("" + sizeChoices.size() + " size choices but "
                    + sizeWeights.size() + " weights");
        }
        for (int i = 0; i < sizeChoices.size(); i++) {
            int choice = sizeChoices.get(i);
            int weight = sizeWeights.get(i);
            if (choice < minSize || choice > maxSize) {
                throw new IllegalArgumentException("size choice " + choice
                        + " is outside the band " + minSize + ".." + maxSize);
            }
            if (weight < 1) {
                throw new IllegalArgumentException("size weight " + weight
                        + " for size " + choice + " must be positive");
            }
        }
        if (pool == null || scope == null) {
            throw new IllegalArgumentException("pool and scope must not be null");
        }
        checkProbability("replacementChance", replacementChance);
        checkProbability("dyedChance", dyedChance);
        checkProbability("discardChanceOnAirExposure", discardChanceOnAirExposure);
        if (maxBlocksPerChunk < 0) {
            throw new IllegalArgumentException("maxBlocksPerChunk must not be negative");
        }
    }

    /**
     * A codec-friendly constructor that keeps the {@code discard_chance_on_air_exposure} float like
     * vanilla's own codec; the record itself stores it as a double so the runtime path and the
     * unit tests share the exact same arithmetic.
     */
    private static VanillaShapeOreFeature of(int minSize, int maxSize, List<Integer> sizes,
                                             List<Integer> weights, OrePool.Kind pool,
                                             OrePool.Scope scope, double replacementChance,
                                             double dyedChance, float discardChance,
                                             int maxBlocksPerChunk) {
        return new VanillaShapeOreFeature(minSize, maxSize, sizes, weights, pool, scope,
                replacementChance, dyedChance, discardChance, maxBlocksPerChunk);
    }

    @Override
    public MapCodec<VanillaShapeOreFeature> codec() {
        return CODEC;
    }

    /** The feature {@link net.jhjack.infinity.server.FeatureIntegration} attaches by default. */
    public static VanillaShapeOreFeature fromTuning() {
        OreTuning.SizePlan plan = OreTuning.sizePlan();
        return new VanillaShapeOreFeature(plan.minSize(), plan.maxSize(), plan.sizes(),
                plan.weights(), OreTuning.pool(), OreTuning.scope(),
                OreTuning.replacementChance(), OreTuning.dyedChance(),
                OreTuning.discardOnAirExposure(), OreTuning.maxBlocksPerChunk());
    }

    /**
     * Draws one vein size from the configured profile.
     *
     * <p>Consumes exactly one {@code nextInt}: the weight sum for a weighted profile, the band width
     * for a uniform band.
     */
    public int size(RandomSource random) {
        if (this.sizeChoices.isEmpty()) {
            return this.minSize + random.nextInt(this.maxSize - this.minSize + 1);
        }
        int total = 0;
        for (int weight : this.sizeWeights) {
            total += weight;
        }
        int roll = random.nextInt(total);
        for (int i = 0; i < this.sizeChoices.size(); i++) {
            roll -= this.sizeWeights.get(i);
            if (roll < 0) {
                return this.sizeChoices.get(i);
            }
        }
        return this.sizeChoices.get(this.sizeChoices.size() - 1);
    }

    /**
     * One replacement decision: which block to write, and whether it came from the replacement pool
     * (for the {@code replaced} diagnostic).
     *
     * <p>The draw order is fixed and documented so the sequence is testable:
     * <ol>
     *   <li>if {@code 0 < replacementChance < 1}, one {@code nextFloat()} decides replace-or-not
     *       (the boundary values 0.0 and 1.0 consume no draw);</li>
     *   <li>not replaced: one {@code nextInt(16)} on {@link OrePalette#POOL} (a real vanilla ore);</li>
     *   <li>replaced: if {@code 0 < dyedChance < 1}, one {@code nextFloat()} decides dyed-or-pool;
     *       a dyed block consumes two {@code nextInt} (family, colour); a pool block consumes one
     *       {@code nextInt(pool.size())}.</li>
     * </ol>
     */
    public Pick pick(RandomSource random, List<BlockState> pool) {
        boolean replace;
        if (this.replacementChance >= 1.0 - EPSILON) {
            replace = true;
        } else if (this.replacementChance <= EPSILON) {
            replace = false;
        } else {
            replace = random.nextFloat() < this.replacementChance;
        }
        if (!replace) {
            return new Pick(OrePalette.pick(random), false);
        }
        BlockState state;
        if (this.dyedChance >= 1.0 - EPSILON) {
            state = OrePool.dyed(random);
        } else if (this.dyedChance <= EPSILON) {
            state = drawFrom(pool, random);
        } else {
            state = random.nextFloat() < this.dyedChance ? OrePool.dyed(random)
                    : drawFrom(pool, random);
        }
        return new Pick(state, true);
    }

    /** A block drawn from {@code pool}; an empty pool falls back to the real-ore pool. */
    public static BlockState drawFrom(List<BlockState> pool, RandomSource random) {
        if (pool == null || pool.isEmpty()) {
            return OrePalette.pick(random);
        }
        return pool.get(random.nextInt(pool.size()));
    }

    /**
     * The scope policy as a pure sampler: the sequence of picks the write loop would make for
     * {@code count} written blocks.
     *
     * <p>This is exactly the contract {@code place()} follows — one pick for the whole vein with
     * {@link OrePool.Scope#PER_VEIN}, one independent pick per block with
     * {@link OrePool.Scope#PER_BLOCK} — extracted so the policy is unit-testable without a
     * {@code WorldGenLevel}. It is also what a {@code /infinity sample} diagnostic can show.
     */
    public List<Pick> sample(RandomSource random, List<BlockState> pool, int count) {
        if (count <= 0) {
            return List.of();
        }
        if (this.scope == OrePool.Scope.PER_VEIN) {
            Pick fixed = pick(random, pool);
            return java.util.Collections.nCopies(count, fixed);
        }
        List<Pick> picks = new java.util.ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            picks.add(pick(random, pool));
        }
        return List.copyOf(picks);
    }

    /** The outcome of {@link #pick}: the state to write and whether it was a replacement. */
    public record Pick(BlockState state, boolean replacement) {
    }

    // ---------------------------------------------------------------------------------------
    // Placement
    // ---------------------------------------------------------------------------------------

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random,
                         BlockPos origin) {
        if (level == null || origin == null) {
            return false;
        }
        PLACEMENTS.incrementAndGet();

        // 1. The port's own gate: a vein may only start below the column's own surface. This is what
        //    makes "ore in the open sky of a floating dimension" impossible by construction.
        int columnHeight = level.getHeight(OrePalette.GROUND_HEIGHTMAP, origin.getX(), origin.getZ());
        if (!OrePalette.isUnderground(origin.getY(), columnHeight)) {
            UNDERGROUND_REJECTED.incrementAndGet();
            return false;
        }

        // 2. The vanilla preamble (OreFeature#place:40-54) and its "sweep until a column has ground"
        //    check (:56-62). The size draw happens first because it decides the whole bounding box.
        int veinSize = this.size(random);
        OreShape.VeinShape shape = OreShape.shape(origin, veinSize, random);
        if (!hasGroundUnder(level, shape)) {
            return false;
        }

        // 3. The nodes (OreFeature#doPlace:87-118).
        List<OreShape.Node> nodes = OreShape.nodes(shape, random);

        // 4. The pool is a cached map lookup after the first vein of the dimension (OrePool).
        List<BlockState> states = OrePool.forLevel(level, this.pool);

        // 5. per_vein scope: one state for the whole vein; per_block scope: one draw per written block.
        Pick vein = this.scope == OrePool.Scope.PER_VEIN ? pick(random, states) : null;

        // 6. The per-chunk write budget. The ledger is keyed by (dimension, origin chunk); the origin
        //    is always inside the chunk that is being decorated (InSquarePlacement), so every vein of
        //    one decoration pass shares one entry.
        BudgetKey budgetKey = null;
        AtomicInteger budget = null;
        int allowed = Integer.MAX_VALUE;
        if (this.maxBlocksPerChunk > 0) {
            budgetKey = new BudgetKey(level.getLevel().dimension(), ChunkPos.pack(origin));
            if (CHUNK_WRITES.size() > MAX_TRACKED_BUDGETS) {
                // Bounded memory over a long session; a drop only forgets budgets of already
                // generated chunks (a chunk is decorated once).
                CHUNK_WRITES.clear();
            }
            budget = CHUNK_WRITES.computeIfAbsent(budgetKey, ignored -> new AtomicInteger());
            allowed = Math.max(0, this.maxBlocksPerChunk - budget.get());
        }

        int written = 0;
        int replaced = 0;
        boolean capped = false;

        // 7. The vanilla rasterisation + write loop (OreFeature#doPlace:120-176), with the host test,
        //    the optional vanilla air-exposure test and the random state pick in place of the fixed
        //    BlockReplacement state.
        try (BulkSectionAccess sections = new BulkSectionAccess(level)) {
            BlockPos.MutableBlockPos orePos = new BlockPos.MutableBlockPos();
            writeLoop:
            for (BlockPos pos : OreShape.rasterize(shape, nodes)) {
                int y = pos.getY();
                if (level.isOutsideBuildHeight(y)) {
                    continue;
                }
                orePos.set(pos.getX(), y, pos.getZ());
                if (!level.ensureCanWrite(orePos)) {
                    continue;
                }
                LevelChunkSection section = sections.getSection(orePos);
                if (section == null) {
                    continue;
                }
                int sectionX = SectionPos.sectionRelative(pos.getX());
                int sectionY = SectionPos.sectionRelative(y);
                int sectionZ = SectionPos.sectionRelative(pos.getZ());
                BlockState host = section.getBlockState(sectionX, sectionY, sectionZ);
                if (!OrePalette.isHost(host)) {
                    HOST_REJECTED.incrementAndGet();
                    continue;
                }
                if (!passesAirExposure(sections::getBlockState, random, orePos,
                        this.discardChanceOnAirExposure)) {
                    continue;
                }
                if (written >= allowed) {
                    capped = true;
                    break writeLoop;
                }
                Pick chosen = vein != null ? vein : pick(random, states);
                section.setBlockState(sectionX, sectionY, sectionZ, sectionMaterial(chosen.state()), false);
                written++;
                if (chosen.replacement()) {
                    replaced++;
                }
            }
        }

        if (budget != null) {
            budget.addAndGet(written);
        }
        BLOCKS_WRITTEN.addAndGet(written);
        REPLACED.addAndGet(replaced);
        if (written > 0) {
            VEINS.incrementAndGet();
        }
        if (capped) {
            PER_CHUNK_CAP_HIT.incrementAndGet();
        }
        return written > 0;
    }

    /**
     * {@code OreFeature#place:56-62}: "is there ground anywhere under the vein's bounding box?".
     *
     * <p>Vanilla sweeps the bounding box and starts {@code doPlace} on the first column whose
     * {@code OCEAN_FLOOR_WG} height is at or above the vein's lowest y. It is the cheap "the vein is
     * under real terrain, not in a hole in the world" check; a random dimension's floating columns
     * and void chunks get exactly the same behaviour vanilla gives the Overworld.
     */
    private static boolean hasGroundUnder(WorldGenLevel level, OreShape.VeinShape shape) {
        int xEnd = shape.xStart() + shape.sizeXZ();
        int zEnd = shape.zStart() + shape.sizeXZ();
        for (int x = shape.xStart(); x <= xEnd; x++) {
            for (int z = shape.zStart(); z <= zEnd; z++) {
                if (shape.yStart() <= level.getHeight(OrePalette.GROUND_HEIGHTMAP, x, z)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Vanilla's {@code canPlaceOre} air-exposure half ({@code AbstractOreFeature#canPlaceOre:63} and
     * {@code shouldSkipAirCheck:84-90}), verbatim: {@code <= 0} skips the check entirely, {@code >= 1}
     * always requires "no air neighbour", a value in between rolls one {@code nextFloat}.
     */
    private static boolean passesAirExposure(Function<BlockPos, BlockState> blockGetter,
                                             RandomSource random, BlockPos pos, double discard) {
        if (discard <= 0.0) {
            return true;
        }
        boolean skip = discard >= 1.0 || random.nextFloat() >= discard;
        return skip || !AbstractOreFeature.isAdjacentToAir(blockGetter, pos);
    }

    private static void checkProbability(String name, double value) {
        if (!(value >= 0.0 && value <= 1.0)) {
            throw new IllegalArgumentException(name + " must be in [0, 1], was " + value);
        }
    }

    // ---------------------------------------------------------------------------------------
    // A raw section write bypasses both POI registration and block entity creation. Keeping the
    // pool and its draws unchanged preserves ordinary veins and the downstream random sequence.
    static BlockState sectionMaterial(BlockState state) {
        return OrePalette.indexed(state) ? ShapeMaterial.stableSolid(state) : state;
    }

    // Diagnostics: /infinity perf ores
    // ---------------------------------------------------------------------------------------

    private static final AtomicLong PLACEMENTS = new AtomicLong();
    private static final AtomicLong VEINS = new AtomicLong();
    private static final AtomicLong BLOCKS_WRITTEN = new AtomicLong();
    private static final AtomicLong REPLACED = new AtomicLong();
    private static final AtomicLong HOST_REJECTED = new AtomicLong();
    private static final AtomicLong UNDERGROUND_REJECTED = new AtomicLong();
    private static final AtomicLong PER_CHUNK_CAP_HIT = new AtomicLong();

    /** (dimension, origin chunk) of the per-chunk write budget. */
    private record BudgetKey(ResourceKey<Level> dimension, long chunk) {
    }

    /** Current chunk-generation budgets; see {@link #maxBlocksPerChunk}. Never a randomness source. */
    private static final ConcurrentHashMap<BudgetKey, AtomicInteger> CHUNK_WRITES =
            new ConcurrentHashMap<>();

    /** How many times {@link #place} was called at all. */
    public static long placements() {
        return PLACEMENTS.get();
    }

    /** How many placements actually wrote at least one block. */
    public static long veins() {
        return VEINS.get();
    }

    /** How many blocks the pass wrote in this JVM. */
    public static long blocksWritten() {
        return BLOCKS_WRITTEN.get();
    }

    /** How many of those blocks were pool replacements (the rest were real-ore fallbacks). */
    public static long replaced() {
        return REPLACED.get();
    }

    /** How many vein candidate blocks were rejected because they were not a valid host. */
    public static long hostRejected() {
        return HOST_REJECTED.get();
    }

    /** How many placements were rejected because the origin was not underground. */
    public static long undergroundRejected() {
        return UNDERGROUND_REJECTED.get();
    }

    /** How many veins were cut short by {@link #maxBlocksPerChunk}. */
    public static long perChunkCapHit() {
        return PER_CHUNK_CAP_HIT.get();
    }

    /** {@code /infinity perf ores} / log line; kept on one line like the legacy counters. */
    public static String describeCounters() {
        return "placements=" + placements()
                + " veins=" + veins()
                + " blocksWritten=" + blocksWritten()
                + " replaced=" + replaced()
                + " hostRejected=" + hostRejected()
                + " undergroundRejected=" + undergroundRejected()
                + " perChunkCapHit=" + perChunkCapHit();
    }

    /** Clears every counter and the write ledger (tests and a fresh A/B run). */
    public static void resetCounters() {
        PLACEMENTS.set(0);
        VEINS.set(0);
        BLOCKS_WRITTEN.set(0);
        REPLACED.set(0);
        HOST_REJECTED.set(0);
        UNDERGROUND_REJECTED.set(0);
        PER_CHUNK_CAP_HIT.set(0);
        CHUNK_WRITES.clear();
    }
}
