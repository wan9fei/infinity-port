package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import net.jhjack.infinity.core.DimensionSpec;
import org.junit.jupiter.api.Test;

/**
 * The void-preset coin: deterministic per id, rare, and independent from the terrain-tuning stream.
 *
 * <p>Constructing a full {@link DimensionSpec} is cheap (it is a pure id-derived value object), so
 * the test can exercise the real production predicate rather than a copy of it.
 */
class VoidDimensionTest {

    @Test
    void theSameIdAlwaysGetsTheSameAnswer() {
        for (int id : new int[] {-2147483647, -1, 0, 1, 59, 73, 90, 2147483646}) {
            boolean first = RandomWorldPlan.voidDimension(DimensionSpec.from(id));
            boolean second = RandomWorldPlan.voidDimension(DimensionSpec.from(id));
            assertEquals(first, second, "id " + id);
        }
    }

    @Test
    void theShareIsRareButReachable() {
        int voids = 0;
        Set<Integer> ids = new HashSet<>();
        for (int id = 0; id < 20_000; id++) {
            if (RandomWorldPlan.voidDimension(DimensionSpec.from(id))) {
                voids++;
                ids.add(id);
            }
        }
        assertTrue(voids > 300 && voids < 900, "void count " + voids);
        assertTrue(ids.size() > 300, "distinct void ids " + ids.size());
    }
}
