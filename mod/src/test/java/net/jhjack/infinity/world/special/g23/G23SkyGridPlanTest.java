package net.jhjack.infinity.world.special.g23;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link G23SkyGridPlan}: the SethBling grid predicate, the local offsets and the
 * per-chunk RNG seed of the original {@code G23.Generator}.
 */
class G23SkyGridPlanTest {

    @Test
    @DisplayName("a chunk carries 4 * 64 * 4 = 1024 grid cells")
    void cellCount() {
        assertEquals(4, G23SkyGridPlan.SPACING);
        assertEquals(4, G23SkyGridPlan.CELLS_PER_AXIS);
        assertEquals(64, G23SkyGridPlan.LAYERS);
        assertEquals(1024, G23SkyGridPlan.BLOCKS_PER_CHUNK);
        assertEquals(256, G23SkyGridPlan.GEN_DEPTH);
        assertEquals(G23SkyGridPlan.GEN_DEPTH / G23SkyGridPlan.SPACING, G23SkyGridPlan.LAYERS);
    }

    @Test
    @DisplayName("isGridPoint is every fourth block on x, y and z, inside the 256-tall world")
    void gridPredicate() {
        assertTrue(G23SkyGridPlan.isGridPoint(0, 0, 0));
        assertTrue(G23SkyGridPlan.isGridPoint(4, 4, 4));
        assertTrue(G23SkyGridPlan.isGridPoint(12, 252, 8));
        assertTrue(G23SkyGridPlan.isGridPoint(-4, 8, -8), "negative coordinates keep the grid");
        assertTrue(G23SkyGridPlan.isGridPoint(48, 100, 48));
        // Missing one axis is not a grid point.
        assertEquals(false, G23SkyGridPlan.isGridPoint(3, 0, 0));
        assertEquals(false, G23SkyGridPlan.isGridPoint(0, 0, 3));
        assertEquals(false, G23SkyGridPlan.isGridPoint(0, 1, 0));
        // Outside the 1.16 world.
        assertEquals(false, G23SkyGridPlan.isGridPoint(0, 256, 0));
        assertEquals(false, G23SkyGridPlan.isGridPoint(0, -4, 0));
        // Spacing boundaries.
        assertTrue(G23SkyGridPlan.isGridPoint(0, 255 - 3, 0));
    }

    @Test
    @DisplayName("local offsets are 0, 4, 8, 12 and out-of-range indices are rejected")
    void localOffsets() {
        int[] offsets = G23SkyGridPlan.localOffsets();
        assertEquals(4, offsets.length);
        assertEquals(0, offsets[0]);
        assertEquals(4, offsets[1]);
        assertEquals(8, offsets[2]);
        assertEquals(12, offsets[3]);
        for (int index = 0; index < 4; index++) {
            assertEquals(offsets[index], G23SkyGridPlan.localOffset(index));
        }
        assertThrows(IllegalArgumentException.class, () -> G23SkyGridPlan.localOffset(4));
        assertThrows(IllegalArgumentException.class, () -> G23SkyGridPlan.localOffset(-1));
    }

    @Test
    @DisplayName("layer 32 is y = 128, like the original's j loop")
    void layerY() {
        assertEquals(0, G23SkyGridPlan.layerY(0));
        assertEquals(128, G23SkyGridPlan.layerY(32));
        assertEquals(252, G23SkyGridPlan.layerY(63));
        assertThrows(IllegalArgumentException.class, () -> G23SkyGridPlan.layerY(64));
    }

    @Test
    @DisplayName("the per-chunk RNG seed depends on the chunk and on nothing else")
    void chunkSeed() {
        long origin = G23SkyGridPlan.chunkSeed(0, 0);
        assertEquals(origin, G23SkyGridPlan.chunkSeed(0, 0), "must be deterministic");
        assertNotEquals(origin, G23SkyGridPlan.chunkSeed(1, 0));
        assertNotEquals(origin, G23SkyGridPlan.chunkSeed(0, 1));
        assertNotEquals(G23SkyGridPlan.chunkSeed(1, 0), G23SkyGridPlan.chunkSeed(-1, 0));
    }

    @Test
    @DisplayName("the original spawn and base height are the constant 100")
    void constants() {
        assertEquals(100, G23SkyGridPlan.SPAWN_HEIGHT);
        assertEquals(100, G23SkyGridPlan.BASE_HEIGHT);
        assertEquals(0, G23SkyGridPlan.MIN_Y);
    }
}
