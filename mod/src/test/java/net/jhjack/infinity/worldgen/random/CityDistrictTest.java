package net.jhjack.infinity.worldgen.random;

import net.jhjack.infinity.core.DimHash;
import net.jhjack.infinity.core.DimensionSpec;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Random;

import static net.jhjack.infinity.worldgen.random.CityDistrict.*;
import static org.junit.jupiter.api.Assertions.*;

class CityDistrictTest {
    private static final long SEED = DimensionSpec.from(DimHash.hash("test_dimension:megastructure")).generatorSeed();

    @Test
    void tourUsesOneContinuousWorld() {
        assertEquals(Kind.AVENUE, at(SEED, 0, 0).kind());
        assertEquals(Kind.FOUNDRY, at(SEED, PITCH, 0).kind());
        assertEquals(Kind.SPONGE, at(SEED, -PITCH, 0).kind());
        assertEquals(Kind.DRIFT, at(SEED, 0, -PITCH).kind());
        assertEquals(Kind.RING, at(SEED, PITCH, PITCH).kind());
        assertEquals(Kind.HIGHLANDS, at(SEED, -15, 1578).kind());
        assertEquals(-PITCH, at(SEED, -1537, 0).x());
        assertEquals(0, at(SEED, -1536, 0).x());
        assertEquals(PITCH, at(SEED, 1536, 0).x());
        assertNotEquals(at(SEED, 0, 0).seed(), at(SEED + 1, 0, 0).seed());
    }

    @Test
    void everyCentralCellCanBeHighlandsOrAnyRotatedCity() {
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
            int x = a * PITCH, z = b * PITCH;
            assertEquals(at(SEED, x, z), at(SEED, x, z, false));
            var plain = EnumSet.noneOf(Kind.class);
            var rotated = EnumSet.noneOf(Kind.class);
            for (long seed = SEED; seed < SEED + 256; seed++) {
                var district = at(seed, x, z, true);
                (district.turned() ? rotated : plain).add(district.kind());
                assertEquals(district, at(seed, district.x(), district.z(), true));
                if (district.kind() == Kind.HIGHLANDS) continue;
                int dx = Math.abs(district.x() - x), dz = Math.abs(district.z() - z);
                assertTrue(dx >= 48 && dz >= 48);
                assertEquals(0, (dx | dz) % 16);
                int width = district.turned() ? district.kind().length : district.kind().width;
                int length = district.turned() ? district.kind().width : district.kind().length;
                // The widest small landmark and its 96-block gap must fit before the cell seam.
                assertTrue(dx + width + 71 + 96 < PITCH / 2);
                assertTrue(dz + length + 71 + 96 < PITCH / 2);
            }
            assertEquals(EnumSet.allOf(Kind.class), plain);
            assertEquals(EnumSet.complementOf(EnumSet.of(Kind.HIGHLANDS)), rotated);
        }
    }

    @Test
    void shiftedBasinFollowsTheActualSiteAndStaysSmoothAcrossCellBoundaries() {
        var field = new MountainField(SEED, BOTTOM, HEIGHT, 128, true);
        for (int x = -4 * PITCH; x <= 4 * PITCH; x += PITCH) {
            for (int z = -4 * PITCH; z <= 4 * PITCH; z += PITCH) {
                var city = at(SEED, x, z, true);
                if (city.kind() != Kind.HIGHLANDS) {
                    assertTrue(Math.abs(field.groundAt(city.x(), city.z()) - 169) <= 8);
                }
                int edgeX = x + PITCH / 2, edgeZ = z + PITCH / 2;
                for (int d = -PITCH / 2; d <= PITCH / 2; d += 32) {
                    assertTrue(Math.abs(field.elevation(edgeX - 1, z + d)
                            - field.elevation(edgeX, z + d)) < 5);
                    assertTrue(Math.abs(field.elevation(x + d, edgeZ - 1)
                            - field.elevation(x + d, edgeZ)) < 5);
                }
            }
        }
    }

    @Test
    void bothSidesOfTheAvenueRunFor160Chunks() {
        var site = at(SEED, 0, 0);
        var column = new CityColumn(site);
        for (int z = -HALF_WALL; z < HALF_WALL; z++) {
            for (int x : new int[]{97, -98}) {
                column.build(x, z);
                assertTrue(column.end() >= 624, "missing roof at " + x + "," + z);
                assertNotEquals(CityColumn.EMPTY, column.material(0));
            }
        }
        column.build(97, HALF_WALL);
        assertTrue(column.start() > column.end());
    }

    @Test
    void tourPointsHaveRealDecksAndHeadroom() {
        for (int[] stop : new int[][]{{0, 0, 0}, {0, 64, 80}, {102, 64, 128}, {33, 64, 744},
                {336, 0, 0}, {PITCH, 34, 0}, {PITCH + 78, 34, 321},
                {-PITCH + 464, 0, 320}, {0, -PITCH, 0}, {0, -PITCH, 224},
                {PITCH, PITCH, 0}, {PITCH + 114, PITCH + 5, 384}}) {
            CityColumn column = new CityColumn(at(SEED, stop[0], stop[1]));
            column.build(stop[0], stop[1]);
            assertNotEquals(0, column.material(stop[2]));
            assertEquals(0, column.material(stop[2] + 1));
            assertEquals(0, column.material(stop[2] + 2));
        }
    }

    @Test
    void rooftopHasAProtectedGlassBalconyOnEachSide() {
        var c = new CityColumn(at(SEED, 0, 0));
        for (int side : new int[]{1, -1}) for (int z = 55; z <= 73; z++) {
            for (int x = 32; x <= 44; x++) {
                c.build(sideX(x, side), z);
                if (x == 32) assertEquals(CityColumn.CLEAR, c.material(745));
                else clearPassage(c, 744, x, z);
                if (x <= 35) assertEquals(CityColumn.CLEAR, c.material(744));
                assertNotEquals(CityColumn.EMPTY, c.material(753));
            }
        }
    }

    @Test
    void galleriesMeetTheDecksOnBothSidesOfEveryBay() {
        var c = new CityColumn(at(SEED, 0, 0));
        for (int bay = -10; bay < 10; bay++) {
            int z = 128 * bay + 64;
            for (int side : new int[]{-1, 1}) {
                int front = stairFront(c, side, z - 24);
                for (int x = 0; x < 560; x++) {
                    c.build(sideX(x, side), z);
                    clearPassage(c, 0, x, z);
                    if (x >= front + 16) clearPassage(c, 128, x, z);
                }
                int count = 0;
                for (int h : new int[]{40, 80, 136, 176, 304, 352, 400, 448, 568}) {
                    c.build(0, z);
                    if (c.material(h) == CityColumn.EMPTY) continue;
                    count++;
                    for (int x = 0; x < front + 18; x++) {
                        c.build(sideX(x, side), z);
                        clearPassage(c, h, x, z);
                    }
                }
                assertTrue(count == 2 || count == 3, "wrong number of crossings at " + z);
            }
        }
    }

    @Test
    void ringCityHasThroughStreetsAndASixTurnAscent() {
        var c = new CityColumn(at(SEED, PITCH, PITCH));
        for (int a = -795; a <= 795; a++) for (boolean ns : new boolean[]{false, true}) {
            int x = ns ? 0 : a, z = ns ? a : 0;
            c.build(PITCH + x, PITCH + z);
            clearPassage(c, 0, x, z);
            if (Math.abs(a) >= 194 && Math.abs(a) <= 684) {
                clearPassage(c, 192, x, z);
                clearPassage(c, 384, x, z);
            }
        }
        int h = 0;
        for (int step = 0; step <= 6 * 1024; step++) {
            double theta = step * Math.TAU / 1024;
            int x = (int) Math.round(122 * Math.cos(theta));
            int z = (int) Math.round(122 * Math.sin(theta));
            c.build(PITCH + x, PITCH + z);
            if (c.material(h + 1) != CityColumn.EMPTY) h++;
            clearPassage(c, h, x, z);
        }
        assertEquals(384, h);
        // Guidance at the first and last points of every turn must not obstruct the ascent.
        for (int start : new int[]{117, 126}) {
            c.build(PITCH + start, PITCH);
            for (int deck = 0; deck <= 384; deck += 64) {
                assertEquals(CityColumn.LAMP, c.material(deck));
                clearPassage(c, deck, start, 0);
            }
        }
        for (int step = 0; step <= 8192; step++) {
            double theta = step * Math.TAU / 8192;
            int x = (int) Math.round(737 * Math.cos(theta));
            int z = (int) Math.round(737 * Math.sin(theta));
            c.build(PITCH + x, PITCH + z);
            clearPassage(c, 432, x, z);
        }
    }

    @Test
    void alternatingFlightsHaveHeadroomAndLevelLandingsUpToTheRoof() {
        var c = new CityColumn(at(SEED, 0, 0));
        for (int bay = -10; bay < 10; bay++) for (int side : new int[]{-1, 1}) {
            int z = 128 * bay + 40;
            int front = stairFront(c, side, z);
            c.build(sideX(front + 12, side), z - 2);
            int roof = c.end();
            assertTrue(roof >= 624);
            // Check the entire staircase a column at a time to avoid generating a block
            // column over again for each storey.
            for (int lane = 0; lane < 8; lane++) for (int i = -1; i <= 8; i++) {
                int x = sideX(front + 8 + lane, side);
                boolean forward = lane < 4;
                c.build(x, z + (forward ? i : 7 - i));
                for (int y = forward ? 0 : 8; y < roof; y += 16) {
                    int floor = y + Math.min(8, i + 1);
                    clearPassage(c, floor, x, z + i);
                    if (i >= 0 && i < 8) {
                        assertEquals(forward ? CityColumn.STAIR : CityColumn.RETURN, c.material(floor));
                    }
                }
            }
        }
    }

    private static int sideX(int x, int side) { return side > 0 ? x : -1 - x; }

    private static int stairFront(CityColumn c, int side, int z) {
        for (int front = 56; front <= 68; front += 4) {
            c.build(sideX(front + 8, side), z);
            if (c.material(1) == CityColumn.STAIR) return front;
        }
        throw new AssertionError("missing first step at " + side + ", " + z);
    }

    private static void clearPassage(CityColumn c, int floor, int x, int z) {
        if (c.material(floor) == CityColumn.EMPTY || c.material(floor + 1) != CityColumn.EMPTY
                || c.material(floor + 2) != CityColumn.EMPTY) {
            fail("blocked or missing floor at " + x + "/" + floor + "/" + z
                    + " materials " + c.material(floor) + "," + c.material(floor + 1) + "," + c.material(floor + 2));
        }
    }

    @Test
    void fiveLevelsOfOpeningsReachTheOppositeFace() {
        for (int side = SPONGE; side >= 9; side /= 3) {
            for (int i = 0; i < SPONGE; i++) assertFalse(GiantLattice.present(i, side / 2, side / 2));
        }
        assertTrue(GiantLattice.present(728, 0, 728));
        assertFalse(GiantLattice.present(729, 0, 728));
        assertFalse(GiantLattice.present(0, -1, 0));
        assertTrue(GiantLattice.present(0, 364, 0));
    }

    @Test
    void perChunkBuffersRespectHeightsAndDoNotLeakIntoTheNextColumn() {
        var random = new Random(5382993L);
        for (int[] center : new int[][]{{0, 0}, {PITCH, 0}, {-PITCH, 0}, {0, -PITCH},
                {PITCH, PITCH}, {7 * PITCH, 9 * PITCH}}) {
            var district = at(SEED, center[0], center[1]);
            var column = new CityColumn(district);
            for (int i = 0; i < 1600; i++) {
                int x = center[0] + random.nextInt(-800, 800);
                int z = center[1] + random.nextInt(-1300, 1300);
                column.build(x, z);
                int offset = DECK + HEIGHT * 3 / 16;
                assertTrue(column.start() >= -offset && column.end() + offset < HEIGHT);
                int a = probe(column);
                column.build(center[0], center[1]);
                column.build(x, z);
                assertEquals(a, probe(column));
            }
        }
    }

    private static int probe(CityColumn column) {
        int hash = 1;
        for (int y = -CityColumn.BELOW; y <= CityColumn.HIGH; y++) hash = 31 * hash + column.material(y);
        return hash;
    }

    @Test
    void terrainRemainsContinuousBetweenTheStreetsAndHighlands() {
        var field = new MountainField(SEED, BOTTOM, HEIGHT, 128);
        for (int z = -1280; z < 1280; z += 32) {
            assertTrue(Math.abs(field.groundAt(0, z) - 169) <= 8);
            double edge = field.elevation(640, z);
            assertTrue(Math.abs(field.elevation(639, z) - edge) < 0.5);
        }
        for (int x = -8192; x <= 8192; x += 32) {
            for (int z : new int[]{-1536, 1536, 4608}) {
                assertTrue(Math.abs(field.elevation(x, z) - field.elevation(x, z - 1)) < 5.0);
            }
        }
    }
}
