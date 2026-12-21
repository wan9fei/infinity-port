package net.jhjack.infinity.worldgen.random.palette;

import net.jhjack.infinity.worldgen.feature.ChunkAnchoredFeature;
import net.jhjack.infinity.worldgen.feature.OncePerChunkFeature;
import net.jhjack.infinity.worldgen.random.DrawContext;
import net.jhjack.infinity.worldgen.random.PaletteGroup;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Vec3i;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.blockpredicates.SolidPredicate;
import net.minecraft.world.level.levelgen.feature.BlockBlobFeature;
import net.minecraft.world.level.levelgen.feature.BlueIceFeature;
import net.minecraft.world.level.levelgen.feature.DiskFeature;
import net.minecraft.world.level.levelgen.feature.IcebergFeature;
import net.minecraft.world.level.levelgen.feature.LakeFeature;
import net.minecraft.world.level.levelgen.feature.MonsterRoomFeature;
import net.minecraft.world.level.levelgen.feature.OreFeature;
import net.minecraft.world.level.levelgen.feature.SnowAndFreezeFeature;
import net.minecraft.world.level.levelgen.feature.SpikeFeature;
import net.minecraft.world.level.levelgen.feature.VinesFeature;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.RuleBasedStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.templatesystem.AlwaysTrueTest;

/**
 * Indices 36–47: ice, rocks, disks, lakes and ore veins.
 *
 * <pre>
 * 36 ice_spike        generic SpikeFeature of packed ice (vanilla ice_spike.json values)
 * 37 glowstone_blob   block blob in the air pocket under a solid ceiling
 * 38 freeze_top_layer snow + ice on the surface
 * 39 vines            hanging/wall vines
 * 40 monster_room     dungeon (cobblestone/mossy room, spawner, chests)
 * 41 blue_ice         blue ice blob next to packed ice
 * 42 iceberg          iceberg of one random state
 * 43 forest_rock      mossy cobblestone boulder
 * 44 disk             disk of one random state on dirt/grass
 * 45 ice_patch        disk of ice with a snow crust on the surface
 * 46 lake             water/lava lake
 * 47 ore              ore vein, always-true target + one random state + size 0..14
 * </pre>
 *
 * <p>Signatures verified with {@code javap -classpath minecraft-merged.jar} (26.3); the exact
 * overloads used by this file are:
 *
 * <pre>
 * net.minecraft.world.level.levelgen.feature.SpikeFeature(
 *         BlockState, BlockPredicate, BlockPredicate)
 * net.minecraft.world.level.levelgen.feature.BlockBlobFeature(BlockState, BlockPredicate)
 * net.minecraft.world.level.levelgen.feature.SnowAndFreezeFeature()
 * net.minecraft.world.level.levelgen.feature.VinesFeature()
 * net.minecraft.world.level.levelgen.feature.MonsterRoomFeature()
 * net.minecraft.world.level.levelgen.feature.BlueIceFeature()
 * net.minecraft.world.level.levelgen.feature.IcebergFeature(BlockState)
 * net.minecraft.world.level.levelgen.feature.DiskFeature(
 *         Holder&lt;BlockStateProvider&gt;, BlockPredicate, IntProvider, int)
 * net.minecraft.world.level.levelgen.feature.LakeFeature(
 *         Holder&lt;BlockStateProvider&gt;, Holder&lt;BlockStateProvider&gt;,
 *         BlockPredicate, BlockPredicate, BlockPredicate)
 * net.minecraft.world.level.levelgen.feature.OreFeature(RuleTest, BlockState, int)
 * net.minecraft.world.level.levelgen.structure.templatesystem.AlwaysTrueTest:
 *         public static final AlwaysTrueTest INSTANCE
 * net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate:
 *         public static final BlockPredicate ONLY_IN_AIR_OR_WATER_PREDICATE
 *         static BlockPredicate alwaysTrue()
 *         static BlockPredicate matchesBlocks(Block...)
 *         static BlockPredicate matchesBlocks(Directional, Block...)
 *         static BlockPredicate matchesTag(TagKey&lt;Block&gt;)
 *         static BlockPredicate not(BlockPredicate)
 * net.minecraft.world.level.levelgen.blockpredicates.SolidPredicate(Vec3i)
 * net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider:
 *         static Holder&lt;BlockStateProvider&gt; holderOf(BlockState)
 * net.minecraft.core.Holder:
 *         static &lt;T&gt; Holder&lt;T&gt; direct(T)
 * net.minecraft.world.level.levelgen.feature.stateproviders.RuleBasedStateProvider:
 *         static Builder builder(BlockStateProvider)
 *         Builder ifTrueThenProvide(BlockPredicate, Block)
 *         RuleBasedStateProvider build()
 * net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider(BlockState)
 * net.minecraft.util.valueproviders.ConstantInt.of(int)
 * net.minecraft.util.valueproviders.UniformInt.of(int, int)
 * net.minecraft.core.Vec3i(int, int, int)   // not Directional in 26.3
 * net.minecraft.tags.BlockTags: ICE_SPIKE_REPLACEABLE, FEATURES_CANNOT_REPLACE,
 *         LAVA_POOL_STONE_CANNOT_REPLACE, DIRT
 * net.minecraft.world.level.block.Blocks: PACKED_ICE, SNOW_BLOCK, GLOWSTONE, ICE, MOSSY_COBBLESTONE,
 *         STONE, AIR, DIRT, GRASS_BLOCK
 * </pre>
 *
 * <p>Randomness only ever comes from {@link DrawContext#random()}. The entries whose 20w14 config
 * drew values (iceberg, disk, ice_patch, lake, ore) consume the same draws, in the same order, so a
 * dimension seeded the same way keeps producing the same features.
 */
public final class TerrainGroupB implements PaletteGroup {

    /**
     * Largest disk radius that cannot read outside the generating chunk's neighbour.
     *
     * <p>A decorator keeps the feature inside its chunk, but a position at x/z 15 plus a radius of
     * 21 reaches 36 blocks away, i.e. two chunks, and 26.3's {@code WorldGenRegion} only contains the
     * generating chunk plus one ring. The engine logs
     * {@code "Detected unsafe terrain read ... distance: 2"} (and the read returns an empty chunk).
     * Clamping the radius to 15 keeps the widest possible read at 30, one chunk over at most. The
     * 1.16 radius draw (2..21 / 1..20) is still consumed, so the per-draw stream is unchanged.
     */
    private static final int MAX_SAFE_RADIUS = 15;

    /**
     * Arity stand-in for 20w14's ore {@code RuleTest} enum: the original drew one variant index
     * before the block and the size. Every variant maps to {@link AlwaysTrueTest} here, so only the
     * draw itself is reproduced (the enum is not recoverable from 26.3).
     */
    private static final int ORE_TARGET_VARIANTS = 4;

    /** Bound of one {@code randomObjectStream(n, BLOCK)} element (block registry size stand-in). */
    private static final int BLOCK_ID_BOUND = 1024;

    @Override
    public PlacedFeature create(int index, DrawContext ctx) {
        return switch (index) {
            // 36 ice_spike: 26.3 has no IceSpikeFeature; the ice-spike role is the generic
            // SpikeFeature, and ice_spike.json spells out the three components used here.
            case 36 -> ctx.of(new SpikeFeature(
                    Blocks.PACKED_ICE.defaultBlockState(),
                    BlockPredicate.matchesBlocks(Blocks.SNOW_BLOCK),
                    BlockPredicate.matchesTag(BlockTags.ICE_SPIKE_REPLACEABLE)));

            // 37 glowstone_blob: a glowstone blob that only grows in an air pocket under a
            // ceiling. 20w14 drew nothing for this one.
            case 37 -> ctx.of(new BlockBlobFeature(
                    Blocks.GLOWSTONE.defaultBlockState(), ceilingAbove()));

            // 38 freeze_top_layer: freeze water and dust snow over the whole chunk section.
            // Anchored to the generating chunk: the feature scans 16x16 from its position, and a
            // 20w14 decorator can put that position in the neighbour chunk, which would make the
            // scan read two chunks away and throw "Requested chunk unavailable".
            case 38 -> ctx.of(new ChunkAnchoredFeature(new SnowAndFreezeFeature()));

            // 39 vines: hanging and wall vines.
            case 39 -> ctx.of(new VinesFeature());

            // 40 monster_room: 26.3's dungeon (mossy room, spawner, two chests).
            case 40 -> ctx.of(new MonsterRoomFeature());

            // 41 blue_ice: a blue ice blob that needs packed ice next to it.
            case 41 -> ctx.of(new BlueIceFeature());

            // 42 iceberg: 20w14's BlockStateConfiguration#safeRandom drew exactly one provider.
            case 42 -> ctx.of(new OncePerChunkFeature(OncePerChunkFeature.Kind.ICEBERG,
                    new IcebergFeature(ctx.bulkState())));

            // 43 forest_rock: a mossy cobblestone boulder (vanilla forest_rock.json state).
            case 43 -> ctx.of(new BlockBlobFeature(
                    Blocks.MOSSY_COBBLESTONE.defaultBlockState(),
                    BlockPredicate.ONLY_IN_AIR_OR_WATER_PREDICATE));

            // 44 disk: 20w14 drew state provider -> two radius bounds (2 + nextInt(20) each) ->
            // a 30-block replace whitelist. The port keeps a ground predicate instead of the
            // whitelist (vanilla disk_sand.json targets dirt/grass) but consumes all of the draws.
            case 44 -> {
                BlockState state = ctx.bulkState();
                int boundA = 2 + ctx.random().nextInt(20);
                int boundB = 2 + ctx.random().nextInt(20);
                drawBlockWhitelist(ctx, 30);
                yield ctx.of(new DiskFeature(
                        BlockStateProvider.holderOf(state),
                        BlockPredicate.matchesBlocks(Blocks.DIRT, Blocks.GRASS_BLOCK),
                        UniformInt.of(Math.min(MAX_SAFE_RADIUS, Math.min(boundA, boundB)),
                                Math.min(MAX_SAFE_RADIUS, Math.max(boundA, boundB))),
                        2));
            }

            // 45 ice_patch: 20w14's FeatureRadiusConfiguration#random was nextInt(20) + 1; the
            // patch replaces the surface layer with ice and puts snow on top of it.
            case 45 -> {
                int radius = 1 + ctx.random().nextInt(20);
                yield ctx.of(new DiskFeature(
                        Holder.direct(snowOverIce()),
                        BlockPredicate.matchesTag(BlockTags.DIRT),
                        ConstantInt.of(Math.min(MAX_SAFE_RADIUS, radius)),
                        1));
            }

            // 46 lake: 20w14's BlockStateConfiguration#safeRandom drew one provider, which becomes
            // the fluid; the barrier and the three predicates are lake_lava.json verbatim.
            case 46 -> ctx.of(lake(ctx));

            // 47 ore: enum variant -> random state (safeRandom) -> nextInt(15) size.
            case 47 -> {
                drawRuleTestVariant(ctx);
                BlockState state = ctx.safeState();
                yield ctx.of(new OreFeature(AlwaysTrueTest.INSTANCE, state,
                        ctx.random().nextInt(15)));
            }

            default -> null;
        };
    }

    /**
     * 26.3's lava lake, with the fluid replaced by the draw's random state and the five components in
     * the record's canonical order: {@code (fluid, barrier, canPlaceFeature, canReplaceWithAirOrFluid,
     * canReplaceWithBarrier)}.
     *
     * <p>The three predicates are {@code lake_lava.json} verbatim, resolved to their factories:
     * {@code true} -&gt; {@code alwaysTrue()}, {@code not(matching_block_tag features_cannot_replace)}
     * and {@code not(matching_block_tag lava_pool_stone_cannot_replace)}.
     *
     * <p>{@code LakeFeature} carries {@code @Deprecated} in 26.3, but it is still the registered
     * {@code minecraft:lake} feature type and the only class that builds one, so the warning is
     * suppressed here (and only here) instead of dropping the index.
     */
    @SuppressWarnings("deprecation")
    private static LakeFeature lake(DrawContext ctx) {
        return new LakeFeature(
                // M27.2: the lake body is a solid ellipsoid of one state and the feature can be
                // repeated up to 49 times by its decorator, so a pane/pot/stair lake is thousands
                // of uncullable models. `solidFallback` keeps real fluids (water/lava -> unchanged)
                // and maps model-heavy solids to the deterministic opaque fallback; the single
                // safeState() draw is unchanged (no extra RNG).
                BlockStateProvider.holderOf(net.jhjack.infinity.worldgen.shape.ShapeMaterial
                        .solidFallback(ctx.safeState())),
                BlockStateProvider.holderOf(Blocks.STONE.defaultBlockState()),
                BlockPredicate.alwaysTrue(),
                BlockPredicate.not(BlockPredicate.matchesTag(BlockTags.FEATURES_CANNOT_REPLACE)),
                BlockPredicate.not(
                        BlockPredicate.matchesTag(BlockTags.LAVA_POOL_STONE_CANNOT_REPLACE)));
    }

    /**
     * {@code canPlaceOn} of the hanging glowstone blob: a solid block directly above the blob.
     *
     * <p>{@code BlockBlobFeature} evaluates {@code canPlaceOn} at {@code origin.below()} inside its
     * descent loop (bytecode: {@code canPlaceOn.test(level, pos.below())}, and the loop only leaves
     * once that test holds), so the offset is shifted one block up: {@code (0, 2, 0)} from the tested
     * position reaches the block directly above the origin — the ceiling. The blob is therefore grown
     * in the air pocket under that ceiling instead of on the floor, which is what 20w14's
     * {@code GlowstoneBlobFeature} achieved by requiring netherrack above its origin.
     *
     * <p>{@link SolidPredicate} is {@code @Deprecated} in 26.3 and the non-deprecated factories
     * ({@code BlockPredicate.solid()}, {@code solid(Directional)}) cannot express an offset beyond one
     * block; this one offset-capable constructor is the only way to reach the ceiling, so the warning
     * is suppressed here.
     */
    @SuppressWarnings("deprecation")
    private static BlockPredicate ceilingAbove() {
        return new SolidPredicate(new Vec3i(0, 2, 0));
    }

    /**
     * Ice with a snow crust. 20w14's {@code IcePatchFeature} replaced the surface layer with ice and
     * then put a snow layer on top; one rule-based provider expresses both — wherever the block above
     * is still air the disk lays snow, everything deeper is ice.
     */
    private static BlockStateProvider snowOverIce() {
        return RuleBasedStateProvider
                .builder(new SimpleStateProvider(Blocks.ICE.defaultBlockState()))
                .ifTrueThenProvide(BlockPredicate.matchesBlocks(Direction.UP, Blocks.AIR),
                        Blocks.SNOW_BLOCK)
                .build();
    }

    /**
     * {@code Util.randomObjectStream(30, BLOCK)}: the original drew a block whitelist for the disk to
     * replace. The port uses a ground predicate instead, but consumes the same number of draws so the
     * per-draw stream stays shaped like 20w14's.
     */
    private static void drawBlockWhitelist(DrawContext ctx, int count) {
        for (int i = 0; i < count; i++) {
            ctx.random().nextInt(BLOCK_ID_BOUND);
        }
    }

    /**
     * {@code randomEnum(Predicates)} of the ore config: the original drew the index of one
     * {@code RuleTest} variant before drawing the block and the size. The port's target is always
     * {@link AlwaysTrueTest}, so the value has no counterpart and is discarded.
     */
    private static void drawRuleTestVariant(DrawContext ctx) {
        ctx.random().nextInt(ORE_TARGET_VARIANTS);
    }
}
