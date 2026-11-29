package net.jhjack.infinity.worldgen.random.palette;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.worldgen.random.DrawContext;
import net.jhjack.infinity.worldgen.feature.PortFossilFeature;
import net.jhjack.infinity.worldgen.random.PaletteGroup;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.feature.BlockColumnFeature;
import net.minecraft.world.level.levelgen.feature.BlockPileFeature;
import net.minecraft.world.level.levelgen.feature.BlockReplacement;
import net.minecraft.world.level.levelgen.feature.ChorusPlantFeature;
import net.minecraft.world.level.levelgen.feature.HugeBrownMushroomFeature;
import net.minecraft.world.level.levelgen.feature.HugeRedMushroomFeature;
import net.minecraft.world.level.levelgen.feature.ReplaceBlockFeature;
import net.minecraft.world.level.levelgen.feature.SpringFeature;
import net.minecraft.world.level.levelgen.feature.VoidStartPlatformFeature;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.templatesystem.AlwaysTrueTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorList;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/**
 * Indices 27–35: the "solid decoration" block of the palette.
 *
 * <pre>
 * 27 block_pile          pile of one random state
 * 28 spring              water/lava spring
 * 29 chorus_plant        chorus plant
 * 30 emerald_ore         replace-any-block blob
 * 31 void_start_platform 33x33 platform at the origin
 * 32 desert_well         no 26.3 class -&gt; two-layer smooth-stone/stone-brick marker (see below)
 * 33 fossil              fossil template feature
 * 34 huge_red_mushroom   huge red mushroom
 * 35 huge_brown_mushroom huge brown mushroom
 * </pre>
 *
 * <p>All nine indices are built from 26.3 feature classes; only index 32 approximates the original
 * geometry. 26.3 has no {@code DesertWellFeature} class (its data-driven
 * {@code minecraft:desert_well} feature is an overlay of template features, which this palette
 * cannot express), so the original's 5x5 sandstone well becomes a short {@link BlockColumnFeature}
 * with two layers - {@code smooth_stone} and {@code stone_bricks}, since 26.3 has no
 * "smooth stone bricks" block - as a marker. It is <b>not</b> a well, but it keeps index 32 from
 * being an empty draw; {@code FeaturePalette.noOp(ctx)} was the alternative and was rejected
 * because a visible marker reads better in a random dimension than nothing at all.
 *
 * <p>Every random value comes from {@link DrawContext#random()}. Each case documents what the
 * 20w14 config factory drew, so the per-draw RNG stream stays shaped like the original even where
 * 26.3's feature cannot consume every drawn value: index 30's target draw and the two huge-mushroom
 * provider draws are consumed for stream shape only.
 *
 * <p>26.3 constructors used here - all verified with {@code javap} against
 * {@code minecraft-merged.jar} and all already listed in
 * {@code docs/research/19-feature-signatures.md}:
 *
 * <pre>
 * BlockPileFeature(Holder&lt;BlockStateProvider&gt;)
 * SpringFeature(FluidState, boolean, int, int, HolderSet&lt;Block&gt;)
 * ChorusPlantFeature()
 * ReplaceBlockFeature(List&lt;BlockReplacement&gt;)
 * BlockReplacement.replace(RuleTest, BlockState)                       // static factory
 * VoidStartPlatformFeature()
 * BlockColumnFeature(List&lt;BlockColumnFeature.Layer&gt;, Direction, BlockPredicate, boolean)
 * BlockColumnFeature.layer(IntProvider, BlockStateProvider)            // static factory
 * FossilFeature(List&lt;Identifier&gt;, List&lt;Identifier&gt;, Holder&lt;StructureProcessorList&gt;,
 *               Holder&lt;StructureProcessorList&gt;, int)
 * HugeRedMushroomFeature(Holder&lt;BlockStateProvider&gt;, Holder&lt;BlockStateProvider&gt;, int, BlockPredicate)
 * HugeBrownMushroomFeature(Holder&lt;BlockStateProvider&gt;, Holder&lt;BlockStateProvider&gt;, int, BlockPredicate)
 * SimpleStateProvider(BlockState)
 * </pre>
 *
 * <p>Helpers not covered by that document, also verified with {@code javap}:
 *
 * <pre>
 * Identifier.withDefaultNamespace(String)
 * Fluid.defaultFluidState()                                            // the source state
 * Registry.getRandom(RandomSource) -&gt; Optional&lt;Holder.Reference&lt;T&gt;&gt;
 * BlockPredicate.solid()                                               // SolidPredicate, BlockState.isSolid()
 * ConstantInt.of(int)                                                  // UniformInt.of(int, int) as well
 * </pre>
 */
public final class TerrainGroupA implements PaletteGroup {

    /**
     * The 20w14 fossil entry (palette index 33) is built by {@link PortFossilFeature}, which is
     * <b>26.3's own vanilla fossil</b>: the skeleton is placed with {@code block_rot(0.9)} (about
     * 10 % of the bone blocks are randomly removed) and the {@code *_coal} overlay with
     * {@code block_rot(0.1)} (about 10 % of those positions become coal ore). Below y=-8 the
     * overlay additionally runs vanilla's {@code coal_ore -> deepslate_diamond_ore} rule.
     *
     * <p>The template tables and the processor lists live in that class
     * ({@code LEGACY_FOSSIL_STRUCTURES}, {@code LEGACY_FOSSIL_OVERLAYS},
     * {@code skeletonProcessors}, {@code overlayProcessors}) because they are the vanilla data the
     * two config switches apply to; the tables are identical to the ones that used to live here.
     */

    /**
     * Huge-mushroom cap providers.
     *
     * <p>20w14 drew both providers through {@code BlockStateProvider#random}, but 26.3's
     * {@code makeCap} writes {@code HugeMushroomBlock.UP/WEST/EAST/NORTH/SOUTH} onto the cap state
     * (guarded by {@code hasProperty}, yet a non-mushroom cap would silently lose its shape), so
     * the feature is built from the states the vanilla JSONs use.
     */
    private static final Holder<BlockStateProvider> RED_MUSHROOM_CAP =
            Holder.direct(new SimpleStateProvider(Blocks.RED_MUSHROOM_BLOCK.defaultBlockState()));

    private static final Holder<BlockStateProvider> BROWN_MUSHROOM_CAP =
            Holder.direct(new SimpleStateProvider(Blocks.BROWN_MUSHROOM_BLOCK.defaultBlockState()));

    /** {@code mushroom_stem} keeps the all-faces look the 1.16 provider would have produced. */
    private static final Holder<BlockStateProvider> MUSHROOM_STEM =
            Holder.direct(new SimpleStateProvider(Blocks.MUSHROOM_STEM.defaultBlockState()));

    /**
     * Ground test for the huge mushrooms. 20w14 required {@code Feature#isDirt} (dirt-like blocks),
     * which random terrain almost never provides; the port accepts any solid block instead so giant
     * mushrooms actually appear. {@code BlockPredicate.solid()} = "the state at the tested offset
     * is solid" ({@code SolidPredicate#test -> BlockState.isSolid}), tested at {@code pos.below()}.
     */
    private static final BlockPredicate MUSHROOM_GROUND = BlockPredicate.solid();

    @Override
    public PlacedFeature create(int index, DrawContext ctx) {
        return switch (index) {
            // 27 block_pile: BlockPileConfiguration.random draws one BlockStateProvider; the port
            // reduces a provider to a single non-air state (DrawContext#safeState).
            case 27 -> ctx.of(new BlockPileFeature(
                    Holder.direct(new SimpleStateProvider(ctx.bulkState()))));

            // 28 spring: one fluid, then requiresBlockBelow, rockCount, holeCount and a
            // randomObjectStream(10, BLOCK) of valid blocks - see #spring.
            case 28 -> spring(ctx);

            // 29 chorus_plant: NoneFeatureConfiguration, no draws.
            case 29 -> ctx.of(new ChorusPlantFeature());

            // 30 emerald_ore: ReplaceBlockConfiguration.random draws two block states, target then
            // state, one draw each. The target draw is kept for stream shape only: 26.3's
            // ReplaceBlockFeature takes a RuleTest, and AlwaysTrueTest replaces every block.
            case 30 -> {
                ctx.safeState();                              // target (discarded)
                BlockState replacement = ctx.bulkState();      // state actually placed
                yield ctx.of(new ReplaceBlockFeature(List.of(
                        BlockReplacement.replace(AlwaysTrueTest.INSTANCE, replacement))));
            }

            // 31 void_start_platform: 33x33 stone platform at the origin, no config, no draws.
            case 31 -> ctx.of(new VoidStartPlatformFeature());

            // 32 desert_well: 20w14 has DesertWellFeature (a 5x5 sandstone well); 26.3 has no such
            // class, so this is the small two-layer marker described in the class javadoc.
            // NoneFeatureConfiguration, so no draws.
            case 32 -> ctx.of(new BlockColumnFeature(
                    List.of(
                            BlockColumnFeature.layer(UniformInt.of(1, 2),
                                    new SimpleStateProvider(Blocks.SMOOTH_STONE.defaultBlockState())),
                            BlockColumnFeature.layer(ConstantInt.of(1),
                                    new SimpleStateProvider(Blocks.STONE_BRICKS.defaultBlockState()))),
                    Direction.UP,
                    BlockPredicate.ONLY_IN_AIR_PREDICATE,
                    false));

            // 33 fossil: NoneFeatureConfiguration, no draws. The pair lists are indexed together,
            // so fossil/spine_n pairs with fossil/spine_n_coal, exactly like the 20w14 arrays.
            //
            // M37: 26.3's own FossilFeature is replaced by PortFossilFeature for one user-visible
            // reasons (see docs/research/75-random-ores-fossils-chorus.md):
            //   1. vanilla takes its y from OCEAN_FLOOR_WG and then subtracts 15..24, so a random
            //      dimension's fossils can only ever sit deep underground; the port's feature keeps
            //      that rule for `fossilFloating=false` and otherwise draws a y anywhere in the build
            //      box, which is what makes a skeleton hang in the sky of a floating/wild dimension;
            //   2. the paired *_coal overlay template is solid coal_ore, and 26.3 has no rule that
            //      turns it into another ore (vanilla reaches deepslate diamond through the
            //      `fossil_diamonds` processor list only), so the overlay is generated with a
            //      randomly drawn ore from OrePalette.POOL when `fossilRandomOres` is on.
            // The draw sequence is identical to the vanilla feature (NoneFeatureConfiguration), so
            // every other feature of the chunk keeps its position in the random stream.
            case 33 -> ctx.of(PortFossilFeature.legacy(
                    PortFossilFeature.floatingEnabled(),
                    PortFossilFeature.diamondsEnabled()));

            // 34 huge_red_mushroom: the shared HugeMushroomFeatureConfiguration.random draws.
            case 34 -> {
                int foliageRadius = drawHugeMushroomParts(ctx);
                yield ctx.of(new HugeRedMushroomFeature(
                        RED_MUSHROOM_CAP, MUSHROOM_STEM, foliageRadius, MUSHROOM_GROUND));
            }

            // 35 huge_brown_mushroom: same draws, vanilla brown cap.
            case 35 -> {
                int foliageRadius = drawHugeMushroomParts(ctx);
                yield ctx.of(new HugeBrownMushroomFeature(
                        BROWN_MUSHROOM_CAP, MUSHROOM_STEM, foliageRadius, MUSHROOM_GROUND));
            }

            default -> null;
        };
    }

    /**
     * {@code SpringConfiguration#random} (20w14:
     * {@code SpringConfiguration.java:63-71}) consumed exactly five kinds of value, in this order:
     *
     * <ol>
     *   <li>{@code Registry.FLUID.getRandom(random)} - one draw over the five 1.16 fluid entries,
     *       in registry order {@code empty}, {@code flowing_water}, {@code water},
     *       {@code flowing_lava}, {@code lava} ({@code Fluids.java:7-11});</li>
     *   <li>{@code nextInt(5)} - {@code requiresBlockBelow = (value == 0)};</li>
     *   <li>{@code nextInt(5)} - {@code rockCount};</li>
     *   <li>{@code nextInt(5)} - {@code holeCount};</li>
     *   <li>{@code Util.randomObjectStream(random, 10, Registry.BLOCK)} -
     *       {@code nextInt(10)} then that many {@code Registry.BLOCK.getRandom} picks.</li>
     * </ol>
     *
     * <p>The port draws the same values and uses them all. The first is folded to a source fluid:
     * entries 0-2 (empty / flowing water / water) become water, entries 3-4 (flowing lava / lava)
     * become lava. Because the valid-block set is drawn from the whole block registry - exactly as
     * in 20w14 - most springs never find exactly the drawn number of matching neighbours and do not
     * place; that rarity is the original behaviour, not a bug.
     */
    private static PlacedFeature spring(DrawContext ctx) {
        FluidState fluid = ctx.random().nextInt(5) < 3
                ? Fluids.WATER.defaultFluidState()
                : Fluids.LAVA.defaultFluidState();
        boolean requiresBlockBelow = ctx.random().nextInt(5) == 0;
        int rockCount = ctx.random().nextInt(5);
        int holeCount = ctx.random().nextInt(5);

        int count = ctx.random().nextInt(10);
        List<Holder<Block>> validBlocks = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            // Registry#getRandom returns the bound registry holder - the same Holder.Reference
            // BlockState#typeHolder() gives SpringFeature#place, which compares by identity via
            // BlockState#is(HolderSet). Holder.direct wrappers would never match.
            BuiltInRegistries.BLOCK.getRandom(ctx.random()).ifPresent(validBlocks::add);
        }

        return ctx.of(new SpringFeature(fluid, requiresBlockBelow, rockCount, holeCount,
                HolderSet.direct(validBlocks)));
    }

    /**
     * {@code HugeMushroomFeatureConfiguration#random} (20w14:
     * {@code HugeMushroomFeatureConfiguration.java:66-68}) drew, in order: a cap provider
     * ({@code BlockStateProvider.random(random, CAPS)}, where {@code CAPS} is every block with the
     * huge-mushroom face properties), a stem provider ({@code BlockStateProvider.random(random)})
     * and {@code nextInt(15)} for {@code foliage_radius}.
     *
     * <p>Both providers are still drawn so the stream stays shaped like the original, but the
     * feature itself is built from {@link #RED_MUSHROOM_CAP} / {@link #BROWN_MUSHROOM_CAP} and
     * {@link #MUSHROOM_STEM} (see the field javadoc).
     *
     * @return the 0..14 foliage radius
     */
    private static int drawHugeMushroomParts(DrawContext ctx) {
        ctx.safeState();                        // cap provider draw
        ctx.safeState();                        // stem provider draw
        return ctx.random().nextInt(15);        // foliage_radius
    }
}
