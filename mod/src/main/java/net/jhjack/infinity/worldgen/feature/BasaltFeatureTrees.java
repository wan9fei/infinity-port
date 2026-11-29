package net.jhjack.infinity.worldgen.feature;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.random.WeightedList;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.VerticalAnchor;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.OverlayFeature;
import net.minecraft.world.level.levelgen.feature.ProjectedRandomPatchySquare;
import net.minecraft.world.level.levelgen.feature.SingleBlockPillarFeature;
import net.minecraft.world.level.levelgen.feature.SimpleBlockFeature;
import net.minecraft.world.level.levelgen.feature.SteppedColumnClusterFeature;
import net.minecraft.world.level.levelgen.feature.WeightedRandomSelectorFeature;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.RuleBasedStateProvider;
import net.minecraft.world.level.levelgen.placement.OffsetPlacement;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.RarityFilter;

/**
 * Code-level copies of the two 26.3 vanilla basalt feature trees, with their block providers
 * replaced by {@link RandomPaletteProvider} (M39 "玄武岩随机方块替换").
 *
 * <h2>Why a hand-built copy instead of a codec round-trip</h2>
 *
 * <p>The out-of-the-box path the research note proposes is "encode the vanilla feature, rewrite the
 * {@code block}/{@code to_place} nodes, decode it back". That needs a {@code RegistryOps} (the trees
 * carry {@code HolderSet}s: the {@code #minecraft:air} predicate, the
 * {@code #minecraft:cannot_place_basalt_pillar_on} block tag), and {@code ModernFeatures.resolve}
 * only receives the {@code PLACED_FEATURE} registry. The two JSON files are <b>fixed vanilla data</b>
 * with a small, fully understood shape (below), and every constructor involved is a public record,
 * so an explicit copy is both cheaper and easier to verify: it preserves the parameters literally and
 * the only change is the block provider. The trade-off is drift if a future 26.3.x data pack changes
 * these two JSONs; the research note lists that as a known risk (the port targets the pinned 26.3
 * build).
 *
 * <h2>What is copied</h2>
 *
 * <ul>
 *   <li>{@code data/minecraft/worldgen/feature/basalt_pillar.json} = {@code overlay} of
 *       <ol>
 *         <li>one {@code single_block_pillar} (air-replace, direction down, chance 1.0) whose
 *             {@code cap_feature} is an {@code overlay} of one {@code projected_random_patchy_square}
 *             (size 3, projection height 3, offset y -1) and four {@code simple_block}s
 *             (rarity 2, offsets ±1 x/z), with the square's {@code rule_based} provider's
 *             "then" block replaced;</li>
 *         <li>four {@code single_block_pillar}s (air-replace, direction down, chance 0.9) at
 *             offsets ±1 x/z.</li>
 *       </ol></li>
 *   <li>{@code data/minecraft/worldgen/feature/large_basalt_columns.json} =
 *       {@code weighted_random_selector} of two {@code stepped_column_cluster}s with weights 9/1,
 *       the vanilla cluster reaches/counts/reaches/heights and the vanilla
 *       {@code continue_through}/{@code can_replace}/{@code cannot_place_on} predicates.</li>
 * </ul>
 *
 * <p>Every {@code block}/{@code to_place}/{@code then} provider is <b>one</b> shared
 * {@link RandomPaletteProvider} instance, so the whole feature is one material in {@code single}
 * mode and per-block random in {@code multi}/{@code dyed} mode.
 */
public final class BasaltFeatureTrees {

    /** Curated id of the soul-sand-valley basalt pillar. */
    public static final String BASALT_PILLAR = "basalt_pillar";

    /** Curated id of the basalt-deltas large basalt columns. */
    public static final String LARGE_BASALT_COLUMNS = "large_basalt_columns";

    /** The ids this class can rebuild, in canonical order. */
    public static final List<String> IDS = List.of(BASALT_PILLAR, LARGE_BASALT_COLUMNS);

    /** The {@code #minecraft:cannot_place_basalt_pillar_on} contents, as a tag fallback. */
    private static final List<Block> CANNOT_PLACE_ON_FALLBACK = List.of(
            Blocks.LAVA, Blocks.BEDROCK, Blocks.MAGMA_BLOCK, Blocks.SOUL_SAND, Blocks.NETHER_BRICKS,
            Blocks.NETHER_BRICK_FENCE, Blocks.NETHER_BRICK_STAIRS, Blocks.NETHER_WART, Blocks.CHEST,
            Blocks.SPAWNER);

    private BasaltFeatureTrees() {}

    /** {@code true} when {@code curatedId} (bare or {@code minecraft:}-prefixed) is rebuilt here. */
    public static boolean supports(String curatedId) {
        return normalize(curatedId) != null;
    }

    /**
     * The rebuilt placed feature of one basalt curated id.
     *
     * @param curatedId         {@link #BASALT_PILLAR} or {@link #LARGE_BASALT_COLUMNS} (bare form)
     * @param placement         the vanilla placement modifiers (copied from the registry's
     *                          {@code PlacedFeature}; the rebuild only changes the configured feature)
     * @param seed              stable per-dimension seed of the palette decision
     * @return the rebuilt placed feature (the caller wraps it in {@code Holder.direct})
     * @throws IllegalArgumentException for an unsupported id
     */
    public static PlacedFeature rebuild(String curatedId, List<PlacementModifier> placement, long seed) {
        String id = normalize(curatedId);
        if (id == null) {
            throw new IllegalArgumentException("not a rebuildable basalt feature: " + curatedId);
        }
        Holder<BlockStateProvider> block = Holder.direct(
                BasaltCoralPalettes.basaltProvider(seed, BasaltCoralPalettes.vanillaBasalt()));
        Feature feature = id.equals(BASALT_PILLAR)
                ? basaltPillar(block)
                : largeBasaltColumns(block);
        List<PlacementModifier> kept = placement == null ? List.of() : List.copyOf(placement);
        return new PlacedFeature(Holder.direct(feature), kept);
    }

    // ---------------------------------------------------------------------------------------
    // basalt_pillar.json
    // ---------------------------------------------------------------------------------------

    /** The {@code overlay} tree of {@code basalt_pillar}, block providers replaced. */
    private static Feature basaltPillar(Holder<BlockStateProvider> block) {
        BlockPredicate onlyAir = BlockPredicate.matchesTag(BlockTags.AIR);
        Direction direction = Direction.DOWN;

        // The cap feature: the projected_random_patchy_square keeps its rule ("only where the block
        // below is not air") but its "then" state is the random provider instead of basalt.
        Holder<BlockStateProvider> capRule = Holder.direct(
                RuleBasedStateProvider.ifTrueThenProvide(
                        BlockPredicate.not(BlockPredicate.matchesTag(new Vec3i(0, -1, 0), BlockTags.AIR)),
                        block.value()));
        PlacedFeature patchy = placed(
                new ProjectedRandomPatchySquare(capRule, BlockPredicate.matchesTag(BlockTags.AIR),
                        ConstantInt.of(3), 3),
                List.of(OffsetPlacement.of(0, -1, 0)));

        List<Holder<PlacedFeature>> capChildren = new ArrayList<>(5);
        capChildren.add(Holder.direct(patchy));
        capChildren.add(simpleBlocksAt(block, 1, 0, 0));
        capChildren.add(simpleBlocksAt(block, -1, 0, 0));
        capChildren.add(simpleBlocksAt(block, 0, 0, 1));
        capChildren.add(simpleBlocksAt(block, 0, 0, -1));
        Feature capOverlay = new OverlayFeature(HolderSet.direct(capChildren));
        Holder<PlacedFeature> cap = Holder.direct(
                new PlacedFeature(Holder.direct(capOverlay), List.of()));

        // The first child: the capped central pillar (chance_to_continue omitted in the JSON = 1.0).
        SingleBlockPillarFeature centre = new SingleBlockPillarFeature(
                block, onlyAir, direction, 1.0F, Optional.of(cap));

        List<Holder<PlacedFeature>> children = new ArrayList<>(5);
        children.add(Holder.direct(new PlacedFeature(Holder.direct(centre), List.of())));
        children.add(offsetPillar(block, onlyAir, 1, 0, 0));
        children.add(offsetPillar(block, onlyAir, -1, 0, 0));
        children.add(offsetPillar(block, onlyAir, 0, 0, 1));
        children.add(offsetPillar(block, onlyAir, 0, 0, -1));

        return new OverlayFeature(HolderSet.direct(children));
    }

    /** One {@code simple_block} cap child of the {@code basalt_pillar} cap overlay. */
    private static Holder<PlacedFeature> simpleBlocksAt(Holder<BlockStateProvider> block,
                                                        int x, int y, int z) {
        PlacedFeature simple = placed(new SimpleBlockFeature(block),
                List.of(RarityFilter.onAverageOnceEvery(2), OffsetPlacement.of(x, y, z)));
        return Holder.direct(simple);
    }

    /** One of the four {@code single_block_pillar} side columns ({@code chance_to_continue: 0.9}). */
    private static Holder<PlacedFeature> offsetPillar(Holder<BlockStateProvider> block,
                                                       BlockPredicate onlyAir, int x, int y, int z) {
        SingleBlockPillarFeature pillar = new SingleBlockPillarFeature(
                block, onlyAir, Direction.DOWN, 0.9F);
        return Holder.direct(placed(pillar, List.of(OffsetPlacement.of(x, y, z))));
    }

    // ---------------------------------------------------------------------------------------
    // large_basalt_columns.json
    // ---------------------------------------------------------------------------------------

    /** The {@code weighted_random_selector} tree of {@code large_basalt_columns}. */
    private static Feature largeBasaltColumns(Holder<BlockStateProvider> block) {
        BlockPredicate air = BlockPredicate.matchesTag(BlockTags.AIR);
        BlockPredicate lavaBelowSeaLevel = BlockPredicate.allOf(
                BlockPredicate.matchesBlocks(Blocks.LAVA),
                BlockPredicate.heightRange(VerticalAnchor.aboveBottom(0),
                        VerticalAnchor.relativeToSeaLevel(0)));
        BlockPredicate canReplace = BlockPredicate.anyOf(air, lavaBelowSeaLevel);
        BlockPredicate continueThrough = BlockPredicate.matchesBlocks(Blocks.BASALT);
        HolderSet<Block> cannotPlaceOn = blockTag(BlockTags.CANNOT_PLACE_BASALT_PILLAR_ON,
                CANNOT_PLACE_ON_FALLBACK);
        UniformInt columnReach = UniformInt.of(2, 3);
        UniformInt height = UniformInt.of(5, 10);

        SteppedColumnClusterFeature wide = new SteppedColumnClusterFeature(
                block, continueThrough, canReplace, cannotPlaceOn,
                ConstantInt.of(5), ConstantInt.of(50), columnReach, height);
        SteppedColumnClusterFeature narrow = new SteppedColumnClusterFeature(
                block, continueThrough, canReplace, cannotPlaceOn,
                ConstantInt.of(8), ConstantInt.of(15), columnReach, height);

        List<Weighted<Holder<PlacedFeature>>> entries = List.of(
                new Weighted<>(Holder.direct(placed(wide, List.of())), 9),
                new Weighted<>(Holder.direct(placed(narrow, List.of())), 1));
        return new WeightedRandomSelectorFeature(WeightedList.of(entries));
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    private static PlacedFeature placed(Feature feature, List<PlacementModifier> placement) {
        return new PlacedFeature(Holder.direct(feature), List.copyOf(placement));
    }

    /** A block tag's bound {@code HolderSet}, or a literal direct set when the tag is unavailable. */
    private static HolderSet<Block> blockTag(TagKey<Block> tag, List<Block> fallback) {
        Optional<HolderSet.Named<Block>> bound = BuiltInRegistries.BLOCK.get(tag);
        if (bound.isPresent()) {
            return bound.get();
        }
        return HolderSet.direct(Block::builtInRegistryHolder, fallback);
    }

    /** Strips {@code minecraft:} so a curated id and a namespaced id compare equal. */
    private static String normalize(String id) {
        if (id == null) {
            return null;
        }
        String trimmed = id.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.startsWith("minecraft:")) {
            trimmed = trimmed.substring("minecraft:".length());
        }
        return IDS.contains(trimmed) ? trimmed : null;
    }
}
