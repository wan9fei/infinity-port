package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import net.jhjack.infinity.config.TuningSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * M39 feature-index weight remap ({@code feature.weight.*}) and the config keys around it.
 *
 * <p>The remap runs <b>after</b> the {@code nextInt(75)} draw: it never touches the RNG stream and
 * never changes the 75 index semantics the 1.16 palette relies on. With the default weights (all 1)
 * it is an explicit identity function, which is the bit-identical default guarantee; with weights it
 * deterministically maps the drawn index into a weighted category and a representative index of that
 * category.
 */
class PlanTuningRemapTest {

    @AfterEach
    void clearOverrides() {
        TuningSupport.clearOverrides();
    }

    @Test
    void defaultWeightsAreTheIdentity() {
        assertTrue(!PlanTuning.featureWeightsActive(), "the shipped defaults are all 1");
        for (int index = 0; index < PlanTuning.FEATURE_POOL_SIZE; index++) {
            for (long salt = 0; salt < 8; salt++) {
                assertEquals(index, PlanTuning.remapFeatureIndex(index, salt ^ (salt * 0x9E3779B97F4A7C15L)),
                        "default weights must keep the drawn index, index=" + index);
            }
        }
    }

    @Test
    void obviousDrawnWeightsKeepTheFractions() {
        // Shape weight 50, other 1, everything else 0: the remap output must be mostly index 73.
        TuningSupport.override("feature.weight.structureFeature", 0);
        TuningSupport.override("feature.weight.empty", 0);
        TuningSupport.override("feature.weight.shape", 50);
        TuningSupport.override("feature.weight.other", 1);
        assertTrue(PlanTuning.featureWeightsActive());
        int shapes = 0;
        int others = 0;
        for (int salt = 0; salt < 10_000; salt++) {
            int mapped = PlanTuning.remapFeatureIndex(0, salt);
            assertTrue(mapped >= 0 && mapped < PlanTuning.FEATURE_POOL_SIZE,
                    "remapped index out of the pool: " + mapped);
            if (mapped == PlanTuning.SHAPE_INDEX) {
                shapes++;
            } else {
                others++;
            }
        }
        double shapeShare = shapes / 10_000.0D;
        // 50 / (50 + 56) = 47.2 %.
        assertTrue(shapeShare > 0.42 && shapeShare < 0.52,
                "shape share should be ~50/(50+56), was " + shapeShare);
        assertEquals(10_000 - shapes, others);
    }

    @Test
    void zeroCategoriesAreNeverProduced() {
        TuningSupport.override("feature.weight.structureFeature", 0);
        TuningSupport.override("feature.weight.empty", 0);
        TuningSupport.override("feature.weight.shape", 0);
        TuningSupport.override("feature.weight.other", 1);
        for (int salt = 0; salt < 5_000; salt++) {
            int mapped = PlanTuning.remapFeatureIndex(0, salt);
            // 0..16 = structure features, 17 = explicit no-op, 73 = shape: all weight 0.
            assertTrue(mapped >= PlanTuning.OTHER_FIRST_INDEX && mapped != PlanTuning.SHAPE_INDEX,
                    "a zero-weight category must never be produced, got " + mapped);
            assertTrue(mapped < PlanTuning.FEATURE_POOL_SIZE);
        }
    }

    @Test
    void remapIsDeterministicAndSaltDependent() {
        TuningSupport.override("feature.weight.structureFeature", 200);
        TuningSupport.override("feature.weight.shape", 100);
        Map<Long, Integer> first = new HashMap<>();
        for (long salt = 0; salt < 100; salt++) {
            int mapped = PlanTuning.remapFeatureIndex(42, salt);
            first.put(salt, mapped);
            assertEquals(mapped, PlanTuning.remapFeatureIndex(42, salt));
        }
        // The per-draw salt really matters: different draws can land in different categories.
        assertTrue(first.values().stream().distinct().count() > 3,
                "the salt must actually change the remap, got " + first.values());
    }

    @Test
    void featureCountAndShapeCountKeysDefaultToThePreM39Values() {
        int[] count = PlanTuning.featureCountRange();
        assertEquals(32, count[0]);
        assertEquals(32, count[1]);
        assertEquals(8, PlanTuning.featureStepCount());
        int[] shapeCount = PlanTuning.shapeCountRange();
        assertEquals(-1, shapeCount[0], "no intervention by default");
        assertEquals(-1, shapeCount[1]);
        int[] radius = PlanTuning.shapeRadiusRange();
        assertEquals(1, radius[0]);
        assertEquals(15, radius[1]);
        int[] modern = PlanTuning.modernFeatureCountRange();
        assertEquals(2, modern[0]);
        assertEquals(4, modern[1]);
        // The feature-count pick is a constant at the default range, per biome id.
        for (int oldBiomeId = 0; oldBiomeId < 50; oldBiomeId++) {
            assertEquals(32, PlanTuning.pick(count, oldBiomeId, PlanTuning.FEATURE_COUNT_SALT));
        }
    }

    @Test
    void rangePickerStaysInsideAndVariesWhenConfigured() {
        int[] range = {100, 200};
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (long seed = 0; seed < 500; seed++) {
            int value = PlanTuning.pick(range, seed, 0x1234L);
            assertTrue(value >= 100 && value <= 200, "out of range: " + value);
            min = Math.min(min, value);
            max = Math.max(max, value);
        }
        assertTrue(max - min > 50, "a configured range must vary (min=" + min + ", max=" + max + ")");
        assertEquals(150, PlanTuning.pick(new int[] {150, 150}, 0, 1L));
    }
}
