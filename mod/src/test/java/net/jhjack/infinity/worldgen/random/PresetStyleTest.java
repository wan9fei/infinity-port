package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import net.jhjack.infinity.core.DimensionSpec;
import org.junit.jupiter.api.Test;

/**
 * The two new preset coins added in M17.3: flat (2 % of all random ids) and amplified (5 % of the
 * surface dimensions that are neither void nor flat). They must be deterministic, rare, and must not
 * overlap the void preset in the amplified decision.
 */
class PresetStyleTest {

    @Test
    void theSameIdAlwaysGetsTheSameVote() {
        for (int id : new int[] {-2147483647, -1, 0, 1, 16, 17, 59, 507, 2147483646}) {
            DimensionSpec spec = DimensionSpec.from(id);
            assertTrue(RandomWorldPlan.flatDimension(spec) == RandomWorldPlan.flatDimension(spec));
            assertTrue(RandomWorldPlan.amplifiedFor(spec) == RandomWorldPlan.amplifiedFor(spec));
        }
    }

    @Test
    void flatIsRareButReachable() {
        int flats = 0;
        Set<Integer> ids = new HashSet<>();
        for (int id = 0; id < 20_000; id++) {
            if (RandomWorldPlan.flatDimension(DimensionSpec.from(id))) {
                flats++;
                ids.add(id);
            }
        }
        assertTrue(flats > 250 && flats < 650, "flat count " + flats);
        assertTrue(ids.size() > 250, "distinct flat ids " + ids.size());
    }

    @Test
    void amplifiedIsRareAmongSurfaceDimensions() {
        int surfaces = 0;
        int amplified = 0;
        for (int id = 0; id < 20_000; id++) {
            DimensionSpec spec = DimensionSpec.from(id);
            if (spec.generatorType() == DimensionSpec.GENERATOR_SURFACE) {
                surfaces++;
                if (RandomWorldPlan.amplifiedFor(spec)) {
                    amplified++;
                }
            }
        }
        assertTrue(surfaces > 3_000, "surface count " + surfaces);
        double share = (double) amplified / surfaces;
        assertTrue(share > 0.03D && share < 0.07D, "amplified share " + share);
    }

    @Test
    void amplifiedNeverOverridesVoidOrFlat() {
        for (int id = 0; id < 20_000; id++) {
            DimensionSpec spec = DimensionSpec.from(id);
            if (RandomWorldPlan.voidDimension(spec) || RandomWorldPlan.flatDimension(spec)) {
                assertFalse(RandomWorldPlan.amplifiedFor(spec), "id " + id);
            }
        }
    }

    @Test
    void singleBiomeIsRareAndDeterministic() {
        int count = 0;
        for (int id = 0; id < 20_000; id++) {
            DimensionSpec spec = DimensionSpec.from(id);
            boolean first = RandomWorldPlan.singleBiome(spec);
            assertTrue(first == RandomWorldPlan.singleBiome(DimensionSpec.from(id)), "id " + id);
            if (first) {
                count++;
            }
        }
        assertTrue(count > 450 && count < 800, "single-biome count " + count);
    }
}
