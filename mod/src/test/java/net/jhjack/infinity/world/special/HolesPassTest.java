package net.jhjack.infinity.world.special;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.worldgen.shape.ShapeMetric;
import net.jhjack.infinity.worldgen.shape.ShapeRadii;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for the pure parts of {@link HolesPass}: the y formula, the radius lottery and the per-chunk
 * hole count.
 *
 * <p>{@code carve} itself needs a {@code WorldGenLevel} and is exercised on the server (see the G06/G40
 * report); everything that can be decided without a level is locked down here.
 */
class HolesPassTest {

    private static final float EPSILON = 1.0e-6F;

    @Test
    @DisplayName("y = ceil(height * (1 + gaussian / 2))")
    void holeYMatchesTheOriginalFormula() {
        // A zero gaussian puts the hole exactly on the surface.
        assertEquals(70, HolesPass.holeY(70, 0.0));
        // +2 puts the centre at twice the surface height (above the world), -2 at 0.
        assertEquals(140, HolesPass.holeY(70, 2.0));
        assertEquals(0, HolesPass.holeY(70, -2.0));
        // -1 halves it, +1 goes 1.5x.
        assertEquals(35, HolesPass.holeY(70, -1.0));
        assertEquals(105, HolesPass.holeY(70, 1.0));
        // ceil(), not floor/round: a height of 1 with gaussian 1 is 1.5 -> 2.
        assertEquals(2, HolesPass.holeY(1, 1.0));
        // The original can put a hole below the world; the carve loop clamps it, the formula does not.
        assertEquals(-35, HolesPass.holeY(70, -3.0));
    }

    @Test
    @DisplayName("radius window is 2 + roll*5 .. min(that + roll*10, 15)")
    void holeRadiiMatchesTheOriginalLottery() {
        ShapeRadii lowest = HolesPass.holeRadii(0.0F, 0.0F);
        assertEquals(2.0F, lowest.min(), EPSILON);
        assertEquals(2.0F, lowest.max(), EPSILON);

        ShapeRadii highestMin = HolesPass.holeRadii(1.0F, 0.0F);
        assertEquals(7.0F, highestMin.min(), EPSILON);
        assertEquals(7.0F, highestMin.max(), EPSILON);

        ShapeRadii wide = HolesPass.holeRadii(1.0F, 1.0F);
        assertEquals(7.0F, wide.min(), EPSILON);
        assertEquals(15.0F, wide.max(), EPSILON, "7 + 10 is capped at 15");

        ShapeRadii capped = HolesPass.holeRadii(0.5F, 1.0F);
        assertEquals(4.5F, capped.min(), EPSILON);
        assertEquals(14.5F, capped.max(), EPSILON);

        // The lerp of ShapeFeature consumes the third roll: 2 .. min(2 + 10, 15) = 2 .. 12.
        assertEquals(7.0F, HolesPass.holeRadii(0.0F, 1.0F).lerp(0.5F), EPSILON);
    }

    @Test
    @DisplayName("hole count is nextInt(4), i.e. 0..3, and all four outcomes occur")
    void holeCountIsFourWay() {
        boolean[] seen = new boolean[4];
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        // Real chunk seeds: java.util.Random's first draw is degenerate for tiny seeds (seed 0..11 all
        // give 2), which is a property of the PRNG, not of the hole pass.
        for (int chunkX = -20; chunkX < 20; chunkX++) {
            for (int chunkZ = -20; chunkZ < 20; chunkZ++) {
                int holes = HolesPass.holeCount(
                        RandomSource.create(HolesPass.chunkSeed(chunkX, chunkZ)));
                assertTrue(holes >= 0 && holes <= HolesPass.MAX_HOLES,
                        "hole count out of range at " + chunkX + "," + chunkZ + ": " + holes);
                seen[holes] = true;
                min = Math.min(min, holes);
                max = Math.max(max, holes);
            }
        }
        for (int value = 0; value <= HolesPass.MAX_HOLES; value++) {
            assertTrue(seen[value], "hole count " + value + " never occurred");
        }
        assertEquals(0, min);
        assertEquals(HolesPass.MAX_HOLES, max);
    }

    @Test
    @DisplayName("hole metric is one of the three ShapeMetrics, all reachable")
    void randomMetricCoversAllMetrics() {
        boolean[] seen = new boolean[ShapeMetric.values().length];
        for (int chunkX = -10; chunkX < 10; chunkX++) {
            for (int chunkZ = -10; chunkZ < 10; chunkZ++) {
                ShapeMetric metric = HolesPass.randomMetric(
                        RandomSource.create(HolesPass.chunkSeed(chunkX, chunkZ)));
                seen[metric.ordinal()] = true;
            }
        }
        for (int i = 0; i < seen.length; i++) {
            assertTrue(seen[i], "metric " + ShapeMetric.values()[i] + " never drawn");
        }
    }

    @Test
    @DisplayName("the chunk seed is setBaseChunkSeed: coordinates only, never world state")
    void chunkSeedIsChunkSpecific() {
        assertEquals(0L, HolesPass.chunkSeed(0, 0));
        assertNotEquals(HolesPass.chunkSeed(0, 0), HolesPass.chunkSeed(1, 0));
        assertNotEquals(HolesPass.chunkSeed(0, 0), HolesPass.chunkSeed(0, 1));
        assertNotEquals(HolesPass.chunkSeed(1, 0), HolesPass.chunkSeed(0, 1));
        // Same chunk always gives the same seed (and therefore the same holes).
        assertEquals(HolesPass.chunkSeed(123, -456), HolesPass.chunkSeed(123, -456));
        // 1.16 constants: x * 341873128712 + z * 132897987541.
        assertEquals(341873128712L, HolesPass.chunkSeed(1, 0));
        assertEquals(132897987541L, HolesPass.chunkSeed(0, 1));
        assertEquals(2 * 341873128712L - 132897987541L, HolesPass.chunkSeed(2, -1));
    }

    @Test
    @DisplayName("the special ids are stable and exclusive")
    void specialIdsAreStable() {
        assertEquals(669175628, SpecialDimensionIds.G06_SHAPES);
        assertEquals(894945615, SpecialDimensionIds.G40_HOLES);
        assertTrue(SpecialDimensionIds.isSpecial(SpecialDimensionIds.G06_SHAPES));
        assertTrue(SpecialDimensionIds.isSpecial(SpecialDimensionIds.G40_HOLES));
        assertEquals("shapes", SpecialDimensionIds.name(SpecialDimensionIds.G06_SHAPES));
        assertEquals("holes", SpecialDimensionIds.name(SpecialDimensionIds.G40_HOLES));
        assertEquals("special=shapes",
                SpecialDimensionIds.describe(SpecialDimensionIds.G06_SHAPES));
        assertEquals(null, SpecialDimensionIds.name(0));
        assertEquals(null, SpecialDimensionIds.describe(7));
        assertTrue(!SpecialDimensionIds.isSpecial(0) && !SpecialDimensionIds.isSpecial(4242));
        // Since the G-series framework the table covers all 43 hard-coded ids (was 2 before).
        assertEquals(43, SpecialDimensionIds.all().length);
        assertEquals(43, SpecialDimensionIds.count());
        assertTrue(java.util.Arrays.stream(SpecialDimensionIds.all())
                .anyMatch(id -> id == SpecialDimensionIds.G06_SHAPES));
        assertTrue(java.util.Arrays.stream(SpecialDimensionIds.all())
                .anyMatch(id -> id == SpecialDimensionIds.G40_HOLES));
    }
}
