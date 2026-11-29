package net.jhjack.infinity.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.worldgen.RandomFeatureFactory;
import net.jhjack.infinity.worldgen.random.DrawContext;
import net.jhjack.infinity.worldgen.shape.ShapeFeature;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The per-dimension feature cost estimate and the {@code shapeMaxCount} wiring it reports.
 *
 * <p>These two pieces are what turns the user's "1 TPS dimension" into a named number in the log, so
 * the tests pin the two properties the log promises:
 *
 * <ul>
 *   <li>every draw whose feature tree contains a shape has its decorator count clamped to
 *       {@code shapeMaxCount}, and no other draw is touched,</li>
 *   <li>the estimate of a dimension is a physical upper bound: at most 32 draws' worth of placements
 *       and at most their shapes' volume in block writes.</li>
 * </ul>
 *
 * <p>The count cap can be switched off ({@code -Dinfinity.shapeMaxCount=0}); the affected assertions
 * are then skipped instead of failing, because that is a supported configuration.
 */
class PerformanceLogTest {

    /** How many dimension ids the estimate sweep covers; deterministic and fast enough for CI. */
    private static final int DIMENSION_SWEEP = 150;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static int configuredCap() {
        return DrawContext.configuredShapeMaxCount();
    }

    @Test
    void everyShapeDrawOfAPlanIsClampedAndNothingElseIs() {
        int cap = configuredCap();
        Assumptions.assumeTrue(cap > 0, "-Dinfinity.shapeMaxCount=0 disables the cap");

        boolean foundShapeDraw = false;
        boolean foundDenseNonShapeDraw = false;
        for (int oldId = 0; oldId < 300; oldId++) {
            for (RandomFeatureFactory.Prepared prepared : RandomFeatureFactory.plan(oldId)) {
                int placements = placementsOf(prepared);
                if (ShapeFeature.contains(prepared.feature().feature().value())) {
                    foundShapeDraw = true;
                    assertTrue(placements <= cap,
                            "biome " + oldId + " draw #" + prepared.featureIndex()
                                    + " is a shape placed " + placements + "x, above the cap " + cap);
                } else if (placements > cap) {
                    // A dense non-shape draw must keep 20w14's density: the clamp is shape-only.
                    foundDenseNonShapeDraw = true;
                }
            }
        }
        assertTrue(foundShapeDraw, "300 biome ids contained no shape draw; the palette changed");
        assertTrue(foundDenseNonShapeDraw,
                "no dense non-shape draw found: the clamp cannot be shape-only if nothing else is dense");
    }

    @Test
    void theEstimateOfEveryDimensionStaysWithinTheCap() {
        int cap = configuredCap();
        Assumptions.assumeTrue(cap > 0, "-Dinfinity.shapeMaxCount=0 disables the cap");
        int shapes = 0;
        for (int id = 0; id < DIMENSION_SWEEP; id++) {
            DimensionSpec spec = DimensionSpec.from(id);
            PerformanceLog.CostEstimate estimate = PerformanceLog.estimate(spec);
            assertNotNull(estimate);
            assertTrue(estimate.biomes() > 0, "dimension " + id + " has no biome");
            assertTrue(estimate.maxBlocksPerChunk() >= 0);
            if (estimate.shapeDraws() == 0) {
                assertEquals(0L, estimate.maxBlocksPerChunk(), "no shapes, no shape cost");
                continue;
            }
            shapes++;
            assertTrue(estimate.maxBlocksPerChunk() > 0,
                    "a shape draw with zero estimated blocks (dimension " + id + ")");
            assertTrue(estimate.countPerChunk()
                            <= RandomFeatureFactory.FEATURE_COUNT * cap,
                    "dimension " + id + " estimates " + estimate.countPerChunk()
                            + " placements, above 32 draws x cap " + cap);
            // The pre-cap numbers are what 20w14 would have done; the cap can only lower them.
            assertTrue(estimate.rawCountPerChunk() >= estimate.countPerChunk(),
                    "raw count below the capped count (dimension " + id + ")");
            assertTrue(estimate.rawMaxBlocksPerChunk() >= estimate.maxBlocksPerChunk(),
                    "raw blocks below the capped blocks (dimension " + id + ")");
            assertTrue(estimate.describe().contains("blocks/chunk="), estimate.describe());
        }
        assertTrue(shapes > 0, "no dimension in the sweep has a shape feature");
    }

    @Test
    void theEstimateNamesTheWorstBiomeAndItsTopFeature() {
        for (int id = 0; id < DIMENSION_SWEEP; id++) {
            PerformanceLog.CostEstimate estimate = PerformanceLog.estimate(DimensionSpec.from(id));
            if (estimate.shapeDraws() == 0) {
                continue;
            }
            assertTrue(estimate.worstBiomeId() != Integer.MIN_VALUE);
            assertTrue(!estimate.top().isEmpty(), "a shape draw must have a top entry");
            assertTrue(estimate.top().get(0).startsWith("#"), "top entry: " + estimate.top().get(0));
            assertTrue(estimate.topDetail().length() > 0);
            return;
        }
        Assumptions.assumeTrue(false, "no dimension with a shape in the sweep");
    }

    /** The maximum decorator count of a prepared draw (1 when it has no {@code CountPlacement}). */
    private static int placementsOf(RandomFeatureFactory.Prepared prepared) {
        int placements = 1;
        for (PlacementModifier modifier : prepared.feature().placement()) {
            if (modifier instanceof CountPlacement count) {
                placements = Math.max(placements, count.count().maxInclusive());
            }
        }
        return placements;
    }
}
