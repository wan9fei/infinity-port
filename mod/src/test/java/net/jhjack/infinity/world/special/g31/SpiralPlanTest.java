package net.jhjack.infinity.world.special.g31;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The spiral of 20w14inf's {@code G31}, ported from {@code G31.Generator#fillFromNoise}
 * ({@code G31.java:77-107}): {@code max(|x - k|, |z|) % 2 == 0} is a three-high mossy-cobblestone
 * ring, everything else is one grass block.
 *
 * <p>The documented coordinate sequence (21-01 §9) is checked against that predicate: every listed
 * column must be classified exactly like the source does, which is what makes the "spiral" visible.
 */
class SpiralPlanTest {

    /** The sequence from {@code docs/research/01-20w14-content.md} §9 (G31). */
    private static final int[][] DOCUMENTED = {
            {0, 0}, {-1, 0}, {-1, -2}, {2, -2}, {2, 2}, {-3, 2}, {-3, -4}, {4, -4}, {4, 4}};

    @Test
    @DisplayName("y=50 grass, y=50..52 mossy cobblestone")
    void heights() {
        assertEquals(50, SpiralPlan.GROUND_Y);
        assertEquals(52, SpiralPlan.MOSS_TOP_Y);
        assertEquals(53, SpiralPlan.MOSS_STAND_Y);
        assertEquals(53, SpiralPlan.surfaceY(0, 0, 0));
        assertEquals(51, SpiralPlan.surfaceY(1, 0, 0));
    }

    @Test
    @DisplayName("the per-chunk centre shift of the original")
    void centreShift() {
        assertEquals(0, SpiralPlan.centreShift(0, 0));
        assertEquals(0, SpiralPlan.centreShift(5, -7));
        assertEquals(-1, SpiralPlan.centreShift(-1, 0));
        assertEquals(-1, SpiralPlan.centreShift(-3, 8));
        assertEquals(1, SpiralPlan.centreShift(-1, -1));
        assertEquals(1, SpiralPlan.centreShift(-9, -2));
    }

    @Test
    @DisplayName("ring = max(|x - k|, |z|); even rings are mossy")
    void rings() {
        assertEquals(0, SpiralPlan.ring(0, 0, 0));
        assertEquals(1, SpiralPlan.ring(-1, 0, 0));
        assertEquals(2, SpiralPlan.ring(-1, -2, 0));
        assertEquals(2, SpiralPlan.ring(2, -2, 0));
        assertEquals(4, SpiralPlan.ring(4, 4, 0));
        assertTrue(SpiralPlan.isMossy(0, 0, 0));
        assertFalse(SpiralPlan.isMossy(-1, 0, 0));
        assertTrue(SpiralPlan.isMossy(-1, -2, 0));
        assertTrue(SpiralPlan.isMossy(2, 2, 0));
        assertFalse(SpiralPlan.isMossy(-3, 2, 0));
        assertTrue(SpiralPlan.isMossy(4, -4, 0));
        // the shift really moves the centre: with k = 1 the column (0,0) sits on ring 1
        assertFalse(SpiralPlan.isMossy(0, 0, 1));
        assertTrue(SpiralPlan.isMossy(1, 0, 1));
    }

    @Test
    @DisplayName("the documented sequence is even/odd/even like the source")
    void documentedSequence() {
        assertEquals(List.of(0, 1, 2, 2, 2, 3, 4, 4, 4), SpiralPlan.documentedRings());
        boolean[] expectedMossy = {true, false, true, true, true, false, true, true, true};
        for (int index = 0; index < DOCUMENTED.length; index++) {
            int x = DOCUMENTED[index][0];
            int z = DOCUMENTED[index][1];
            assertEquals(expectedMossy[index], SpiralPlan.isMossy(x, z, 0),
                    "column (" + x + ", " + z + ")");
            assertEquals(SpiralPlan.documentedRings().get(index), SpiralPlan.ring(x, z, 0));
        }
    }

    @Test
    @DisplayName("a mossy ring is a closed square, and the grass ring between is one block")
    void ringsAreSquares() {
        for (int r = 0; r <= 6; r += 2) {
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    int ring = SpiralPlan.ring(x, z, 0);
                    assertEquals(Math.max(Math.abs(x), Math.abs(z)), ring);
                    if (ring == r) {
                        assertTrue(SpiralPlan.isMossy(x, z, 0), "corner/edge of ring " + r);
                    }
                }
            }
        }
        // the ring sequence lists each even ring's columns, and nothing from odd rings
        List<net.minecraft.core.BlockPos> sequence = SpiralPlan.mossySequence(4, 0);
        assertFalse(sequence.isEmpty());
        for (net.minecraft.core.BlockPos column : sequence) {
            assertTrue(SpiralPlan.isMossy(column.getX(), column.getZ(), 0));
            assertEquals(SpiralPlan.GROUND_Y, column.getY());
            assertTrue(SpiralPlan.ring(column.getX(), column.getZ(), 0) <= 4);
        }
        assertEquals(49, sequence.size(),
                "ring 0 = 1 column, ring 2 = 16, ring 4 = 32 -> 49, got " + sequence);
    }

    @Test
    @DisplayName("G31 registers as 'spiral' and spawns on the mossy centre")
    void registersAsSpiral() {
        SpecialDimensionRegistry.clear();
        SpecialDimensions.resetBootstrapForTests();
        SpecialDimensions.bootstrap();

        SpecialDimension spiral = SpecialDimensions.forId(SpecialDimensionIds.G31);
        assertNotNull(spiral, "g31.G31Dimension must be found by the bootstrap");
        assertEquals("spiral", spiral.name());
        assertEquals(0, G31Dimension.SPAWN.getX());
        assertEquals(SpiralPlan.MOSS_STAND_Y, G31Dimension.SPAWN.getY());
        assertEquals(0, G31Dimension.SPAWN.getZ());
        assertTrue(SpiralPlan.isMossy(0, 0, 0), "the spawn stands on the mossy centre");
        assertFalse(spiral.usesGeneratedBiomes());
    }
}
