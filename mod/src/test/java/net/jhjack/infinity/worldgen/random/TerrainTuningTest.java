package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pure tests for {@link TerrainTuning}: the density-factor stream must be deterministic, bounded and
 * mostly gentle, and every band of the distribution must be reachable.
 */
class TerrainTuningTest {

    @Test
    void theSameIdAlwaysGetsTheSameTuning() {
        for (int id : new int[] {-2147483647, -1, 0, 1, 59, 73, 90, 2147483646}) {
            TerrainTuning.Tuning first = TerrainTuning.forId(id);
            TerrainTuning.Tuning second = TerrainTuning.forId(id);
            assertEquals(first.densityFactor(), second.densityFactor(), 0.0F, "id " + id);
            assertEquals(first.kind(), second.kind(), "id " + id);
        }
    }

    @Test
    void factorsStayInsideTheClampedRange() {
        for (int id = -500; id <= 500; id++) {
            float factor = TerrainTuning.forId(id).densityFactor();
            assertTrue(factor >= TerrainTuning.MIN_FACTOR, "id " + id + " factor " + factor);
            assertTrue(factor <= TerrainTuning.MAX_FACTOR, "id " + id + " factor " + factor);
        }
    }

    @Test
    void differentIdsMostlyDiffer() {
        Set<Float> factors = new HashSet<>();
        for (int id = 0; id < 100; id++) {
            factors.add(TerrainTuning.forId(id).densityFactor());
        }
        assertTrue(factors.size() > 90, "only " + factors.size() + " distinct factors in 100 ids");
    }

    @Test
    void everyBandIsReachableAndNormalIsTheMajority() {
        int normal = 0;
        Set<String> kinds = new HashSet<>();
        for (int id = 0; id < 20_000; id++) {
            TerrainTuning.Tuning tuning = TerrainTuning.forId(id);
            kinds.add(tuning.kind());
            if ("normal".equals(tuning.kind())) {
                normal++;
            }
        }
        assertEquals(Set.of("normal", "steep", "smooth", "extreme", "flat"), kinds);
        assertTrue(normal > 8_000 && normal < 12_000, "normal count " + normal);
    }

    @Test
    void uniformStaysInTheUnitInterval() {
        for (int id = -1000; id <= 1000; id++) {
            double u = TerrainTuning.uniform(id, 0x5DEECE66DL);
            assertTrue(u >= 0.0D && u < 1.0D, "id " + id + " u " + u);
        }
    }

    @Test
    void clampFactorHandlesInvalidValues() {
        assertEquals(1.0F, TerrainTuning.clampFactor(Float.NaN), 0.0F);
        assertEquals(1.0F, TerrainTuning.clampFactor(Float.POSITIVE_INFINITY), 0.0F);
        assertEquals(TerrainTuning.MIN_FACTOR, TerrainTuning.clampFactor(-5.0F), 0.0F);
        assertEquals(TerrainTuning.MAX_FACTOR, TerrainTuning.clampFactor(50.0F), 0.0F);
        assertEquals(1.0F, TerrainTuning.clampFactor(1.0F), 0.0F);
    }

    @Test
    void identityTuningIsMarkedAsSuch() {
        assertTrue(TerrainTuning.NONE.isIdentity());
        assertFalse(TerrainTuning.forId(7).isIdentity());
        assertNotNull(TerrainTuning.forId(7).toString());
    }
}
