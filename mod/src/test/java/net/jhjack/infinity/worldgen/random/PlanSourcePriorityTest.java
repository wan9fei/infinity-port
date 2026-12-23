package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.core.DimensionSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * M39 plan-source priority (report §4.2.4): persisted plan first, pre-M39 migration for a v1/v2
 * save's visited ids, current config for everything else. Also: the two M39 default changes
 * ({@code dropToMinY}, {@code linePlane.decoration}) are visible in the live resolver but <b>not</b>
 * in the historical one, which is what keeps an old world unchanged.
 */
class PlanSourcePriorityTest {

    @AfterEach
    void clearOverrides() {
        TuningSupport.clearOverrides();
    }

    private static ResolvedPlan persistedFor(int id) {
        return ResolvedPlanResolver.legacy(DimensionSpec.from(id)).withDropToMinY(false);
    }

    @Test
    void surfaceRepairRecognizesMigratedPlansButLeavesModernStructuresAlone() {
        var spec = DimensionSpec.from(858647606);
        var old = ResolvedPlanResolver.resolve(spec, null, true, true, false).plan();
        assertTrue(ResolvedPlanResolver.matchesHistoricalPlan(spec, old));
        var restored = ResolvedPlanResolver.resolve(spec, old, true, false, false).plan();
        assertTrue(ResolvedPlanResolver.matchesHistoricalPlan(spec, restored));
        assertFalse(ResolvedPlanResolver.matchesHistoricalPlan(spec, old.withContentSwitches(true, true)));
        assertFalse(ResolvedPlanResolver.matchesHistoricalPlan(spec, old.withDropToMinY(true)));
        assertFalse(ResolvedPlanResolver.matchesHistoricalPlan(spec,
                old.withTerrain(SampleDimensions.MEGASTRUCTURE, -64, 1024, true)));
        assertFalse(ResolvedPlanResolver.matchesHistoricalPlan(spec,
                old.withTerrain(SampleDimensions.MEGASTRUCTURE, -64, 384)));
        assertFalse(ResolvedPlanResolver.matchesHistoricalPlan(spec,
                old.withTerrain(SampleDimensions.INVERTED, -64, 384)));
    }

    @Test
    void aPersistedPlanAlwaysWins() {
        DimensionSpec spec = DimensionSpec.from(4242);
        ResolvedPlan stored = persistedFor(4242);
        ResolvedPlanResolver.Resolution resolution =
                ResolvedPlanResolver.resolve(spec, stored, true, true, false);
        assertEquals(ResolvedPlanResolver.PlanSource.PERSISTED, resolution.source());
        assertEquals(stored, resolution.plan(),
                "a config change must never re-shape a visited dimension");
        // Even a weighted-mode config cannot touch it.
        TuningSupport.override("plan.mode", "weighted");
        assertEquals(stored, ResolvedPlanResolver.resolve(spec, stored, true, true, false).plan());
        assertEquals(false, stored.dropToMinY(),
                "the persisted plan carries the value the dimension was generated with");
    }

    @Test
    void anOldVisitedIdWithoutPlanMigratesWithTheHistoricalDefaults() {
        DimensionSpec spec = DimensionSpec.from(4242);
        ResolvedPlanResolver.Resolution resolution =
                ResolvedPlanResolver.resolve(spec, null, true, true, false);
        assertEquals(ResolvedPlanResolver.PlanSource.LEGACY_HISTORICAL, resolution.source());
        assertEquals("legacy", resolution.source().label());
        assertTrue(resolution.source().legacyFamily());
        assertEquals(false, resolution.plan().dropToMinY(),
                "a v1/v2 world must keep the pre-M39 'air below y=0' floating islands");
        assertEquals(false, resolution.plan().linePlaneDecoration());
    }

    @Test
    void anUnvisitedIdOfAnOldWorldUsesTheCurrentConfig() {
        DimensionSpec spec = DimensionSpec.from(4242);
        ResolvedPlanResolver.Resolution resolution =
                ResolvedPlanResolver.resolve(spec, null, false, true, false);
        assertEquals(ResolvedPlanResolver.PlanSource.LEGACY, resolution.source(),
                "an unvisited id is new terrain: it follows the current config");
        assertTrue(resolution.plan().dropToMinY(), "the M39 default is on for new dimensions");
        assertTrue(resolution.plan().linePlaneDecoration());
    }

    @Test
    void forceRerollExistingReplacesAPersistedPlan() {
        DimensionSpec spec = DimensionSpec.from(4242);
        ResolvedPlan stored = persistedFor(4242);
        ResolvedPlanResolver.Resolution forced =
                ResolvedPlanResolver.resolve(spec, stored, true, true, true);
        assertEquals(ResolvedPlanResolver.PlanSource.LEGACY, forced.source());
        assertNotEquals(stored, forced.plan(),
                "the explicit force flag must re-run the current resolver");
        assertTrue(forced.plan().dropToMinY());
    }

    @Test
    void weightedModeIsUsedForUnvisitedIdsOnly() {
        TuningSupport.override("plan.mode", "weighted");
        DimensionSpec spec = DimensionSpec.from(4242);
        ResolvedPlanResolver.Resolution fresh =
                ResolvedPlanResolver.resolve(spec, null, false, false, false);
        assertEquals(ResolvedPlanResolver.PlanSource.WEIGHTED, fresh.source());
        assertEquals("weighted", fresh.source().label());
        ResolvedPlanResolver.Resolution persisted =
                ResolvedPlanResolver.resolve(spec, persistedFor(4242), true, false, false);
        assertEquals(ResolvedPlanResolver.PlanSource.PERSISTED, persisted.source());
    }

    @Test
    void legacyAndHistoricalDifferOnlyInTheM39DefaultChanges() {
        for (int id = 0; id <= 200; id++) {
            DimensionSpec spec = DimensionSpec.from(id);
            ResolvedPlan live = ResolvedPlanResolver.legacy(spec);
            ResolvedPlan historical = ResolvedPlanResolver.legacyHistorical(spec);
            assertEquals(live.minY(), historical.minY(), "box minY id " + id);
            assertEquals(live.height(), historical.height(), "box height id " + id);
            assertEquals(live.caveCeiling(), historical.caveCeiling(), "ceiling id " + id);
            assertEquals(live.surfaceSeaLevel(), historical.surfaceSeaLevel(), "sea id " + id);
            assertEquals(live.modernFeatures(), historical.modernFeatures(), "modern id " + id);
            assertEquals(live.modernBiomes(), historical.modernBiomes(), "modern biomes id " + id);
            assertEquals(live.biomeSizeBlocks(), historical.biomeSizeBlocks(), "biome size id " + id);
            assertEquals(live.featureCount(), historical.featureCount(), "feature count id " + id);
            // The two intentional default changes:
            assertTrue(live.dropToMinY(), "live default: floating drop on");
            assertEquals(false, historical.dropToMinY(), "historical: floating drop off");
            assertTrue(live.linePlaneDecoration(), "live default: line/plane decoration on");
            assertEquals(false, historical.linePlaneDecoration());
        }
    }

    @Test
    void unknownStoredPlanIsNotRequiredForTheCurrentResolver() {
        // Defensive: resolveCurrent must never return a null plan.
        DimensionSpec spec = DimensionSpec.from(7);
        ResolvedPlanResolver.Resolution resolution =
                ResolvedPlanResolver.resolveCurrent(spec);
        assertTrue(resolution.plan() != null);
        assertEquals("legacy", resolution.source().label());
    }
}
