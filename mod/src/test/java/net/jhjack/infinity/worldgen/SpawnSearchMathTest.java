package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.worldgen.SpawnSearchMath.ChunkOffset;
import net.jhjack.infinity.worldgen.SpawnSearchMath.Dryness;
import net.jhjack.infinity.worldgen.SpawnSearchMath.Family;
import net.jhjack.infinity.worldgen.SpawnSearchMath.Pick;
import net.jhjack.infinity.worldgen.SpawnSearchMath.Tier;
import org.junit.jupiter.api.Test;

/**
 * Pure tests of the arrival-search arithmetic (M30). No Minecraft class is touched here: the ring
 * enumeration, the heightmap prefilter, the candidate ranking and the platform height selection are
 * plain numbers, which is what makes the widened search deterministic and testable without a server.
 */
class SpawnSearchMathTest {

    // ---------------------------------------------------------------------------------------
    // Ring enumeration
    // ---------------------------------------------------------------------------------------

    @Test
    void ringOfRadiusZeroIsEmpty() {
        assertTrue(SpawnSearchMath.ring(0).isEmpty());
        assertTrue(SpawnSearchMath.ring(-3).isEmpty());
    }

    @Test
    void ringHasEightTimesRadiusEntriesAllAtChebyshevDistance() {
        for (int radius = 1; radius <= 4; radius++) {
            List<ChunkOffset> ring = SpawnSearchMath.ring(radius);
            assertEquals(8 * radius, ring.size(), "ring size of radius " + radius);
            for (ChunkOffset offset : ring) {
                int chebyshev = Math.max(Math.abs(offset.cx()), Math.abs(offset.cz()));
                assertEquals(radius, chebyshev, "every ring member is exactly radius away: " + offset);
            }
        }
    }

    @Test
    void ringMembersAreDistinctAndTheOrderIsStable() {
        List<ChunkOffset> first = SpawnSearchMath.ring(4);
        List<ChunkOffset> second = SpawnSearchMath.ring(4);
        assertEquals(32, first.size());
        assertEquals(first, second, "the ring order must be deterministic for the spawn cache/restart");
        assertTrue(new java.util.HashSet<>(first).size() == first.size(), "no duplicate chunks");
    }

    @Test
    void ringRadiusTwoContainsTheEightNeighboursAndTheSecondRing() {
        assertEquals(16, SpawnSearchMath.ring(2).size());
        assertFalse(SpawnSearchMath.ring(2).contains(new ChunkOffset(0, 0)));
        assertTrue(SpawnSearchMath.ring(1).contains(new ChunkOffset(1, 0)));
        assertTrue(SpawnSearchMath.ring(1).contains(new ChunkOffset(-1, 1)));
    }

    // ---------------------------------------------------------------------------------------
    // Heightmap prefilter
    // ---------------------------------------------------------------------------------------

    @Test
    void surfaceColumnsAreDryOnlyAboveTheSeaSurface() {
        // seaLevel 63: a water column's WORLD_SURFACE_WG estimate is the water top + 1 = 64.
        assertEquals(Dryness.WET, SpawnSearchMath.looksDry(Family.SURFACE, 64, -64, 63, false));
        assertEquals(Dryness.DRY, SpawnSearchMath.looksDry(Family.SURFACE, 65, -64, 63, false));
        assertEquals(Dryness.DRY, SpawnSearchMath.looksDry(Family.SURFACE, 120, -64, 63, false));
    }

    @Test
    void aSolidLiquidSeaSurfaceIsWalkableGround() {
        // The 1/5 solid-liquid branch: the "sea" is made of a solid block, so the surface is dry.
        assertEquals(Dryness.DRY, SpawnSearchMath.looksDry(Family.SURFACE, 63, -64, 63, true));
        assertEquals(Dryness.DRY, SpawnSearchMath.looksDry(Family.SURFACE, 64, -64, 63, true));
    }

    @Test
    void floatingColumnsAreDryAWayAboveTheWorldBottom() {
        assertEquals(Dryness.VOID, SpawnSearchMath.looksDry(Family.FLOATING, 0, 0, 0, false));
        assertEquals(Dryness.WET, SpawnSearchMath.looksDry(Family.FLOATING, 4, 0, 0, false));
        assertEquals(Dryness.DRY, SpawnSearchMath.looksDry(Family.FLOATING, 9, 0, 0, false));
        assertEquals(Dryness.DRY, SpawnSearchMath.looksDry(Family.FLOATING, 100, 0, 0, false));
    }

    @Test
    void cavesAndForeignGeneratorsHaveNoUsableHeightmapPrefilter() {
        assertEquals(Dryness.UNKNOWN, SpawnSearchMath.looksDry(Family.CAVES, 200, -64, 32, false));
        assertEquals(Dryness.UNKNOWN, SpawnSearchMath.looksDry(Family.OTHER, 80, -64, 63, false));
    }

    @Test
    void theVoidVerdictWinsOverTheFamilyRule() {
        assertEquals(Dryness.VOID, SpawnSearchMath.looksDry(Family.SURFACE, -64, -64, 63, false));
        assertEquals(Dryness.VOID, SpawnSearchMath.looksDry(Family.SURFACE, -70, -64, 63, false));
    }

    // ---------------------------------------------------------------------------------------
    // Terrain family
    // ---------------------------------------------------------------------------------------

    @Test
    void generatorTypesMapToTheDocumentedFamilies() {
        assertEquals(Family.SURFACE, SpawnSearchMath.familyOf(0, -64, 63, true));
        assertEquals(Family.CAVES, SpawnSearchMath.familyOf(1, -64, 32, true));
        assertEquals(Family.FLOATING, SpawnSearchMath.familyOf(2, 0, 0, true));
        // A surface-family world whose build height starts at/above zero is void-shaped: floating rules.
        assertEquals(Family.FLOATING, SpawnSearchMath.familyOf(0, 0, 63, true));
        assertEquals(Family.FLOATING, SpawnSearchMath.familyOf(0, -64, -64, true));
        // A generator without getBaseHeight (the G-series) is never widened/patched by terrain rules.
        assertEquals(Family.OTHER, SpawnSearchMath.familyOf(-1, -64, 0, false));
    }

    // ---------------------------------------------------------------------------------------
    // Candidate ranking
    // ---------------------------------------------------------------------------------------

    @Test
    void tierBeatsTheHeightDeviation() {
        Pick clean = new Pick(0, 200, 0, Tier.CLEAN, 190);
        Pick passable = new Pick(0, 71, 0, Tier.PASSABLE, 71);
        assertTrue(SpawnSearchMath.compare(clean, passable) < 0,
                "tier 0 must beat tier 1 even with a worse |y - estimate|");
        assertEquals(clean, SpawnSearchMath.best(List.of(passable, clean)));
    }

    @Test
    void deviationBeatsDistance() {
        Pick nearColumnFarY = new Pick(1, 70, 0, Tier.CLEAN, 90);
        Pick farColumnNearY = new Pick(8, 90, 0, Tier.CLEAN, 91);
        assertTrue(SpawnSearchMath.compare(farColumnNearY, nearColumnFarY) < 0,
                "same tier: the smaller |y - estimate| wins before the horizontal distance");
        assertEquals(farColumnNearY, SpawnSearchMath.best(List.of(nearColumnFarY, farColumnNearY)));
    }

    @Test
    void distanceToTheOriginIsTheNextTieBreaker() {
        Pick far = new Pick(12, 70, 0, Tier.CLEAN, 70);
        Pick near = new Pick(4, 70, 0, Tier.CLEAN, 70);
        assertEquals(near, SpawnSearchMath.best(List.of(far, near)));
    }

    @Test
    void theHigherPositionWinsTheLastTie() {
        Pick low = new Pick(0, 64, 0, Tier.CLEAN, 70);
        Pick high = new Pick(0, 66, 0, Tier.CLEAN, 70);
        assertEquals(high, SpawnSearchMath.best(List.of(low, high)));
    }

    @Test
    void anUnknownEstimateNeverWinsTheTieBreaker() {
        Pick known = new Pick(0, 90, 0, Tier.CLEAN, 91);
        Pick unknown = new Pick(0, 90, 0, Tier.CLEAN, null);
        assertEquals(known, SpawnSearchMath.best(List.of(unknown, known)));
    }

    @Test
    void sortedReturnsABestFirstCopyWithoutModifyingTheInput() {
        List<Pick> input = new ArrayList<>();
        input.add(new Pick(0, 70, 0, Tier.PASSABLE, 70));
        input.add(new Pick(0, 70, 0, Tier.CLEAN, 70));
        List<Pick> sorted = SpawnSearchMath.sorted(input);
        assertEquals(Tier.CLEAN, sorted.get(0).tier());
        assertEquals(Tier.PASSABLE, sorted.get(1).tier());
        assertEquals(Tier.PASSABLE, input.get(0).tier(), "the input list must not be reordered");
        assertNull(SpawnSearchMath.best(List.of()));
    }

    // ---------------------------------------------------------------------------------------
    // Platform height
    // ---------------------------------------------------------------------------------------

    @Test
    void floatingPlatformSitsHalfTheBuildHeightAboveTheVoid() {
        int y = SpawnSearchMath.platformY(Family.FLOATING, 0, 256, 256, 0, null,
                SpawnSearchMath.LAVA_SEA_TOP, null, null);
        assertEquals(128, y);
        int overworldHeight = SpawnSearchMath.platformY(Family.FLOATING, -64, 320, 384, -64, null,
                SpawnSearchMath.LAVA_SEA_TOP, null, null);
        assertEquals(128, overworldHeight);
    }

    @Test
    void cavesPlatformSitsAboveTheLavaSeaAndBelowTheRoof() {
        int y = SpawnSearchMath.platformY(Family.CAVES, -64, 384, 384, 32, 128,
                SpawnSearchMath.LAVA_SEA_TOP, null, null);
        assertEquals(SpawnSearchMath.LAVA_SEA_TOP + 16, y);
        // A roof lower than that band still clamps below it.
        int lowRoof = SpawnSearchMath.platformY(Family.CAVES, -64, 384, 384, 32, 40,
                SpawnSearchMath.LAVA_SEA_TOP, null, null);
        assertEquals(36, lowRoof);
    }

    @Test
    void surfacePlatformUsesTheDryColumnHeightmapWhenThereIsOne() {
        int y = SpawnSearchMath.platformY(Family.SURFACE, -64, 320, 384, 63, null,
                SpawnSearchMath.LAVA_SEA_TOP, 80, null);
        assertEquals(80, y);
    }

    @Test
    void pureSeaPlatformStaysAboveTheFluid() {
        // Lush sea: seaLevel 63, fluid top 62 -> max(fluidTop+2, 64) = 64.
        assertEquals(64, SpawnSearchMath.platformY(Family.SURFACE, -64, 320, 384, 63, null,
                SpawnSearchMath.LAVA_SEA_TOP, null, 62));
        // High lava sea: fluid top 90 -> 92, above the lava.
        assertEquals(92, SpawnSearchMath.platformY(Family.SURFACE, -64, 320, 384, 90, null,
                SpawnSearchMath.LAVA_SEA_TOP, null, 90));
        // Shallow sea below y=64: the documented floor of 64 still applies.
        assertEquals(64, SpawnSearchMath.platformY(Family.SURFACE, -64, 320, 384, 30, null,
                SpawnSearchMath.LAVA_SEA_TOP, null, 29));
    }

    @Test
    void foreignGeneratorKeepsTheOldSeaLevelFallback() {
        assertEquals(64, SpawnSearchMath.platformY(Family.OTHER, -64, 320, 384, 63, null,
                SpawnSearchMath.LAVA_SEA_TOP, null, null));
    }

    @Test
    void foreignGeneratorPrefersTheWideColumnsHeightmapWhenThereIsOne() {
        // "SURFACE/OTHER prefer the wide estimate": a foreign generator whose wide search did find a
        // dry column must not be pushed back to seaLevel + 1.
        assertEquals(90, SpawnSearchMath.platformY(Family.OTHER, -64, 320, 384, 63, null,
                SpawnSearchMath.LAVA_SEA_TOP, 90, null));
    }

    @Test
    void floatingPlatformUsesTheWideColumnsHeightmapWhenItIsReal() {
        // A FLOATING dimension whose wide search found a real island: the island height wins over the
        // "half the build height" default, so the platform is not placed in mid air next to it.
        assertEquals(70, SpawnSearchMath.platformY(Family.FLOATING, -64, 320, 384, -64, null,
                SpawnSearchMath.LAVA_SEA_TOP, 70, null));
    }

    @Test
    void floatingPlatformIgnoresAnEstimateAtTheWorldBottom() {
        // An estimate at/below minY + MIN_ABOVE_BOTTOM is a void column, not an island.
        int floor = -64 + SpawnSearchMath.MIN_ABOVE_BOTTOM;
        assertEquals(128, SpawnSearchMath.platformY(Family.FLOATING, -64, 320, 384, -64, null,
                SpawnSearchMath.LAVA_SEA_TOP, floor, null));
        assertEquals(128, SpawnSearchMath.platformY(Family.FLOATING, -64, 320, 384, -64, null,
                SpawnSearchMath.LAVA_SEA_TOP, -64, null));
    }

    @Test
    void thePlatformIsNeverPlacedNearTheWorldBottom() {
        // The hard floor of the last-resort platform: whatever the family rule produced, the platform
        // block is at least MIN_ABOVE_BOTTOM above minY (before the clamp the CAVES rule could produce
        // minY - 1 and the "no heightmap at all" rule produced seaLevel + 1, which for a drawn
        // seaLevel below the world bottom is not even inside the build height).
        int bottom = -64;
        int floor = bottom + SpawnSearchMath.MIN_ABOVE_BOTTOM;
        // seaLevel below minY: clampY would give minY + 1, the hard floor lifts it further.
        assertEquals(floor, SpawnSearchMath.platformY(Family.SURFACE, bottom, 320, 384, -70, null,
                SpawnSearchMath.LAVA_SEA_TOP, null, null));
        // A dry column below the hard floor is lifted too.
        assertEquals(floor, SpawnSearchMath.platformY(Family.SURFACE, bottom, 320, 384, 0, null,
                SpawnSearchMath.LAVA_SEA_TOP, -60, null));
        // A roof below the lava band must not drag the platform under the world either.
        assertEquals(floor, SpawnSearchMath.platformY(Family.CAVES, bottom, 384, 384, 32, -60,
                SpawnSearchMath.LAVA_SEA_TOP, null, null));
        // ... and the same floor applies to a world whose bottom is y=0.
        assertEquals(SpawnSearchMath.MIN_ABOVE_BOTTOM,
                SpawnSearchMath.platformY(Family.CAVES, 0, 256, 256, 0, 4,
                        SpawnSearchMath.LAVA_SEA_TOP, null, null));
        assertEquals(SpawnSearchMath.MIN_ABOVE_BOTTOM,
                SpawnSearchMath.platformY(Family.FLOATING, 0, 256, 8, 0, null,
                        SpawnSearchMath.LAVA_SEA_TOP, null, null));
    }

    @Test
    void platformHeightIsAlwaysClampedIntoTheWritableBand() {
        assertNotNull(Integer.valueOf(SpawnSearchMath.clampY(Integer.MIN_VALUE, 0, 256)));
        assertEquals(1, SpawnSearchMath.clampY(-100, 0, 256));
        assertEquals(254, SpawnSearchMath.clampY(1000, 0, 256));
        assertEquals(64, SpawnSearchMath.clampY(64, -64, 320));
    }
}
