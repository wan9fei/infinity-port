package net.jhjack.infinity.worldgen.random.palette;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.worldgen.ContentTuning;
import net.jhjack.infinity.worldgen.RandomFeatureFactory;
import net.jhjack.infinity.worldgen.feature.BasaltCoralPalettes;
import net.jhjack.infinity.worldgen.feature.PortHugeFungusFeature;
import net.jhjack.infinity.worldgen.feature.glyph.CharFeature;
import net.jhjack.infinity.worldgen.random.DrawContext;
import net.jhjack.infinity.worldgen.random.FeaturePalette;
import net.jhjack.infinity.worldgen.random.PaletteGroup;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.feature.BambooFeature;
import net.minecraft.world.level.levelgen.feature.ChorusPlantFeature;
import net.minecraft.world.level.levelgen.feature.CoralClawFeature;
import net.minecraft.world.level.levelgen.feature.CoralTreeFeature;
import net.minecraft.world.level.levelgen.feature.RandomBooleanSelectorFeature;
import net.minecraft.world.level.levelgen.feature.RandomSelectorFeature;
import net.minecraft.world.level.levelgen.feature.ScatteredOreFeature;
import net.minecraft.world.level.levelgen.feature.SimpleRandomSelectorFeature;
import net.minecraft.world.level.levelgen.feature.SimpleBlockFeature;
import net.minecraft.world.level.levelgen.feature.WeightedPlacedFeature;
import net.minecraft.world.level.levelgen.feature.WeightedRandomSelectorFeature;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.levelgen.placement.BlockPredicateFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.templatesystem.AlwaysTrueTest;
import net.minecraft.world.level.material.Fluids;

/**
 * Indices 17, 51–62 and 66–74: aquatic decoration, nether vegetation, the selector family and the
 * two port-only features ({@code shape}, {@code char}).
 *
 * <p>See {@link PaletteGroup} for the contract. All positions come from the decorator pipeline
 * ({@code DecoratorPalette}); this class only decides <i>what</i> is placed.
 */
public final class MiscGroup implements PaletteGroup {

    /** 1.16 coral blocks the tree/claw features could pick from. */
    private static final List<BlockState> CORAL_BLOCKS = List.of(
            Blocks.TUBE_CORAL_BLOCK.defaultBlockState(),
            Blocks.BRAIN_CORAL_BLOCK.defaultBlockState(),
            Blocks.BUBBLE_CORAL_BLOCK.defaultBlockState(),
            Blocks.FIRE_CORAL_BLOCK.defaultBlockState(),
            Blocks.HORN_CORAL_BLOCK.defaultBlockState());

    @Override
    public PlacedFeature create(int index, DrawContext ctx) {
        return switch (index) {
            case 17 -> FeaturePalette.noOp(ctx);              // no_op

            // 51 seagrass: count = nextInt(20), tall = nextDouble() / 2.
            case 51 -> {
                int count = ctx.random().nextInt(20);
                double tall = ctx.random().nextDouble() / 2.0;
                BlockState state = (tall > 0.3 ? Blocks.TALL_SEAGRASS : Blocks.SEAGRASS)
                        .defaultBlockState();
                yield water(ctx.of(new SimpleBlockFeature(new SimpleStateProvider(state))));
            }

            // 52 kelp: the original is a kelp column, but kelp is deliberately not generated in the
            // port: breaking one kelp plant updates the whole stem, which the user identified as a
            // lag source in random dimensions. The palette keeps the column *shape* with a random
            // material and a shorter 2..3 height; RandomColumns also filters kelp out of every other
            // column, so no palette entry can place kelp through BlockColumnFeature.
            case 52 -> ctx.of(RandomColumns.column(ctx, 2, 3));

            // 53 coral_tree: a small coral tree, driven by a child block feature.
            // M39: the child block provider now places random decorative blocks (single material for
            // the whole tree by default) instead of one of the five vanilla coral blocks; see
            // ContentTuning / BasaltCoralPalettes and docs/research/92-spawn-and-decorative-replacement.md.
            case 53 -> ctx.of(new CoralTreeFeature(Holder.direct(
                    ctx.of(new SimpleBlockFeature(coralProvider(ctx))))));

            // 54 coral_mushroom: 26.3 has no class; closest visual is a coral block cluster.
            case 54 -> ctx.of(new SimpleBlockFeature(coralProvider(ctx)));

            // 55 coral_claw: the claw feature, also driven by a child block feature.
            case 55 -> ctx.of(new CoralClawFeature(Holder.direct(
                    ctx.of(new SimpleBlockFeature(coralProvider(ctx))))));

            // 56 sea_pickle: nextInt(30) pickles, only in water.
            case 56 -> {
                ctx.random().nextInt(30);
                yield water(ctx.of(new SimpleBlockFeature(
                        new SimpleStateProvider(Blocks.SEA_PICKLE.defaultBlockState()))));
            }

            // 57 simple_block: one random state, plus the original's three block whitelists.
            // The state is a bulkState: the decorator can repeat this single block up to dozens of
            // times per chunk, so a pane/wall/flower-pot draw must not become hundreds of models.
            case 57 -> {
                BlockState state = ctx.bulkState();
                drawBlockWhitelists(ctx);
                yield ctx.of(new SimpleBlockFeature(new SimpleStateProvider(state)));
            }

            // 58 bamboo: probability = nextFloat() / 2.
            case 58 -> ctx.of(new BambooFeature(ctx.random().nextFloat() / 2.0F));

            // 59 huge_fungus: the nether's two huge-fungus silhouettes with 20w14's random states.
            // 26.3's HugeFungusFeature only accepts one exact valid-base block, which a random
            // dimension never provides (index 59 was effectively dead); PortHugeFungusFeature
            // accepts any solid floor and keeps vanilla's 4..13 stem / blob hat / decor shape.
            case 59 -> {
                BlockState stem = net.jhjack.infinity.worldgen.shape.ShapeMaterial
                        .solidFallback(ctx.safeState());
                BlockState hat = net.jhjack.infinity.worldgen.shape.ShapeMaterial
                        .solidFallback(ctx.safeState());
                BlockState decor = net.jhjack.infinity.worldgen.shape.ShapeMaterial
                        .solidFallback(ctx.safeState());
                // 20w14's huge fungus draws four random states; the port keeps that but biases half
                // of the draws to the real crimson/warped families so the nether look actually shows
                // up (the user asked for crimson and warped "trees" to be visible).
                int family = ctx.random().nextInt(4);
                boolean warped = ctx.random().nextBoolean();    // crimson-like or warped-like dome
                if (family == 0) {
                    stem = Blocks.CRIMSON_STEM.defaultBlockState();
                    hat = Blocks.NETHER_WART_BLOCK.defaultBlockState();
                    decor = Blocks.SHROOMLIGHT.defaultBlockState();
                    warped = false;
                } else if (family == 1) {
                    stem = Blocks.WARPED_STEM.defaultBlockState();
                    hat = Blocks.WARPED_WART_BLOCK.defaultBlockState();
                    decor = Blocks.SHROOMLIGHT.defaultBlockState();
                    warped = true;
                }
                yield ctx.of(new PortHugeFungusFeature(stem, hat, decor, warped));
            }

            // 60 nether_forest_vegetation: one random state on the ground.
            case 60 -> ctx.of(new SimpleBlockFeature(
                    new SimpleStateProvider(ctx.bulkState())));

            // 61 weeping_vines: the user's 20w14 observation is a short column of random states,
            //   not a fixed vine; use the draw's safeState instead of WEEPING_VINES_PLANT.
            //   Direction stays UP on purpose — see RandomColumns: the surface decorators put the
            //   origin in the air above the ground, so Direction.DOWN would be truncated at the
            //   first ground block (and could leave the world at y=-64), while the random material
            //   makes the vine-specific hanging orientation cosmetic anyway.
            case 61 -> ctx.of(RandomColumns.column(ctx, 2, 4));

            // 62 twisting_vines: climbs upward; same random-material/2..4 treatment as 61.
            case 62 -> ctx.of(RandomColumns.column(ctx, 2, 4));

            // 66 no_surface_ore: like ore, but the vein may touch air.
            case 66 -> {
                int size = ctx.random().nextInt(15);
                BlockState state = ctx.safeState();
                yield ctx.of(new ScatteredOreFeature(AlwaysTrueTest.INSTANCE, state, size, 0.5F));
            }

            // 67 random_random_selector: 1..9 weighted child features.
            case 67 -> {
                int count = 1 + ctx.random().nextInt(9);
                List<Weighted<Holder<PlacedFeature>>> children = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    children.add(new Weighted<>(Holder.direct(ctx.drawConfigured()),
                            1 + ctx.random().nextInt(9)));
                }
                yield ctx.of(new WeightedRandomSelectorFeature(WeightedList.of(children)));
            }

            // 68 random_selector: 0..9 weighted children plus a default.
            case 68 -> {
                int count = ctx.random().nextInt(10);
                List<WeightedPlacedFeature> children = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    float weight = ctx.random().nextFloat();
                    children.add(new WeightedPlacedFeature(Holder.direct(ctx.drawConfigured()),
                            weight <= 0.0F ? 1.0F : weight));
                }
                yield ctx.of(new RandomSelectorFeature(List.copyOf(children),
                        Holder.direct(ctx.drawConfigured())));
            }

            // 69 simple_random_selector: 1..9 children, uniform pick.
            case 69 -> {
                int count = 1 + ctx.random().nextInt(9);
                List<Holder<PlacedFeature>> children = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    children.add(Holder.direct(ctx.drawConfigured()));
                }
                yield ctx.of(new SimpleRandomSelectorFeature(HolderSet.direct(children)));
            }

            // 70 random_boolean_selector: two children, 50/50.
            case 70 -> ctx.of(new RandomBooleanSelectorFeature(
                    Holder.direct(ctx.drawConfigured()), Holder.direct(ctx.drawConfigured())));

            // 71 decorated / 72 decorated_flower: a child feature with its own decorator.
            case 71, 72 -> ctx.drawDecorated();

            // 73 shape: 20w14's geometric shape feature (port implementation).
            case 73 -> ctx.of(RandomFeatureFactory.randomShape(ctx.random()));

            // 74 char: 20w14's 8x8 glyph feature (port implementation).
            case 74 -> ctx.of(RandomFeatureFactory.randomChar(ctx.random()));

            default -> null;
        };
    }

    /** A coral block state, mirroring {@code CoralFeature}'s random pick. */
    private static BlockState randomCoral(DrawContext ctx) {
        return CORAL_BLOCKS.get(ctx.random().nextInt(CORAL_BLOCKS.size()));
    }

    /**
     * The M39 provider of one coral palette draw: random decorative blocks when
     * {@code decor.coralRandom} is on (the default), else the pre-M39 vanilla coral behaviour.
     *
     * <p>The vanilla coral draw is consumed <b>first</b> in both branches, so the 20w14 per-draw RNG
     * stream keeps its original shape; the extra {@code nextLong()} + palette build happens on the
     * draw's private stream, which cannot shift any other draw (see {@link DrawContext}).
     *
     * <p>The palette decision is baked here (single-colour default), so every placement of this
     * palette entry in every chunk places the same block — "整体单色", deterministic per biome draw.
     */
    private static BlockStateProvider coralProvider(DrawContext ctx) {
        BlockState vanilla = randomCoral(ctx);
        if (!ContentTuning.coralRandom()) {
            return new SimpleStateProvider(vanilla);
        }
        long seed = ctx.random().nextLong();
        return BasaltCoralPalettes.coralProvider(seed, vanilla);
    }

    /** Adds a water filter so aquatic states are only placed inside water. */
    private static PlacedFeature water(PlacedFeature feature) {
        List<PlacementModifier> modifiers = new ArrayList<>(feature.placement());
        modifiers.add(BlockPredicateFilter.forPredicate(BlockPredicate.matchesFluids(Fluids.WATER)));
        return new PlacedFeature(feature.feature(), List.copyOf(modifiers));
    }

    /**
     * {@code Feature.SIMPLE_BLOCK#random} also draws three {@code randomObjectStream(20, BLOCK)}
     * whitelists (place on / in / under). The port does not use them, but consumes the same values so
     * the draw stays shaped like the original.
     */
    private static void drawBlockWhitelists(DrawContext ctx) {
        for (int i = 0; i < 3; i++) {
            int count = ctx.random().nextInt(20);
            for (int k = 0; k < count; k++) {
                ctx.random().nextInt(1024);
            }
        }
    }

    /** Unused helper kept for symmetry with the other groups. */
    private static CharFeature unused() {
        return null;
    }
}
