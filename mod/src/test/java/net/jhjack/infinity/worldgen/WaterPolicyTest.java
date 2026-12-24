package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.random.ResolvedPlanResolver;
import org.junit.jupiter.api.Test;

class WaterPolicyTest {
    @Test void onlyDryHotLavaPlansCanEvaporate() {
        int hot = 0, dry = 0, wet = 0;
        for (int i = 100000; i < 110000; i++) {
            var spec = DimensionSpec.from(i);
            var plan = ResolvedPlanResolver.weighted(spec);
            var liquid = GeneratorSpec.from(spec).liquidBlock();
            boolean evaporates = WaterPolicy.evaporates(spec, plan);
            if (spec.ultraWarm()) hot++;
            if (plan.lush() || plan.noodle() || plan.linePlane() || GeneratorSpec.WATER.equals(liquid)) {
                wet++;
                assertFalse(evaporates);
            }
            if (evaporates) {
                dry++;
                assertTrue(spec.ultraWarm());
                assertEquals(GeneratorSpec.LAVA, liquid);
                assertFalse(plan.voidPreset() || plan.flatPreset() || plan.packedVoid());
            }
        }
        System.out.println("Water policy sample: total=10000, hot=" + hot + ", water=" + wet + ", evaporation=" + dry);
        assertTrue(wet > 2000 && dry > 0 && dry * 3 < hot);
    }
}
