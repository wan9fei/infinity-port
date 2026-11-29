package net.jhjack.infinity.world.special.g35;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link G35Grid}: the chunk-grid arithmetic of 20w14's rooms dimension.
 *
 * <p>Everything here is the original's {@code Math.floorMod(chunkX, 4)} logic — wall lines, door
 * columns, the one-block ceiling skylight and the room centres. The 3D placement needs a
 * {@code WorldGenLevel} and is exercised on the server; these tests pin the geometry it uses.
 */
class G35GridTest {

    @Test
    @DisplayName("walls sit on every 4th chunk line, including negative coordinates")
    void wallsAreEveryFourthChunk() {
        for (int chunk = -9; chunk <= 9; chunk++) {
            boolean expected = Math.floorMod(chunk, 4) == 0;
            assertEquals(expected, G35Grid.xWall(chunk), "xWall(" + chunk + ")");
            assertEquals(expected, G35Grid.zWall(chunk), "zWall(" + chunk + ")");
        }
        assertTrue(G35Grid.xWall(0));
        assertTrue(G35Grid.xWall(4));
        assertTrue(G35Grid.xWall(-4), "floorMod(-4, 4) == 0");
        assertFalse(G35Grid.xWall(1));
        assertFalse(G35Grid.xWall(-1), "floorMod(-1, 4) == 3");
    }

    @Test
    @DisplayName("door columns are the 2-mod-4 chunk lines")
    void doorColumnsAreTwoModFour() {
        for (int chunk = -9; chunk <= 9; chunk++) {
            boolean expected = Math.floorMod(chunk, 4) == 2;
            assertEquals(expected, G35Grid.xDoorColumn(chunk), "xDoorColumn(" + chunk + ")");
            assertEquals(expected, G35Grid.zDoorColumn(chunk), "zDoorColumn(" + chunk + ")");
        }
    }

    @Test
    @DisplayName("a chunk has at most one door: an x-wall door or a z-wall door, never both")
    void atMostOneDoorPerChunk() {
        for (int chunkX = -8; chunkX <= 8; chunkX++) {
            for (int chunkZ = -8; chunkZ <= 8; chunkZ++) {
                boolean xDoor = G35Grid.hasXWallDoor(chunkX, chunkZ);
                boolean zDoor = G35Grid.hasZWallDoor(chunkX, chunkZ);
                assertFalse(xDoor && zDoor, "chunk (" + chunkX + "," + chunkZ + ") has two doors");
                if (xDoor) {
                    assertTrue(G35Grid.xWall(chunkX), "the x door needs the x wall");
                    assertTrue(G35Grid.zDoorColumn(chunkZ), "the x door needs a door column");
                }
                if (zDoor) {
                    assertTrue(G35Grid.zWall(chunkZ), "the z door needs the z wall");
                    assertTrue(G35Grid.xDoorColumn(chunkX), "the z door needs a door column");
                }
            }
        }
    }

    @Test
    @DisplayName("the room grid has exactly four doors per room")
    void fourDoorsPerRoom() {
        // Room (0,0) is bounded by the walls at chunk 0 and chunk 4 on both axes; its four doors are
        // the two on the x walls (chunkX 0 and 4, chunkZ 2) and the two on the z walls (chunkZ 0 and 4,
        // chunkX 2).
        List<String> doors = new ArrayList<>();
        for (int chunkX = 0; chunkX <= 4; chunkX++) {
            for (int chunkZ = 0; chunkZ <= 4; chunkZ++) {
                if (G35Grid.hasXWallDoor(chunkX, chunkZ)
                        || G35Grid.hasZWallDoor(chunkX, chunkZ)) {
                    doors.add("(" + chunkX + "," + chunkZ + ")");
                }
            }
        }
        assertEquals(List.of("(0,2)", "(2,0)", "(2,4)", "(4,2)"), doors);
    }

    @Test
    @DisplayName("the one-block ceiling skylight is at the 2-mod-4 corner of a room")
    void skylightIsInTheMiddleOfTheRoom() {
        for (int chunkX = -8; chunkX <= 8; chunkX++) {
            for (int chunkZ = -8; chunkZ <= 8; chunkZ++) {
                boolean expected = Math.floorMod(chunkX, 4) == 2 && Math.floorMod(chunkZ, 4) == 2;
                assertEquals(expected, G35Grid.ceilingSkylight(chunkX, chunkZ),
                        "ceilingSkylight(" + chunkX + "," + chunkZ + ")");
            }
        }
        assertTrue(G35Grid.ceilingSkylight(2, 2));
        assertTrue(G35Grid.ceilingSkylight(-2, 6), "negative chunk coordinates work too");
        assertFalse(G35Grid.ceilingSkylight(4, 2), "a wall chunk has no skylight");
        assertFalse(G35Grid.ceilingSkylight(2, 4));
    }

    @Test
    @DisplayName("room centres are 32 blocks into each 64-block room")
    void roomCentres() {
        BlockPos first = G35Grid.roomCenter(0, 0);
        assertEquals(32, first.getX());
        assertEquals(32, first.getZ());
        assertEquals(0, first.getY(), "y is a placeholder, the caller supplies the surface");

        BlockPos negative = G35Grid.roomCenter(-1, -1);
        assertEquals(-32, negative.getX());
        assertEquals(-32, negative.getZ());

        assertEquals(96, G35Grid.roomCenter(1, 1).getX());
        assertEquals(96, G35Grid.roomCenter(1, 1).getZ());
    }

    @Test
    @DisplayName("roomIndex is floorDiv by 64")
    void roomIndices() {
        assertEquals(0, G35Grid.roomIndex(0));
        assertEquals(0, G35Grid.roomIndex(63));
        assertEquals(1, G35Grid.roomIndex(64));
        assertEquals(-1, G35Grid.roomIndex(-1));
        assertEquals(-1, G35Grid.roomIndex(-64));
        assertEquals(-2, G35Grid.roomIndex(-65));
        // The first room is inside the walls at 0 and 64, so its centre is in room 0.
        assertEquals(0, G35Grid.roomIndex(G35Grid.roomCenter(0, 0).getX()));
    }

    @Test
    @DisplayName("the constants are the 1.16 values the port documents")
    void originalConstants() {
        assertEquals(255, G35Grid.CEILING_Y, "1.16 build limit - 1 (the original's ceiling)");
        assertEquals(4, G35Grid.CHUNKS_PER_ROOM);
        assertEquals(64, G35Grid.BLOCKS_PER_ROOM);
        assertEquals(2, G35Grid.DOOR_OFFSET);
    }

    @Test
    @DisplayName("in 26.3 the ceiling is the build limit, not the literal y=255")
    void ceilingIsTheBuildLimit() {
        // 1.16: height 256 -> ceiling 255. 26.3 overworld: -64..319 -> ceiling 319.
        assertEquals(319, G35Grid.ceilingY(319));
        assertEquals(255, G35Grid.ceilingY(255), "the same rule in a 1.16-sized world");
        // The original's y = 255 stays available as the reference constant.
        assertEquals(G35Grid.CEILING_Y, G35Grid.ceilingY(255));
    }

    @Test
    @DisplayName("the door sits on the first air block above the wall column's surface")
    void doorHeight() {
        assertEquals(65, G35Grid.doorLowerY(64));
        assertEquals(145, G35Grid.doorLowerY(144));
        // The 1.16 original measured the surface after writing the wall, i.e. the wall top: this is why
        // the port measures it first (see G35RoomsPass).
        assertEquals(G35Grid.CEILING_Y + 1, G35Grid.doorLowerY(G35Grid.CEILING_Y));
    }
}
