package net.jhjack.infinity.worldgen.random.palette;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import net.jhjack.infinity.worldgen.random.DrawContext;
import net.jhjack.infinity.worldgen.random.PaletteGroup;
import net.minecraft.core.Holder;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.SimpleBlockFeature;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import net.minecraft.world.level.levelgen.feature.featuresize.FeatureSize;
import net.minecraft.world.level.levelgen.feature.featuresize.ThreeLayersFeatureSize;
import net.minecraft.world.level.levelgen.feature.featuresize.TwoLayersFeatureSize;
import net.minecraft.world.level.levelgen.feature.foliageplacers.AcaciaFoliagePlacer;
import net.minecraft.world.level.levelgen.feature.foliageplacers.BlobFoliagePlacer;
import net.minecraft.world.level.levelgen.feature.foliageplacers.BushFoliagePlacer;
import net.minecraft.world.level.levelgen.feature.foliageplacers.DarkOakFoliagePlacer;
import net.minecraft.world.level.levelgen.feature.foliageplacers.FancyFoliagePlacer;
import net.minecraft.world.level.levelgen.feature.foliageplacers.FoliagePlacer;
import net.minecraft.world.level.levelgen.feature.foliageplacers.MegaJungleFoliagePlacer;
import net.minecraft.world.level.levelgen.feature.foliageplacers.MegaPineFoliagePlacer;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.levelgen.feature.trunkplacers.DarkOakTrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.FancyTrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.ForkingTrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.GiantTrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.MegaJungleTrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.StraightTrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.TrunkPlacer;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
import net.minecraft.world.level.levelgen.placement.OffsetPlacement;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/**
 * Indices 18–26: the nine tree features and the two vegetation patches.
 *
 * <pre>
 * 18 normal_tree        straight trunk oak-like
 * 19 acacia_tree        acacia
 * 20 fancy_tree         large oak
 * 21 jungle_ground_bush bush
 * 22 dark_oak_tree      dark oak (2x2)
 * 23 mega_jungle_tree   mega jungle
 * 24 mega_spruce_tree   mega spruce
 * 25 flower             patch of one flower state
 * 26 random_patch       patch of one random state
 * </pre>
 *
 * <p>20w14 draws the trunk and the leaves through {@code BlockStateProvider#random}, so a random
 * dimension really can have diamond-block trunks with stained-glass leaves; the port keeps that by
 * drawing one provider per tree and handing it to 26.3's {@code TreeFeature}.
 *
 * <p>20w14's shape was <em>also</em> random ({@code SmallTreeConfiguration#random} picked a random
 * {@code FoliagePlacerType}), so each index below is a fixed vanilla template of the same family
 * rather than a faithful replay of the original's lottery; the trunk/foliage <em>blocks</em>, which
 * are what the random dimensions are remembered for, are still drawn per tree.
 *
 * <p><b>Signatures.</b> Every 26.3 type used here was checked with
 * {@code javap -classpath minecraft-merged.jar (Fabric Loom cache)}:
 *
 * <pre>
 * TreeFeature(Holder&lt;BlockStateProvider&gt;, TrunkPlacer, Holder&lt;BlockStateProvider&gt;, FoliagePlacer,
 *             Optional&lt;RootPlacer&gt;, FeatureSize, List&lt;TreeDecorator&gt;, boolean,
 *             Holder&lt;BlockStateProvider&gt;)
 * StraightTrunkPlacer(int, int, int)          ForkingTrunkPlacer(int, int, int)
 * FancyTrunkPlacer(int, int, int)             GiantTrunkPlacer(int, int, int)
 * MegaJungleTrunkPlacer(int, int, int)        DarkOakTrunkPlacer(int, int, int)
 * BlobFoliagePlacer(IntProvider, IntProvider, int)      BushFoliagePlacer(IntProvider, IntProvider, int)
 * FancyFoliagePlacer(IntProvider, IntProvider, int)     MegaJungleFoliagePlacer(IntProvider, IntProvider, int)
 * MegaPineFoliagePlacer(IntProvider, IntProvider, IntProvider)
 * AcaciaFoliagePlacer(IntProvider, IntProvider)         DarkOakFoliagePlacer(IntProvider, IntProvider)
 * TwoLayersFeatureSize(int, int, int)                   TwoLayersFeatureSize(int, int, int, OptionalInt)
 * ThreeLayersFeatureSize(int, int, int, int, int, OptionalInt)
 * ConstantInt.of(int)                                   UniformInt.of(int, int)
 * SimpleStateProvider(BlockState)                       Holder.direct(T)
 * BlockStateProvider.holderOf(Block)                    SimpleBlockFeature(BlockStateProvider)
 * PlacedFeature(Holder&lt;Feature&gt;, List&lt;PlacementModifier&gt;)
 * CountPlacement.of(int)                                OffsetPlacement.ofTriangle(int, int)
 * </pre>
 */
public final class TreesGroup implements PaletteGroup {

    /**
     * {@code RandomPatchConfiguration#random} attempt count. The original 20w14a bytecode is
     * {@code random.nextInt(50)} (0..49); the brief for this file asks for {@code 1 + nextInt(49)}
     * (1..49), which is the same single draw and only drops the "nothing at all" case.
     */
    private static final int PATCH_TRIES = 49;

    /** {@code RandomPatchConfiguration#random}: horizontal spread of one attempt (triangle). */
    private static final int PATCH_SPREAD_XZ = 7;

    /** {@code RandomPatchConfiguration#random}: vertical spread of one attempt (triangle). */
    private static final int PATCH_SPREAD_Y = 3;

    @Override
    public PlacedFeature create(int index, DrawContext ctx) {
        return switch (index) {
            // 18 normal_tree — vanilla oak: straight_trunk_placer + blob_foliage_placer.
            case 18 -> tree(ctx,
                    // javap: public StraightTrunkPlacer(int, int, int)
                    new StraightTrunkPlacer(4, 2, 0),
                    // javap: public BlobFoliagePlacer(IntProvider, IntProvider, int)
                    new BlobFoliagePlacer(ConstantInt.of(2), ConstantInt.of(0), 3),
                    // javap: public TwoLayersFeatureSize(int, int, int)
                    new TwoLayersFeatureSize(1, 0, 1),
                    true);

            // 19 acacia_tree — vanilla acacia: forking_trunk_placer + acacia_foliage_placer.
            case 19 -> tree(ctx,
                    // javap: public ForkingTrunkPlacer(int, int, int)
                    new ForkingTrunkPlacer(5, 2, 2),
                    // javap: public AcaciaFoliagePlacer(IntProvider, IntProvider)
                    new AcaciaFoliagePlacer(ConstantInt.of(2), ConstantInt.of(0)),
                    new TwoLayersFeatureSize(1, 0, 2),
                    true);

            // 20 fancy_tree — vanilla fancy_oak: fancy_trunk_placer + fancy_foliage_placer, with
            // the fancy minimum size (limit 0, upper 0, min_clipped_height 4).
            case 20 -> tree(ctx,
                    // javap: public FancyTrunkPlacer(int, int, int)
                    new FancyTrunkPlacer(3, 11, 0),
                    // javap: public FancyFoliagePlacer(IntProvider, IntProvider, int)
                    new FancyFoliagePlacer(ConstantInt.of(2), ConstantInt.of(4), 4),
                    // javap: public TwoLayersFeatureSize(int, int, int, java.util.OptionalInt)
                    new TwoLayersFeatureSize(0, 0, 0, OptionalInt.of(4)),
                    true);

            // 21 jungle_ground_bush — vanilla jungle_bush: one log + a bush blob.
            case 21 -> tree(ctx,
                    new StraightTrunkPlacer(1, 0, 0),
                    // javap: public BushFoliagePlacer(IntProvider, IntProvider, int)
                    new BushFoliagePlacer(ConstantInt.of(2), ConstantInt.of(1), 2),
                    new TwoLayersFeatureSize(0, 0, 0),
                    false);

            // 22 dark_oak_tree — vanilla dark_oak: the 2x2 trunk is implicit in the placer, the
            // three-layer size is what lets the canopy spread (limit 1, upper limit 1, upper 2).
            case 22 -> tree(ctx,
                    // javap: public DarkOakTrunkPlacer(int, int, int)
                    new DarkOakTrunkPlacer(6, 2, 1),
                    // javap: public DarkOakFoliagePlacer(IntProvider, IntProvider)
                    new DarkOakFoliagePlacer(ConstantInt.of(0), ConstantInt.of(0)),
                    // javap: public ThreeLayersFeatureSize(int, int, int, int, int, OptionalInt)
                    new ThreeLayersFeatureSize(1, 1, 0, 1, 2, OptionalInt.empty()),
                    true);

            // 23 mega_jungle_tree — vanilla mega_jungle_tree (the foliage type's registry key is
            // minecraft:jungle_foliage_placer, not mega_jungle_foliage_placer).
            case 23 -> tree(ctx,
                    // javap: public MegaJungleTrunkPlacer(int, int, int)
                    new MegaJungleTrunkPlacer(10, 2, 19),
                    // javap: public MegaJungleFoliagePlacer(IntProvider, IntProvider, int)
                    new MegaJungleFoliagePlacer(ConstantInt.of(2), ConstantInt.of(0), 2),
                    new TwoLayersFeatureSize(1, 1, 2),
                    false);

            // 24 mega_spruce_tree — vanilla mega_spruce: giant 2x2 trunk + the mega-pine crown.
            // (PineFoliagePlacer is the small "pine" cone and cannot cover a 13..29-high 2x2 trunk;
            // 26.3's mega_spruce.json uses exactly this pair, crown_height 13..17.)
            case 24 -> tree(ctx,
                    // javap: public GiantTrunkPlacer(int, int, int)
                    new GiantTrunkPlacer(13, 2, 14),
                    // javap: public MegaPineFoliagePlacer(IntProvider, IntProvider, IntProvider)
                    new MegaPineFoliagePlacer(ConstantInt.of(0), ConstantInt.of(0),
                            UniformInt.of(13, 17)),
                    new TwoLayersFeatureSize(1, 1, 2),
                    false);

            // 25 flower / 26 random_patch — both were RandomPatchFeature in 20w14 and both drew
            // one BlockStateProvider + one nextInt(50) attempt count, so they are the same port
            // here (see PATCH_TRIES for the 1 + nextInt(49) form the brief asks for).
            case 25, 26 -> patch(ctx);

            default -> null;
        };
    }

    /**
     * One 20w14 tree: a randomly drawn trunk block, a randomly drawn leaf block, and the given
     * vanilla trunk/foliage/size template.
     *
     * <p>The two {@code safeState()} draws are the 20w14 semantics worth preserving —
     * {@code TreeConfiguration#random} called {@code BlockStateProvider#random} for the trunk and
     * for the leaves, and {@code TrunkPlacer#placeLog} / {@code FoliagePlacer#tryPlaceLeaf} resolve
     * the provider once per placed block in 26.3 as well, so one state per provider still gives a
     * tree of e.g. diamond blocks rather than a tree of mixed blocks. Never air
     * ({@link DrawContext#safeState()} already substitutes stone).
     */
    private static PlacedFeature tree(DrawContext ctx, TrunkPlacer trunkPlacer,
                                      FoliagePlacer foliagePlacer, FeatureSize minimumSize,
                                      boolean ignoreVines) {
        BlockState trunkState = net.jhjack.infinity.worldgen.shape.ShapeMaterial
                .solidFallback(ctx.safeState());
        BlockState foliageState = net.jhjack.infinity.worldgen.shape.ShapeMaterial
                .foliageFallback(ctx.safeState());

        // javap: public static <T> Holder<T> Holder.direct(T)
        // javap: public SimpleStateProvider(BlockState)
        Holder<BlockStateProvider> trunk = Holder.direct(new SimpleStateProvider(trunkState));
        Holder<BlockStateProvider> foliage = Holder.direct(new SimpleStateProvider(foliageState));

        // javap: public TreeFeature(Holder<BlockStateProvider>, TrunkPlacer,
        //                           Holder<BlockStateProvider>, FoliagePlacer,
        //                           Optional<RootPlacer>, FeatureSize, List<TreeDecorator>,
        //                           boolean, Holder<BlockStateProvider>)
        // javap: public static Holder<BlockStateProvider> BlockStateProvider.holderOf(Block)
        TreeFeature feature = new TreeFeature(
                trunk,
                trunkPlacer,
                foliage,
                foliagePlacer,
                Optional.empty(),
                minimumSize,
                List.of(),
                ignoreVines,
                BlockStateProvider.holderOf(Blocks.DIRT));
        return ctx.of(feature);
    }

    /**
     * 20w14's {@code RandomPatchConfiguration}: one sampled state, {@code 1 + nextInt(49)} attempts,
     * each attempt offset by a triangle spread of ±7 horizontally and ±3 vertically.
     *
     * <p>26.3 has no {@code RandomPatchFeature} and no feature configuration at all, so the count
     * and the spread move to placement modifiers, which run <em>after</em> the decorator placement
     * that {@code DrawContext} prepends (count → in-square → heightmap), exactly like the original
     * feature's {@code tries} × {@code xspread/yspread/zspread} loop.
     */
    private static PlacedFeature patch(DrawContext ctx) {
        // M27.2: this is a bulk-repeat site (1 + nextInt(49) attempts, and the outer decorator can
        // multiply the whole feature again), so a patch of glass panes / flower pots is hundreds of
        // uncullable models per chunk (the measured dim 2 had 992 542 glass panes, 255 per chunk).
        // The draw itself is unchanged (still exactly one safeState() call, no extra RNG):
        // foliageFallback keeps leaves and fluids and maps every other model-heavy state to the
        // same deterministic opaque fallback the shape/bulk/surface paths use.
        BlockState state = net.jhjack.infinity.worldgen.shape.ShapeMaterial
                .foliageFallback(ctx.safeState());
        int tries = 1 + ctx.random().nextInt(PATCH_TRIES);

        // javap: public SimpleBlockFeature(BlockStateProvider)
        PlacedFeature single = ctx.of(new SimpleBlockFeature(new SimpleStateProvider(state)));

        // javap: public static CountPlacement of(int)
        // javap: public static OffsetPlacement ofTriangle(int, int)  (x/z triangle(maxXZ), y triangle(maxY))
        return new PlacedFeature(single.feature(), List.of(
                CountPlacement.of(tries),
                OffsetPlacement.ofTriangle(PATCH_SPREAD_XZ, PATCH_SPREAD_Y)));
    }
}
