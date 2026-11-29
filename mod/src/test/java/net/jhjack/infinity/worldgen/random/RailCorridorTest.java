package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure geometry contract of the M42-G rail-corridor sample ({@link RailCorridor}).
 *
 * <p>No bootstrap: the geometry is integer arithmetic only. The block writer is covered separately in
 * {@code RailCorridorBlockTest}.
 */
class RailCorridorTest {

    /** An ordinary X: no station, no rail break, no lamp. */
    private static final int ORDINARY_X = 37;

    /**
     * The common period of the rail-break pattern (96), the station spacing (512) and the lamp
     * spacing (16): {@code lcm(96, 512) = 1536}.
     */
    private static final int PERIOD = 1536;

    @Test
    @DisplayName("normal cross-section is constant: floor, walls, ceiling, interior air")
    void normalCrossSection() {
        for (int z = -RailCorridor.HALF_WIDTH; z <= RailCorridor.HALF_WIDTH; z++) {
            assertEquals(RailCorridor.Part.COBBLESTONE,
                    RailCorridor.partAt(ORDINARY_X, RailCorridor.FLOOR_Y, z),
                    "floor at z=" + z);
            assertEquals(RailCorridor.Part.COBBLESTONE,
                    RailCorridor.partAt(ORDINARY_X, RailCorridor.CEILING_Y, z),
                    "ceiling at z=" + z);
        }
        for (int y = RailCorridor.RAIL_Y; y < RailCorridor.CEILING_Y; y++) {
            for (int z : new int[]{-RailCorridor.HALF_WIDTH, RailCorridor.HALF_WIDTH}) {
                assertEquals(RailCorridor.Part.COBBLESTONE,
                        RailCorridor.partAt(ORDINARY_X, y, z), "wall at y=" + y + " z=" + z);
            }
        }
        // Inside the tunnel, above the rails, is air (no block written).
        assertEquals(RailCorridor.Part.AIR,
                RailCorridor.partAt(ORDINARY_X, RailCorridor.RAIL_Y, 1));
        assertEquals(RailCorridor.Part.AIR,
                RailCorridor.partAt(ORDINARY_X, RailCorridor.CEILING_Y - 2, 0));
        for (int z = RailCorridor.HALF_WIDTH + 1; z <= RailCorridor.HALF_WIDTH + 4; z++) {
            assertEquals(RailCorridor.Part.NONE,
                    RailCorridor.partAt(ORDINARY_X, RailCorridor.FLOOR_Y, z),
                    "outside the tunnel band is void at z=" + z);
        }
        assertEquals(RailCorridor.Part.NONE,
                RailCorridor.partAt(ORDINARY_X, RailCorridor.CEILING_Y + 1, 0));
        assertEquals(RailCorridor.Part.NONE,
                RailCorridor.partAt(ORDINARY_X, RailCorridor.FLOOR_Y - 1, 0));
    }

    @Test
    @DisplayName("exactly three parallel rails at z=-3, 0, +3 on the same Y")
    void threeParallelRails() {
        assertEquals(3, RailCorridor.RAIL_COUNT);
        int[] offsets = new int[RailCorridor.RAIL_COUNT];
        int count = 0;
        for (int z = -RailCorridor.HALF_WIDTH; z <= RailCorridor.HALF_WIDTH; z++) {
            if (RailCorridor.partAt(ORDINARY_X, RailCorridor.RAIL_Y, z) == RailCorridor.Part.RAIL) {
                assertTrue(count < RailCorridor.RAIL_COUNT, "more than three rail blocks?");
                offsets[count++] = z;
            }
        }
        assertEquals(RailCorridor.RAIL_COUNT, count);
        assertEquals(-3, offsets[0]);
        assertEquals(0, offsets[1]);
        assertEquals(3, offsets[2]);
        assertTrue(RailCorridor.isRailZ(0));
        assertFalse(RailCorridor.isRailZ(1));
    }

    @Test
    @DisplayName("deterministic breaks remove only the central rail, never at a station")
    void deterministicRailBreaks() {
        assertTrue(RailCorridor.isRailBreak(96));
        assertTrue(RailCorridor.isRailBreak(97));
        assertFalse(RailCorridor.isRailBreak(98));
        for (int x : new int[]{96, 97}) {
            assertEquals(RailCorridor.Part.AIR,
                    RailCorridor.partAt(x, RailCorridor.RAIL_Y, 0), "middle rail gap at x=" + x);
            assertEquals(RailCorridor.Part.RAIL,
                    RailCorridor.partAt(x, RailCorridor.RAIL_Y, -3), "side rail stays at x=" + x);
            assertEquals(RailCorridor.Part.RAIL,
                    RailCorridor.partAt(x, RailCorridor.RAIL_Y, 3), "side rail stays at x=" + x);
        }
        // Stations are the safe points: no break in the 17-block room, even where the break period
        // would otherwise hit (x=512 is both a multiple of 96? no, but x=0..8 covers 0).
        for (int x = -RailCorridor.STATION_HALF_LENGTH;
                x <= RailCorridor.STATION_HALF_LENGTH; x++) {
            assertFalse(RailCorridor.isRailBreak(x), "no break inside the station at x=" + x);
            assertEquals(RailCorridor.Part.RAIL,
                    RailCorridor.partAt(x, RailCorridor.RAIL_Y, 0), "station rail at x=" + x);
        }
    }

    @Test
    @DisplayName("the periodic station is wider, higher, has brick floor and corner lamps")
    void stationCrossSection() {
        assertTrue(RailCorridor.isStationX(0));
        assertTrue(RailCorridor.isStationX(8));
        assertTrue(RailCorridor.isStationX(-8));
        assertFalse(RailCorridor.isStationX(9));
        assertFalse(RailCorridor.isStationX(-9));
        assertEquals(0, RailCorridor.stationCenter(0));
        assertEquals(0, RailCorridor.stationCenter(8));
        assertEquals(0, RailCorridor.stationCenter(-8));
        assertEquals(512, RailCorridor.stationCenter(520));
        assertEquals(RailCorridor.STATION_HALF_WIDTH,
                RailCorridor.halfWidthAt(0));
        assertEquals(RailCorridor.HALF_WIDTH, RailCorridor.halfWidthAt(9));
        assertEquals(RailCorridor.STATION_CEILING_Y, RailCorridor.ceilingYAt(0));
        assertEquals(RailCorridor.CEILING_Y, RailCorridor.ceilingYAt(9));
        for (int z = -RailCorridor.STATION_HALF_WIDTH; z <= RailCorridor.STATION_HALF_WIDTH; z++) {
            assertEquals(RailCorridor.Part.STONE_BRICKS,
                    RailCorridor.partAt(0, RailCorridor.FLOOR_Y, z), "station floor at z=" + z);
            assertEquals(RailCorridor.Part.COBBLESTONE,
                    RailCorridor.partAt(0, RailCorridor.STATION_CEILING_Y, z),
                    "station ceiling at z=" + z);
        }
        for (int y = RailCorridor.RAIL_Y; y < RailCorridor.STATION_CEILING_Y; y++) {
            assertEquals(RailCorridor.Part.COBBLESTONE,
                    RailCorridor.partAt(0, y, RailCorridor.STATION_HALF_WIDTH));
            assertEquals(RailCorridor.Part.COBBLESTONE,
                    RailCorridor.partAt(0, y, -RailCorridor.STATION_HALF_WIDTH));
        }
        // Four glowstone corner lamps, 2 blocks inside the walls and 2 blocks from the ends.
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                assertEquals(RailCorridor.Part.GLOWSTONE,
                        RailCorridor.partAt(sx * 6, RailCorridor.STATION_CEILING_Y - 1, sz * 7));
            }
        }
        assertEquals(21, RailCorridor.widthAt(0));
        assertEquals(13, RailCorridor.widthAt(9));
    }

    @Test
    @DisplayName("geometry is periodic: shift by the break period gives the same cross-section")
    void periodicAndDeterministic() {
        assertEquals(0, PERIOD % RailCorridor.RAIL_BREAK_SPACING);
        assertEquals(0, PERIOD % RailCorridor.STATION_SPACING);
        assertEquals(0, PERIOD % RailCorridor.LAMP_SPACING);
        for (int x = ORDINARY_X; x < ORDINARY_X + 30; x++) {
            for (int y = RailCorridor.FLOOR_Y; y <= RailCorridor.CEILING_Y; y++) {
                for (int z = -RailCorridor.HALF_WIDTH; z <= RailCorridor.HALF_WIDTH; z++) {
                    RailCorridor.Part first = RailCorridor.partAt(x, y, z);
                    assertEquals(first, RailCorridor.partAt(x, y, z), "pure function");
                    assertEquals(first, RailCorridor.partAt(x + RailCorridor.RAIL_BREAK_SPACING,
                            y, z), "period " + RailCorridor.RAIL_BREAK_SPACING + " at x=" + x);
                    assertEquals(first, RailCorridor.partAt(x + PERIOD, y, z),
                            "period repeats " + PERIOD + " blocks away at x=" + x);
                }
            }
        }
    }

    @Test
    @DisplayName("the corridor exists arbitrarily far along +X")
    void infiniteAlongX() {
        int far = 1_000_000;
        assertEquals(RailCorridor.Part.COBBLESTONE,
                RailCorridor.partAt(far, RailCorridor.FLOOR_Y, 0));
        assertEquals(RailCorridor.Part.RAIL, RailCorridor.partAt(far, RailCorridor.RAIL_Y, -3));
        assertEquals(RailCorridor.Part.COBBLESTONE,
                RailCorridor.partAt(far + 12345, RailCorridor.CEILING_Y, 0));
        // Stations never overlap: the room is 17 blocks long and the spacing is 512.
        assertTrue(2 * RailCorridor.STATION_HALF_LENGTH + 1 < RailCorridor.STATION_SPACING);
        // The single bedrock safety floor exists at the box bottom, outside the corridor too.
        assertEquals(-64, RailCorridor.topSolidY(far, 100, -64));
        assertEquals(RailCorridor.CEILING_Y, RailCorridor.topSolidY(far, 0, -64));
        assertEquals(RailCorridor.STATION_CEILING_Y, RailCorridor.topSolidY(0, 0, -64));
    }
}
