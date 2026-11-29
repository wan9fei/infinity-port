package net.jhjack.infinity.world.special.g16;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for G16 ({@code library}): the 16-segment vertical stack, the chunk alignment and
 * the "every chunk, no spacing" rule of the original {@code G16.Generator}.
 */
class G16LibraryPlanTest {

    @Test
    @DisplayName("16 segments, y = 0, 16, …, 240, covering 0..255")
    void layers() {
        assertEquals(16, G16LibraryPlan.LAYERS);
        assertEquals(16, G16LibraryPlan.SEGMENT_SIZE);
        assertEquals(256, G16LibraryPlan.HEIGHT);
        assertEquals(0, G16LibraryPlan.layerY(0));
        assertEquals(16, G16LibraryPlan.layerY(1));
        assertEquals(240, G16LibraryPlan.layerY(15));
        assertEquals(15, G16LibraryPlan.layerOf(255));
        assertTrue(G16LibraryPlan.isLayerBase(0));
        assertTrue(G16LibraryPlan.isLayerBase(240));
        assertFalse(G16LibraryPlan.isLayerBase(8));
        assertFalse(G16LibraryPlan.isLayerBase(256));
        assertFalse(G16LibraryPlan.isLayerBase(-16));
    }

    @Test
    @DisplayName("a layer outside 0..15 is rejected")
    void layerRange() {
        assertThrows(IllegalArgumentException.class, () -> G16LibraryPlan.layerY(-1));
        assertThrows(IllegalArgumentException.class, () -> G16LibraryPlan.layerY(16));
    }

    @Test
    @DisplayName("every chunk places 16 segments at (16*cx, k*16, 16*cz)")
    void origins() {
        List<BlockPos> origins = G16LibraryPlan.origins(0, 0);
        assertEquals(16, origins.size());
        assertEquals(new BlockPos(0, 0, 0), origins.get(0));
        assertEquals(new BlockPos(0, 16, 0), origins.get(1));
        assertEquals(new BlockPos(0, 240, 0), origins.get(15));

        List<BlockPos> far = G16LibraryPlan.origins(-3, 7);
        assertEquals(new BlockPos(-48, 0, 112), far.get(0));
        assertEquals(new BlockPos(-48, 240, 112), far.get(15));
        // The template is exactly one chunk wide, so the vertical stack stays in its own column.
        assertEquals(0, Math.floorMod(far.get(0).getX(), 16));
        assertEquals(0, Math.floorMod(far.get(0).getZ(), 16));
    }

    @Test
    @DisplayName("there is no chunk condition and no spacing")
    void everyChunkPlaces() {
        for (int x = -2; x <= 2; x++) {
            assertTrue(G16LibraryPlan.placesInChunk(x, x * 3));
        }
        assertEquals(16 * 16 * 16 * 16, G16LibraryPlan.blocksPerChunk());
        assertEquals(256, G16LibraryPlan.HEIGHT);
    }

    @Test
    @DisplayName("the dimension exposes the original's constants")
    void dimensionConstants() {
        assertEquals(SpecialDimensionIds.G16, G16Dimension.instance().id());
        assertEquals("library", G16Dimension.instance().name());
        assertEquals(0, G16Dimension.MIN_Y);
        assertEquals(256, G16Dimension.HEIGHT);
        assertEquals(1.0F, G16Dimension.AMBIENT_LIGHT);
        assertFalse(G16Dimension.instance().usesGeneratedBiomes(),
                "library uses a fixed the_void biome");
        assertEquals(30, G16LibraryPlan.SPAWN_HEIGHT);
    }
}
