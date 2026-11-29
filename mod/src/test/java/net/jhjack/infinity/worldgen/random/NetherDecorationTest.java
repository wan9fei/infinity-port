package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import net.jhjack.infinity.worldgen.feature.PortHugeFungusFeature;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.BlockColumnFeature;
import net.minecraft.world.level.levelgen.feature.HugeFungusFeature;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The two nether palette entries of 20w14 that never (or barely) appeared in a random dimension:
 *
 * <ul>
 *   <li>index 59 {@code huge_fungus} — now {@link PortHugeFungusFeature}, which only needs a solid
 *       floor, with the palette's random stem/hat/decor states and both silhouettes reachable;</li>
 *   <li>index 65 {@code basalt_pillar} — now a column of one random {@code safeState()} block
 *       instead of the fixed {@code minecraft:basalt}.</li>
 * </ul>
 *
 * <p>These are palette-draw tests: the exact feature built for a given seeded {@link DrawContext}.
 * The placement itself needs a live level and is covered by the pure layout tests in
 * {@code PortHugeFungusFeatureTest}.
 */
class NetherDecorationTest {

    private static boolean bootstrapped;

    /** The palette index of 20w14's {@code huge_fungus}. */
    private static final int HUGE_FUNGUS_INDEX = 59;

    /** The palette index of 20w14's {@code basalt_pillar}. */
    private static final int BASALT_PILLAR_INDEX = 65;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Index 59: huge fungus
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("index 59 is the solid-floor port fungus, never 26.3's exact-base feature")
    void hugeFungusIsThePortFeature() {
        for (long seed = 0; seed < 100; seed++) {
            RandomSource random = RandomSource.create(0x59_0000L + seed);
            PlacedFeature placed = FeaturePalette.create(HUGE_FUNGUS_INDEX,
                    new DrawContext(random, 1, 0));
            PortHugeFungusFeature fungus = assertInstanceOf(PortHugeFungusFeature.class,
                    placed.feature().value(),
                    "index 59 must build the port feature (seed " + seed + ")");
            assertFalse(placed.feature().value() instanceof HugeFungusFeature,
                    "the vanilla exact-base feature is the bug this port replaces");
            // The palette hands it three random states drawn from the same draw stream.
            assertNotNull(fungus.stemState(), "seed " + seed + " has no stem state");
            assertNotNull(fungus.hatState(), "seed " + seed + " has no hat state");
            assertNotNull(fungus.decorState(), "seed " + seed + " has no decor state");
            assertFalse(fungus.stemState().isAir(), "a stem must never be air");
            assertFalse(fungus.hatState().isAir(), "a hat must never be air");
            assertFalse(fungus.decorState().isAir(), "decor must never be air");
        }
    }

    @Test
    @DisplayName("both the crimson-like and the warped-like silhouette are drawn")
    void bothFungusVariantsAreReachable() {
        Set<Boolean> variants = new HashSet<>();
        Set<BlockState> stems = new HashSet<>();
        Set<BlockState> hats = new HashSet<>();
        for (long seed = 0; seed < 100; seed++) {
            PortHugeFungusFeature fungus = assertInstanceOf(PortHugeFungusFeature.class,
                    FeaturePalette.create(HUGE_FUNGUS_INDEX,
                            new DrawContext(RandomSource.create(0x59_0000L + seed), 1, 0))
                            .feature().value());
            variants.add(fungus.warped());
            stems.add(fungus.stemState());
            hats.add(fungus.hatState());
        }
        assertEquals(Set.of(Boolean.FALSE, Boolean.TRUE), variants,
                "20w14 has one huge-fungus entry for both nether species; both silhouettes must occur");
        assertTrue(stems.size() > 1, "the stem must be a random state, not a constant");
        assertTrue(hats.size() > 1, "the hat must be a random state, not a constant");
    }

    // ---------------------------------------------------------------------------------------
    // Index 65: basalt pillar
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("index 65 is a random-material column, not fixed basalt")
    void basaltPillarUsesARandomBlock() {
        Set<BlockState> materials = new HashSet<>();
        for (long seed = 0; seed < 100; seed++) {
            BlockState material = columnMaterial(
                    FeaturePalette.create(BASALT_PILLAR_INDEX,
                            new DrawContext(RandomSource.create(0x65_0000L + seed), 1, 0)));
            assertNotNull(material, "seed " + seed + " has no column state");
            materials.add(material);
        }
        assertTrue(materials.size() > 1, "the column must use the draw's random state");
        assertTrue(materials.stream().anyMatch(state -> state.getBlock() != Blocks.BASALT),
                "at least one draw must differ from vanilla basalt: " + materials);
        // The old fixed material must not be the only outcome.
        assertNotEquals(Set.of(Blocks.BASALT.defaultBlockState()), materials);
    }

    @Test
    @DisplayName("the column material is the draw's safeState, height 2..4")
    void basaltPillarColumnShapeAndStream() {
        int drawnFromTheStream = 0;
        for (long seed = 0; seed < 50; seed++) {
            long drawSeed = 0x65_1000L + seed;
            PlacedFeature placed = FeaturePalette.create(BASALT_PILLAR_INDEX,
                    new DrawContext(RandomSource.create(drawSeed), 1, 0));
            BlockColumnFeature column = assertInstanceOf(BlockColumnFeature.class,
                    placed.feature().value());
            assertEquals(1, column.layers().size(), "a simple column has exactly one layer");
            BlockColumnFeature.Layer layer = column.layers().get(0);
            assertEquals(UniformInt.of(2, 4), layer.height(),
                    "the column is 2..4 blocks tall (20w14's observed columns are ~2 blocks)");
            // The column material is the first value of this draw's own RNG stream. Fluids and kelp
            // are mapped to stone by the port helper, so the comparison allows exactly that fallback.
            BlockState expected = new DrawContext(RandomSource.create(drawSeed), 1, 0).safeState();
            BlockState actual = columnMaterial(placed);
            if (expected.isAir() || !expected.getFluidState().isEmpty()
                    || expected.getBlock() == Blocks.KELP || expected.getBlock() == Blocks.KELP_PLANT) {
                assertEquals(Blocks.STONE.defaultBlockState(), actual,
                        "an unsafe draw must fall back to stone (seed " + seed + ")");
            } else {
                drawnFromTheStream++;
                assertEquals(expected, actual,
                        "the material must come from ctx.safeState(), not from a constant");
            }
            assertFalse(actual.isAir(), "a column material must never be air");
            assertTrue(actual.getFluidState().isEmpty(), "a column material must never be a fluid");
            assertNotEquals(Blocks.KELP, actual.getBlock());
            assertNotEquals(Blocks.KELP_PLANT, actual.getBlock());
        }
        assertTrue(drawnFromTheStream > 0, "no seed took the material straight from the draw");
    }

    /** The single material a {@code BlockColumnFeature.simple} places. */
    private static BlockState columnMaterial(PlacedFeature placed) {
        BlockColumnFeature column = assertInstanceOf(BlockColumnFeature.class,
                placed.feature().value());
        assertEquals(1, column.layers().size());
        SimpleStateProvider provider = assertInstanceOf(SimpleStateProvider.class,
                column.layers().get(0).state().value());
        return provider.state();
    }
}
