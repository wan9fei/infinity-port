package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.core.DimensionSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * M39 wiring audit of {@code feature.modern.count.min/max}: the keys are consumed by
 * {@link ResolvedPlanResolver#modernFeatures(DimensionSpec)} (plan layer, not
 * {@code RandomFeatureFactory}). Default {@code [2,4]} must keep the pre-M39 list
 * ({@code ModernFeatures.pickIds}) exactly; a lower max truncates; a min above the public pick
 * count cannot add entries (documented limitation, {@code ModernFeatures} has no
 * {@code pickIds(seed,min,max)} overload yet).
 */
class ModernFeatureCountTuningTest {

    @BeforeEach
    @AfterEach
    void clearTuning() {
        TuningSupport.clearOverrides();
    }

    private static DimensionSpec spec(int id) {
        return DimensionSpec.from(id);
    }

    @Test
    void defaultsKeepThePreM39PickList() {
        assertTrue(PlanTuning.modernFeatureCountRange()[0] == 2
                && PlanTuning.modernFeatureCountRange()[1] == 4,
                "feature.modern.count default must be 2/4 = ModernFeatures.pickIds range");
        for (int id = 0; id < 120; id++) {
            DimensionSpec spec = spec(id);
            List<String> picked = ModernFeatures.pickIds(spec.generatorSeed());
            List<String> plan = ResolvedPlanResolver.modernFeatures(spec);
            assertEquals(picked, plan, "default modern feature list differs for id " + id);
            assertTrue(plan.size() >= 2 && plan.size() <= 4,
                    "ModernFeatures.pickIds promises 2..4, got " + plan.size());
        }
    }

    @Test
    void maxTruncatesThePickedList() {
        TuningSupport.override("feature.modern.count.min", 2);
        TuningSupport.override("feature.modern.count.max", 2);
        for (int id = 0; id < 120; id++) {
            DimensionSpec spec = spec(id);
            List<String> picked = ModernFeatures.pickIds(spec.generatorSeed());
            List<String> plan = ResolvedPlanResolver.modernFeatures(spec);
            assertEquals(picked.subList(0, 2), plan,
                    "max=2 must keep the first two picked ids for id " + id);
        }

        TuningSupport.override("feature.modern.count.min", 0);
        TuningSupport.override("feature.modern.count.max", 0);
        for (int id = 0; id < 60; id++) {
            assertEquals(List.of(), ResolvedPlanResolver.modernFeatures(spec(id)),
                    "max=0 must remove the modern features for id " + id);
        }
    }

    @Test
    void minAboveThePublicPickCountIsDocumentedButNotImplemented() {
        // ModernFeatures.pickIds(seed) has no "more picks" mode: a min above 2 cannot add entries,
        // so the resolver keeps the full picked list instead of inventing ids. This is the documented
        // limitation; the assertion pins it so it cannot silently change.
        TuningSupport.override("feature.modern.count.min", 4);
        TuningSupport.override("feature.modern.count.max", 4);
        for (int id = 0; id < 120; id++) {
            DimensionSpec spec = spec(id);
            List<String> picked = ModernFeatures.pickIds(spec.generatorSeed());
            List<String> plan = ResolvedPlanResolver.modernFeatures(spec);
            assertEquals(picked, plan, "min=4 without a pickIds overload must fall back to the "
                    + "picked list for id " + id);
            assertTrue(plan.size() <= 4, "no id may be invented: " + plan.size());
        }
    }
}
