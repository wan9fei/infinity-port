package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.worldgen.random.PlanTuning;
import net.jhjack.infinity.worldgen.shape.ShapeFeature;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * M39 wiring audit of the content keys that plan-dev claims to have wired (part "B" of the
 * M39-structure follow-up): {@code feature.count.min/max}, {@code feature.step.count},
 * {@code shape.count.min/max}, {@code shape.radius.min/max}, and the default identity of
 * {@code feature.weight.*}.
 *
 * <p>Every test starts from the documented defaults and asserts the <b>pre-M39 value</b> first
 * (32 draws, 8 steps, no shape clamp, 1..15 radii, uniform feature weights), then flips the
 * {@link TuningSupport} override and asserts the knob visibly acts on the same code path
 * ({@code RandomFeatureFactory}/{@code DrawContext}). Where a key is parsed but only partly
 * consumed that is stated in the assertion message and mirrored in the report.
 */
class FeatureTuningWiringTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    @AfterEach
    void clearTuning() {
        TuningSupport.clearOverrides();
        RandomFeatureFactory.clearCacheForTests();
    }

    // ---------------------------------------------------------------------------------------
    // feature.count.min/max
    // ---------------------------------------------------------------------------------------

    @Test
    void featureCountDefaultsTo32AndConsumesThePair() {
        assertTrue(PlanTuning.featureCountRange()[0] == 32
                && PlanTuning.featureCountRange()[1] == 32,
                "feature.count default must be 32/32 = the pre-M39 per-biome draw count");
        for (int id = 0; id < 50; id++) {
            assertEquals(32, RandomFeatureFactory.drawCountFor(id),
                    "default feature count must be 32 for biome " + id);
        }

        TuningSupport.override("feature.count.min", 8);
        TuningSupport.override("feature.count.max", 8);
        for (int id = 0; id < 20; id++) {
            assertEquals(8, RandomFeatureFactory.drawCountFor(id),
                    "feature.count.min/max=8 must be consumed for biome " + id);
            assertEquals(8, RandomFeatureFactory.plan(id).size(), "plan size for " + id);
            assertEquals(8, RandomFeatureFactory.featuresFor(id).size(),
                    "featuresFor size for " + id);
        }

        TuningSupport.override("feature.count.min", 4);
        TuningSupport.override("feature.count.max", 9);
        for (int id = 0; id < 200; id++) {
            int count = RandomFeatureFactory.drawCountFor(id);
            assertTrue(count >= 4 && count <= 9,
                    "non-degenerate range must stay inside 4..9, got " + count + " for " + id);
        }
    }

    // ---------------------------------------------------------------------------------------
    // feature.step.count
    // ---------------------------------------------------------------------------------------

    @Test
    void featureStepCountDefaultsTo8AndConsumesTheKey() {
        assertEquals(8, PlanTuning.featureStepCount(),
                "feature.step.count default must be 8 = the 1.16 Decoration count");
        Set<Object> defaultSteps = new HashSet<>();
        for (int id = 0; id < 60; id++) {
            for (RandomFeatureFactory.Prepared prepared : RandomFeatureFactory.plan(id)) {
                defaultSteps.add(prepared.step());
            }
        }
        assertTrue(defaultSteps.size() > 3,
                "the default stream draws across the 8 steps, got " + defaultSteps.size());

        TuningSupport.override("feature.step.count", 3);
        RandomFeatureFactory.clearCacheForTests();
        assertEquals(3, PlanTuning.featureStepCount());
        Set<Object> reducedSteps = new HashSet<>();
        for (int id = 0; id < 60; id++) {
            for (RandomFeatureFactory.Prepared prepared : RandomFeatureFactory.plan(id)) {
                reducedSteps.add(prepared.step());
            }
        }
        // nextInt(3) can only select the first three STEP_MAP entries; the count is what is wired.
        assertTrue(reducedSteps.size() <= 3,
                "feature.step.count=3 must reduce the reachable steps, got " + reducedSteps.size());
    }

    // ---------------------------------------------------------------------------------------
    // shape.radius.min/max
    // ---------------------------------------------------------------------------------------

    @Test
    void shapeRadiusDefaultsToTheOneToFifteenWindow() {
        assertTrue(PlanTuning.shapeRadiusRange()[0] == 1 && PlanTuning.shapeRadiusRange()[1] == 15,
                "shape.radius default must be the pre-M39 1..15 window");
        for (long seed = 0; seed < 200; seed++) {
            float[] radii = shapeRadii(seed);
            assertTrue(radii[0] >= 1.0F && radii[0] <= 6.0F,
                    "default radiusMin must keep the 1.16 1..6 range, got " + radii[0]);
            assertTrue(radii[1] >= radii[0] && radii[1] <= 15.0F,
                    "default radiusMax must stay inside 1..15, got " + radii[1]);
        }

        TuningSupport.override("shape.radius.min", 8);
        TuningSupport.override("shape.radius.max", 10);
        for (long seed = 0; seed < 200; seed++) {
            float[] radii = shapeRadii(seed);
            assertTrue(radii[0] >= 8.0F,
                    "shape.radius.min=8 must clamp the window, got " + radii[0]);
            assertTrue(radii[1] <= 10.0F,
                    "shape.radius.max=10 must clamp the window, got " + radii[1]);
            assertTrue(radii[1] >= radii[0], "the clamped window must stay ordered");
        }
    }

    // ---------------------------------------------------------------------------------------
    // shape.count.min/max
    // ---------------------------------------------------------------------------------------

    @Test
    void shapeCountDefaultsToNoInterventionAndTheMaxClampActs() {
        assertTrue(PlanTuning.shapeCountRange()[0] == -1 && PlanTuning.shapeCountRange()[1] == -1,
                "shape.count default must be -1/-1 = do not intervene");

        int idsWithTwoShapes = 0;
        int defaultDraws = 0;
        for (int id = 0; id < 200; id++) {
            List<RandomFeatureFactory.Prepared> plan = RandomFeatureFactory.plan(id);
            defaultDraws += plan.size();
            int shapes = rootShapeDraws(plan);
            if (shapes >= 2) {
                idsWithTwoShapes++;
            }
            // default: no substitution, so the draw list is exactly the feature count
            assertEquals(RandomFeatureFactory.drawCountFor(id), plan.size(),
                    "default shape.count must not change the plan size for " + id);
        }
        assertTrue(idsWithTwoShapes > 5,
                "the sample must contain biomes with >=2 root shapes, got " + idsWithTwoShapes);
        assertTrue(defaultDraws > 6000, "sanity: 200 x 32 draws");

        TuningSupport.override("shape.count.min", 0);
        TuningSupport.override("shape.count.max", 1);
        RandomFeatureFactory.clearCacheForTests();
        for (int id = 0; id < 200; id++) {
            List<RandomFeatureFactory.Prepared> plan = RandomFeatureFactory.plan(id);
            assertEquals(RandomFeatureFactory.drawCountFor(id), plan.size(),
                    "the clamp must replace, not add/remove draws (" + id + ")");
            assertTrue(effectiveRootShapes(plan) <= 1,
                    "shape.count.max=1 must leave at most one effective root shape draw for " + id
                            + " (" + effectiveRootShapes(plan) + ")");
        }

        TuningSupport.override("shape.count.min", 0);
        TuningSupport.override("shape.count.max", 0);
        RandomFeatureFactory.clearCacheForTests();
        for (int id = 0; id < 100; id++) {
            assertEquals(0, effectiveRootShapes(RandomFeatureFactory.plan(id)),
                    "shape.count.max=0 must replace every root shape draw by a no-op for " + id);
        }
    }

    // ---------------------------------------------------------------------------------------
    // feature.weight.* (DrawContext) default identity
    // ---------------------------------------------------------------------------------------

    @Test
    void featureIndexWeightsAreInactiveByDefaultAndTheRemapIsIdentity() {
        assertTrue(!PlanTuning.featureWeightsActive(),
                "feature.weight.* default must be the uniform table (inactive)");
        for (int index = 0; index < PlanTuning.FEATURE_POOL_SIZE; index++) {
            assertEquals(index, PlanTuning.remapFeatureIndex(index, 0x1234_5678_9ABC_DEF0L),
                    "default weights must make the feature-index remap the identity, index "
                            + index);
        }
    }

    // ---------------------------------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------------------------------

    /**
     * The number of <b>effective</b> root shape draws in one plan: the prepared entry still carries
     * the 1.16 index {@link PlanTuning#SHAPE_INDEX} after clamping (it is the diagnostic marker), so
     * a replaced draw can only be recognised by its {@code NoOpFeature} payload. Shapes nested
     * inside another feature are not root shape draws and are not counted.
     */
    private static int effectiveRootShapes(List<RandomFeatureFactory.Prepared> plan) {
        int count = 0;
        for (RandomFeatureFactory.Prepared prepared : plan) {
            if (prepared.featureIndex() == PlanTuning.SHAPE_INDEX
                    && ShapeFeature.contains(prepared.feature().feature().value())) {
                count++;
            }
        }
        return count;
    }

    /** The pre-M39 notion of "shape draws": every draw of the 1.16 index 73 (no clip yet). */
    private static int rootShapeDraws(List<RandomFeatureFactory.Prepared> plan) {
        int count = 0;
        for (RandomFeatureFactory.Prepared prepared : plan) {
            if (prepared.featureIndex() == PlanTuning.SHAPE_INDEX) {
                count++;
            }
        }
        return count;
    }

    /** The min/max window {@code RandomFeatureFactory#randomShape} actually produced. */
    private static float[] shapeRadii(long seed) {
        ShapeFeature shape = RandomFeatureFactory.randomShape(RandomSource.create(seed));
        return new float[] {shape.radiusMin(), shape.radiusMax()};
    }
}
