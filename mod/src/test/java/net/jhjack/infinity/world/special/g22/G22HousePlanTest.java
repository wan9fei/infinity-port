package net.jhjack.infinity.world.special.g22;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for G22 ({@code isolation}): Bob's house origin, the dirt plain, and the world
 * positions of the basement chests, the book boxes' room, the item frame and the mobs — all derived
 * from {@code house_of_bob.nbt} (see {@link G22HousePlan} for the template-relative values).
 */
class G22HousePlanTest {

    @Test
    @DisplayName("only chunk (0,0) places the house")
    void houseChunk() {
        assertTrue(G22HousePlan.isHouseChunk(0, 0));
        assertFalse(G22HousePlan.isHouseChunk(1, 0));
        assertFalse(G22HousePlan.isHouseChunk(0, -1));
        assertFalse(G22HousePlan.isHouseChunk(-1, -1));
    }

    @Test
    @DisplayName("the house origin (0, 60, 0) and size 11x14x12 are kept")
    void originAndSize() {
        assertEquals(new BlockPos(0, 60, 0), G22HousePlan.houseOrigin());
        assertEquals(11, G22HousePlan.SIZE_X);
        assertEquals(14, G22HousePlan.SIZE_Y);
        assertEquals(12, G22HousePlan.SIZE_Z);
        assertTrue(G22HousePlan.coversX(0));
        assertTrue(G22HousePlan.coversX(10));
        assertFalse(G22HousePlan.coversX(11));
        assertTrue(G22HousePlan.coversZ(11));
        assertFalse(G22HousePlan.coversZ(12));
    }

    @Test
    @DisplayName("the dirt plain fills y 0..63")
    void dirtPlain() {
        assertEquals(64, G22HousePlan.FILL_HEIGHT);
        assertEquals(63, G22HousePlan.FILL_TOP);
        assertTrue(G22HousePlan.isFilled(0));
        assertTrue(G22HousePlan.isFilled(63));
        assertFalse(G22HousePlan.isFilled(64));
        assertEquals(64, G22HousePlan.baseHeight());
    }

    @Test
    @DisplayName("two hidden chests at (3,60,3)/(3,60,4), three empty ones at (6,61,4..6)")
    void basementChests() {
        List<BlockPos> hidden = G22HousePlan.hiddenChests();
        assertEquals(2, hidden.size());
        assertEquals(new BlockPos(3, 60, 3), hidden.get(0));
        assertEquals(new BlockPos(3, 60, 4), hidden.get(1));

        List<BlockPos> empty = G22HousePlan.emptyChests();
        assertEquals(3, empty.size());
        assertEquals(new BlockPos(6, 61, 4), empty.get(0));
        assertEquals(new BlockPos(6, 61, 5), empty.get(1));
        assertEquals(new BlockPos(6, 61, 6), empty.get(2));

        assertEquals(10, G22HousePlan.BOOK_BOXES, "10 infinite book boxes in the basement");
    }

    @Test
    @DisplayName("the bed, the fine-item frame, Bob, the wolves and the signs are where the NBT says")
    void entitiesAndSigns() {
        List<BlockPos> bed = G22HousePlan.bed();
        assertEquals(new BlockPos(6, 68, 2), bed.get(0));
        assertEquals(new BlockPos(6, 68, 3), bed.get(1));

        // The item frame hangs above the bed (template-relative entity position (6.5, 9.5, 2.03)).
        assertEquals(new BlockPos(6, 69, 2), G22HousePlan.itemFrame());

        assertEquals(new BlockPos(8, 64, 2), G22HousePlan.villager());

        List<BlockPos> wolves = G22HousePlan.wolves();
        assertEquals(3, wolves.size());
        assertEquals(new BlockPos(6, 64, 8), wolves.get(0));
        assertEquals(new BlockPos(7, 64, 8), wolves.get(1));
        assertEquals(new BlockPos(8, 64, 8), wolves.get(2));

        assertEquals(new BlockPos(0, 65, 1), G22HousePlan.signGoAway());
        assertEquals(new BlockPos(0, 65, 9), G22HousePlan.signIngenReklam());
    }

    @Test
    @DisplayName("the dimension exposes the original's constants")
    void dimensionConstants() {
        assertEquals(SpecialDimensionIds.G22, G22Dimension.instance().id());
        assertEquals("isolation", G22Dimension.instance().name());
        assertEquals(0, G22Dimension.MIN_Y);
        assertEquals(256, G22Dimension.HEIGHT);
        assertEquals(1.0F, G22Dimension.AMBIENT_LIGHT);
        assertFalse(G22Dimension.instance().usesGeneratedBiomes(),
                "isolation uses a fixed the_void biome");
        assertEquals(30, G22HousePlan.SPAWN_HEIGHT);
        // No fixed spawn: the original inherits SpecialDimensionBase's normal spawn search.
        assertEquals(null, G22Dimension.instance().spawn());
    }
}
