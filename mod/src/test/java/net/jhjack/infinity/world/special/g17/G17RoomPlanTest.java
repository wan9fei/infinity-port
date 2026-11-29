package net.jhjack.infinity.world.special.g17;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for G17 ({@code perfection}): the "every 10 blocks" room grid, the cobblestone
 * fill bounds and the floor/ceiling layers of the original {@code G17.Generator}.
 */
class G17RoomPlanTest {

    @Test
    @DisplayName("rooms start on every 10th block, negative coordinates included")
    void roomColumns() {
        assertTrue(G17RoomPlan.isRoomColumn(0));
        assertTrue(G17RoomPlan.isRoomColumn(10));
        assertTrue(G17RoomPlan.isRoomColumn(-10));
        assertTrue(G17RoomPlan.isRoomColumn(20));
        assertFalse(G17RoomPlan.isRoomColumn(1));
        assertFalse(G17RoomPlan.isRoomColumn(9));
        assertFalse(G17RoomPlan.isRoomColumn(-1));
        assertTrue(G17RoomPlan.hasRoomAt(10, 30));
        assertFalse(G17RoomPlan.hasRoomAt(10, 31));
    }

    @Test
    @DisplayName("chunk (0,0) gets 4 rooms: (0|10, 0|10)")
    void roomsInFirstChunk() {
        List<BlockPos> rooms = G17RoomPlan.rooms(0, 0);
        assertEquals(4, rooms.size());
        assertEquals(new BlockPos(0, 64, 0), rooms.get(0));
        assertEquals(new BlockPos(0, 64, 10), rooms.get(1));
        assertEquals(new BlockPos(10, 64, 0), rooms.get(2));
        assertEquals(new BlockPos(10, 64, 10), rooms.get(3));
        assertEquals(G17RoomPlan.maxRoomsPerChunk(), rooms.size());
    }

    @Test
    @DisplayName("chunk (1,1) gets the rooms at x/z = 20 and 30")
    void roomsInSecondChunk() {
        List<BlockPos> rooms = G17RoomPlan.rooms(1, 1);
        assertEquals(4, rooms.size());
        assertEquals(new BlockPos(20, 64, 20), rooms.get(0));
        assertEquals(new BlockPos(20, 64, 30), rooms.get(1));
        assertEquals(new BlockPos(30, 64, 20), rooms.get(2));
        assertEquals(new BlockPos(30, 64, 30), rooms.get(3));
    }

    @Test
    @DisplayName("a chunk column set with a single multiple of 10 gets exactly one room")
    void chunkWithOneRoom() {
        // chunk x = 2 covers 32..47: only 40 is a multiple of 10 -> a single room at (40, 64, 40).
        List<BlockPos> rooms = G17RoomPlan.rooms(2, 2);
        assertEquals(1, rooms.size());
        assertEquals(new BlockPos(40, 64, 40), rooms.get(0));

        // Every 16-wide interval contains at least one multiple of 10, so no chunk is empty.
        for (int chunk = -4; chunk <= 4; chunk++) {
            assertFalse(G17RoomPlan.rooms(chunk, chunk).isEmpty(),
                    "chunk " + chunk + " must contain at least one room");
            assertTrue(G17RoomPlan.rooms(chunk, chunk).size() <= G17RoomPlan.maxRoomsPerChunk());
        }
    }

    @Test
    @DisplayName("floor y=63, room y=64, ceiling y=68")
    void layers() {
        assertEquals(64, G17RoomPlan.FILL_HEIGHT);
        assertEquals(63, G17RoomPlan.FLOOR_Y);
        assertEquals(64, G17RoomPlan.ROOM_Y);
        assertEquals(68, G17RoomPlan.CEILING_Y);
        assertEquals(5, G17RoomPlan.SIZE_Y);
        assertEquals(10, G17RoomPlan.SIZE_X);
        assertEquals(10, G17RoomPlan.SIZE_Z);

        assertTrue(G17RoomPlan.isFilled(0));
        assertTrue(G17RoomPlan.isFilled(63));
        assertFalse(G17RoomPlan.isFilled(64));
        assertTrue(G17RoomPlan.isRoomLayer(64));
        assertTrue(G17RoomPlan.isRoomLayer(68));
        assertFalse(G17RoomPlan.isRoomLayer(69));
        assertEquals(64, G17RoomPlan.baseHeight());
    }

    @Test
    @DisplayName("the dimension exposes the original's constants")
    void dimensionConstants() {
        assertEquals(SpecialDimensionIds.G17, G17Dimension.instance().id());
        assertEquals("perfection", G17Dimension.instance().name());
        assertEquals(0, G17Dimension.MIN_Y);
        assertEquals(256, G17Dimension.HEIGHT);
        assertEquals(0.0F, G17Dimension.AMBIENT_LIGHT,
                "G17 passes 0.0 to SpecialDimensionBase, unlike the other batch-D worlds");
        assertTrue(G17Dimension.instance().usesGeneratedBiomes(),
                "perfection keeps the ordinary biome source");
        assertEquals(30, G17RoomPlan.SPAWN_HEIGHT);
    }
}
