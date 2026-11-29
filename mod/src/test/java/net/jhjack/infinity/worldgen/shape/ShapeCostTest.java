package net.jhjack.infinity.worldgen.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.feature.NoOpFeature;
import net.minecraft.world.level.levelgen.feature.RandomSelectorFeature;
import net.minecraft.world.level.levelgen.feature.WeightedPlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The shape cost model: how many blocks a radius writes, and how the two caps cut it down.
 *
 * <p>The lattice counts pinned here are the ones the 2026-11 perf investigation measured for the
 * radius range the {@link ShapeRadii} lottery actually produces (1..15). They are the "measured cost
 * model" the report quotes: a radius-15 sphere is 13,997 writes, a radius-15 cube is 24,389, and the
 * 49× {@code dungeons} decorator turns either into the million-write chunk that dropped the server to
 * 1 TPS.
 */
class ShapeCostTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    // ---------------------------------------------------------------------------------------
    // Lattice counts
    // ---------------------------------------------------------------------------------------

    @Test
    void sphereCountsMatchTheLattice() {
        assertEquals(93, ShapeCost.blocksAt(ShapeMetric.EUCLIDIAN, 3.0));
        assertEquals(485, ShapeCost.blocksAt(ShapeMetric.EUCLIDIAN, 5.0));
        assertEquals(4139, ShapeCost.blocksAt(ShapeMetric.EUCLIDIAN, 10.0));
        assertEquals(13997, ShapeCost.blocksAt(ShapeMetric.EUCLIDIAN, 15.0));
    }

    @Test
    void octahedronCountsMatchTheLattice() {
        assertEquals(25, ShapeCost.blocksAt(ShapeMetric.TAXICAB, 3.0));
        assertEquals(129, ShapeCost.blocksAt(ShapeMetric.TAXICAB, 5.0));
        assertEquals(4089, ShapeCost.blocksAt(ShapeMetric.TAXICAB, 15.0));
    }

    @Test
    void cubeCountsAreTheOddCube() {
        // chessboard r=k is exactly (2*ceil(r)-1)³: r=3 -> 5³, r=10 -> 19³, r=15 -> 29³.
        assertEquals(125, ShapeCost.blocksAt(ShapeMetric.CHESSBOARD, 3.0));
        assertEquals(729, ShapeCost.blocksAt(ShapeMetric.CHESSBOARD, 5.0));
        assertEquals(6859, ShapeCost.blocksAt(ShapeMetric.CHESSBOARD, 10.0));
        assertEquals(24389, ShapeCost.blocksAt(ShapeMetric.CHESSBOARD, 15.0));
    }

    @Test
    void theDecoratorMultiplierIsWhatMakesAChunkExplode() {
        int cube = ShapeCost.blocksAt(ShapeMetric.CHESSBOARD, 15.0);
        assertEquals(1_195_061, cube * 49, "49 dungeons placements of a radius-15 cube");
        assertEquals(685_853, ShapeCost.blocksAt(ShapeMetric.EUCLIDIAN, 15.0) * 49);
        // The default cap is three orders of magnitude below the uncapped worst case.
        assertTrue(ShapeCost.DEFAULT_MAX_BLOCKS * 49 < cube * 49);
    }

    @Test
    void nonPositiveOrAbsurdRadiiAreHandled() {
        assertEquals(0, ShapeCost.blocksAt(ShapeMetric.EUCLIDIAN, 0.0));
        assertEquals(0, ShapeCost.blocksAt(ShapeMetric.EUCLIDIAN, -4.0));
        assertEquals(0, ShapeCost.blocksAt(null, 5.0));
        // Above the exact limit the continuous volume is used: 4/3πr³ for r=100 ≈ 4.19M.
        int huge = ShapeCost.blocksAt(ShapeMetric.EUCLIDIAN, 100.0);
        assertTrue(huge > 4_000_000 && huge < 4_400_000, "sphere volume estimate was " + huge);
        assertEquals(8_000_000, ShapeCost.blocksAt(ShapeMetric.CHESSBOARD, 100.0),
                "a cube of radius 100 has 200³ = 8,000,000 blocks");
    }

    // ---------------------------------------------------------------------------------------
    // shapeMaxBlocks
    // ---------------------------------------------------------------------------------------

    @Test
    void blockCapIsCountedPerPlacement() {
        assertEquals(Integer.MAX_VALUE, ShapeCost.remaining(0, ShapeCost.NO_CAP));
        assertEquals(4096, ShapeCost.remaining(0, 4096));
        assertEquals(96, ShapeCost.remaining(4000, 4096));
        assertEquals(0, ShapeCost.remaining(4096, 4096));
        assertEquals(0, ShapeCost.remaining(9000, 4096));
        // A negative "already written" is read as "nothing written yet", never as extra budget.
        assertEquals(4096, ShapeCost.remaining(-5, 4096));
    }

    @Test
    void clipOnlyAppliesToAnActiveCap() {
        assertFalse(ShapeCost.clip(1_000_000, ShapeCost.NO_CAP));
        assertFalse(ShapeCost.clip(4095, 4096));
        assertTrue(ShapeCost.clip(4096, 4096));
        assertTrue(ShapeCost.clip(4097, 4096));
        assertFalse(ShapeCost.capped(0));
        assertFalse(ShapeCost.capped(-1));
        assertTrue(ShapeCost.capped(1));
    }

    // ---------------------------------------------------------------------------------------
    // shapeMaxCount
    // ---------------------------------------------------------------------------------------

    @Test
    void countClampKeepsTheLowerBoundAndTheCap() {
        assertEquals(6, ShapeCost.clampCount(49, 6));
        assertEquals(6, ShapeCost.clampCount(6, 6));
        assertEquals(3, ShapeCost.clampCount(3, 6));
        assertEquals(0, ShapeCost.clampCount(0, 6));
        assertEquals(0, ShapeCost.clampCount(-7, 6), "a negative count must never place anything");
    }

    @Test
    void countClampIsDisabledByZeroOrLess() {
        assertEquals(49, ShapeCost.clampCount(49, ShapeCost.NO_CAP));
        assertEquals(49, ShapeCost.clampCount(49, -3));
    }

    @Test
    void worstCaseBlocksUsesTheLargestRadius() {
        ShapeMaterial material = ShapeMaterial.constant(Blocks.STONE.defaultBlockState());
        ShapeFeature sphere = new ShapeFeature(material, ShapeMetric.EUCLIDIAN, 1.0F, 15.0F);
        ShapeFeature cube = new ShapeFeature(material, ShapeMetric.CHESSBOARD, 2.0F, 5.0F);
        assertEquals(13997, ShapeCost.worstCaseBlocks(sphere));
        assertEquals(729, ShapeCost.worstCaseBlocks(cube));
        assertEquals(0, ShapeCost.worstCaseBlocks(null));
    }

    // ---------------------------------------------------------------------------------------
    // Feature-tree detection (the CountPlacement clamp is only applied to shape draws)
    // ---------------------------------------------------------------------------------------

    @Test
    void aPlainFeatureIsNotAShape() {
        assertFalse(ShapeFeature.contains(new NoOpFeature()));
        assertFalse(ShapeFeature.contains(null));
        assertTrue(ShapeFeature.collect(new NoOpFeature()).isEmpty());
    }

    @Test
    void aSelectorAroundAShapeIsDetected() {
        ShapeFeature shape = new ShapeFeature(
                ShapeMaterial.constant(Blocks.STONE.defaultBlockState()),
                ShapeMetric.CHESSBOARD, 1.0F, 8.0F);
        PlacedFeature shapePlaced = new PlacedFeature(Holder.direct(shape), List.of());
        PlacedFeature noopPlaced = new PlacedFeature(Holder.direct(new NoOpFeature()), List.of());
        RandomSelectorFeature selector = new RandomSelectorFeature(
                List.of(new WeightedPlacedFeature(Holder.direct(shapePlaced), 1.0F)),
                Holder.direct(noopPlaced));

        assertTrue(ShapeFeature.contains(selector));
        assertEquals(1, ShapeFeature.collect(selector).size());
        assertSame(shape, ShapeFeature.collect(selector).get(0));
    }

    @Test
    void nestingIsBoundedButStillFindsTheShape() {
        ShapeFeature shape = new ShapeFeature(
                ShapeMaterial.constant(Blocks.STONE.defaultBlockState()),
                ShapeMetric.TAXICAB, 1.0F, 4.0F);
        PlacedFeature shapePlaced = new PlacedFeature(Holder.direct(shape), List.of());
        PlacedFeature noopPlaced = new PlacedFeature(Holder.direct(new NoOpFeature()), List.of());
        Holder<PlacedFeature> inner = Holder.direct(new PlacedFeature(
                Holder.direct(new RandomSelectorFeature(
                        List.of(new WeightedPlacedFeature(Holder.direct(shapePlaced), 1.0F)),
                        Holder.direct(noopPlaced))),
                List.of()));
        RandomSelectorFeature outer = new RandomSelectorFeature(
                List.of(new WeightedPlacedFeature(inner, 1.0F)), Holder.direct(noopPlaced));

        assertTrue(ShapeFeature.contains(outer));
        assertEquals(1, ShapeFeature.collect(outer).size());
    }
}
