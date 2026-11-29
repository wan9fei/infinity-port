package net.jhjack.infinity.worldgen.feature;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * A host-agnostic ore vein: the 26.3 ore feature for a dimension whose rock is an arbitrary block.
 *
 * <p><b>Since M40 this is the documented {@code ore.veinModel=legacy} fallback.</b> The default vein
 * is {@link VanillaShapeOreFeature}, which copies vanilla {@code OreFeature}'s ellipsoid chain and
 * replaces every block with a random pool block; this class's squashed-sphere geometry and its
 * sixteen real ores are kept so the old look is still reproducible (and so the old counters
 * {@code /infinity perf ores} prints stay meaningful). The rest of this javadoc describes that
 * legacy behaviour.
 *
 * <h2>What it does</h2>
 * One {@link Feature#place} call writes one vein:
 *
 * <ol>
 *   <li>apply {@link OrePalette#isUnderground(int, int)} against the local
 *       {@link OrePalette#GROUND_HEIGHTMAP} top: a vein never starts at or above the surface, which
 *       makes "ore in the open sky" and "ore on the ground" impossible by construction;</li>
 *   <li>draw the vein size ({@link OrePalette#MIN_VEIN_SIZE}..{@link OrePalette#MAX_VEIN_SIZE}) and
 *       the ore state from {@link OrePalette#POOL} — one ore flavour per vein
 *       ({@code nextInt} draws on the per-feature RNG);</li>
 *   <li>walk {@link OrePalette#veinOffsets(int)} and write the ore into every candidate whose block
 *       passes {@link OrePalette#isHost(BlockState)}, stopping after the drawn number of blocks.</li>
 * </ol>
 *
 * <h2>Why not vanilla {@code OreFeature}</h2>
 * {@code OreFeature} replaces blocks matched by a {@code RuleTest} that is part of the configured
 * feature, and its vein writes <b>one</b> fixed {@link BlockState} — there is no "draw a random ore
 * per vein" configuration. The vanilla rule tests a random dimension hashed against
 * {@code #stone_ore_replaceables}/{@code #deepslate_ore_replaceables}; a custom {@code RuleTest}
 * would need a registered {@code RULE_TEST} type (and the player's data pack), while the ore
 * selection would still be fixed per placed feature. This feature is the smallest correct
 * substitute: one class, no registry entries, and the random ore draw lives in the feature.
 *
 * <h2>Determinism</h2>
 * 26.3 seeds every placed feature's RNG per chunk
 * ({@code WorldgenRandom#setFeatureSeed(decorationSeed, indexInStep, step)} in
 * {@code ChunkGenerator#applyBiomeDecoration}), and this feature only draws from that stream. The
 * same dimension id therefore always writes the same veins in the same chunk, in every session and
 * on every machine; no {@code Math.random()} and no config read happens here.
 *
 * <h2>Cost</h2>
 * At most {@link OrePalette#MAX_VEIN_SIZE} block writes and one {@code veinOffsets} candidate walk
 * (<= ~85 host reads at size 12, fewer at the usual sizes 4–11) per placement; the placement pipeline
 * attempts 12–24 placements per chunk, and the {@link OrePalette#isUnderground(int, int)} gate rejects
 * every sky candidate before the walk. That is the same order of magnitude as one vanilla Overworld
 * ore placed feature, and unlike a vanilla ore it only runs in the {@code _generated:<id>} biomes of a
 * random dimension (never in the Overworld).
 */
public record RandomOreFeature(int minVeinSize, int maxVeinSize) implements Feature {

    /** Same bounds as {@link OrePalette}; the record carries them so a data pack could widen them. */
    public static final int DEFAULT_MIN_VEIN_SIZE = OrePalette.MIN_VEIN_SIZE;
    /** Same bounds as {@link OrePalette}. */
    public static final int DEFAULT_MAX_VEIN_SIZE = OrePalette.MAX_VEIN_SIZE;

    /** The pass the port actually attaches to every generated biome. */
    public static final RandomOreFeature STANDARD =
            new RandomOreFeature(DEFAULT_MIN_VEIN_SIZE, DEFAULT_MAX_VEIN_SIZE);

    /** Codec registered by {@code InfinityMod} as {@code infinity:random_ore} (see the report §6). */
    public static final MapCodec<RandomOreFeature> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    Codec.intRange(1, 64).fieldOf("min_vein_size")
                            .forGetter(RandomOreFeature::minVeinSize),
                    Codec.intRange(1, 64).fieldOf("max_vein_size")
                            .forGetter(RandomOreFeature::maxVeinSize)
            ).apply(instance, RandomOreFeature::new)
    );

    public RandomOreFeature {
        if (minVeinSize <= 0 || maxVeinSize < minVeinSize) {
            throw new IllegalArgumentException(
                    "invalid vein size range " + minVeinSize + ".." + maxVeinSize);
        }
    }

    @Override
    public MapCodec<RandomOreFeature> codec() {
        return CODEC;
    }

    /**
     * Writes one vein at {@code origin}.
     *
     * @return {@code true} when at least one block was replaced
     */
    /**
     * Process-wide counters, for the {@code /infinity perf ores} diagnostic.
     *
     * <p>The 2026-11-23 live check could not tell "the pass never ran" from "the pass ran and every
     * origin was rejected": {@code fill} commands that report hits can be produced by 20w14's own
     * legacy random-block "ore" features, so a positive fill count proves nothing. These counters make
     * the two cases distinguishable from a running server, which is what a support report needs.
     */
    private static final java.util.concurrent.atomic.AtomicLong PLACED =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong NOT_UNDERGROUND =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong NO_HOST =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong BLOCKS_WRITTEN =
            new java.util.concurrent.atomic.AtomicLong();

    /** How many times {@link #place} was called at all. */
    public static long placements() {
        return PLACED.get();
    }

    /** How many placements were rejected because the origin was not underground. */
    public static long rejectedNotUnderground() {
        return NOT_UNDERGROUND.get();
    }

    /** How many placements ran but found no host block. */
    public static long rejectedNoHost() {
        return NO_HOST.get();
    }

    /** How many ore blocks the pass wrote in this JVM. */
    public static long blocksWritten() {
        return BLOCKS_WRITTEN.get();
    }

    /** {@code /infinity perf ores} / log line. */
    public static String describeCounters() {
        return "placements=" + placements()
                + " blocksWritten=" + blocksWritten()
                + " rejectedNotUnderground=" + rejectedNotUnderground()
                + " rejectedNoHost=" + rejectedNoHost();
    }

    /** Clears the counters (tests and a fresh A/B run). */
    public static void resetCounters() {
        PLACED.set(0);
        NOT_UNDERGROUND.set(0);
        NO_HOST.set(0);
        BLOCKS_WRITTEN.set(0);
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random,
                         BlockPos origin) {
        if (level == null || origin == null) {
            return false;
        }
        PLACED.incrementAndGet();
        int columnHeight = level.getHeight(OrePalette.GROUND_HEIGHTMAP, origin.getX(), origin.getZ());
        if (!OrePalette.isUnderground(origin.getY(), columnHeight)) {
            NOT_UNDERGROUND.incrementAndGet();
            return false;
        }
        int veinSize = OrePalette.veinSize(this.minVeinSize, this.maxVeinSize, random);
        BlockState ore = OrePalette.pick(random);
        int written = 0;
        for (BlockPos offset : OrePalette.veinOffsets(veinSize)) {
            BlockPos target = origin.offset(offset.getX(), offset.getY(), offset.getZ());
            if (level.isOutsideBuildHeight(target)) {
                continue;
            }
            if (!level.ensureCanWrite(target)) {
                continue;
            }
            if (!OrePalette.isHost(level.getBlockState(target))) {
                continue;
            }
            // 3 = UPDATE_CLIENTS | UPDATE_NEIGHBORS. In a random dimension the WorldGenRegion mixin
            // strips the neighbour update (proto-chunk equivalent write, see WorldGenRegionMixin), so
            // this is exactly the vanilla ore write cost without any gameplay side effect.
            level.setBlock(target, ore, 3);
            if (++written >= veinSize) {
                break;
            }
        }
        if (written == 0) {
            NO_HOST.incrementAndGet();
        }
        BLOCKS_WRITTEN.addAndGet(written);
        return written > 0;
    }
}
