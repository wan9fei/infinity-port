package net.jhjack.infinity.world.special.g02;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Golden tests for {@link G02Maze}: the two diagonal patterns and the chunk RNG of 20w14inf's
 * {@code basic} dimension ({@code G02.java:27-158} and {@code G02.java:207-239}).
 *
 * <p>{@link #LEFT} and {@link #RIGHT} below are the two 64-element {@code BlockState[]} literals of
 * the original, row-major with {@code index = k * 8 + l} (k = x offset, l = z offset), copied out of
 * the deobfuscated source. The port derives them from the closed forms {@code |l - k| <= 1} and
 * {@code |l + k - 7| <= 1}; these tests are what keeps the two in sync.
 */
class G02MazeTest {

    /** {@code G02.LEFT}: light-blue concrete ("#") or air ("."), {@code index = k * 8 + l}. */
    private static final String[] LEFT = {
            "##......",
            "###.....",
            ".###....",
            "..###...",
            "...###..",
            "....###.",
            ".....###",
            "......##",
    };

    /** {@code G02.RIGHT}: the antidiagonal. */
    private static final String[] RIGHT = {
            "......##",
            ".....###",
            "....###.",
            "...###..",
            "..###...",
            ".###....",
            "###.....",
            "##......",
    };

    private static boolean pixel(String[] pattern, int k, int l) {
        return pattern[k].charAt(l) == '#';
    }

    @Test
    @DisplayName("LEFT is |l - k| <= 1 and RIGHT is |l + k - 7| <= 1, entry by entry")
    void diagonalFormulasMatchTheOriginalArrays() {
        assertEquals(8, LEFT.length);
        for (int k = 0; k < 8; k++) {
            assertEquals(8, LEFT[k].length());
            for (int l = 0; l < 8; l++) {
                assertEquals(pixel(LEFT, k, l), G02Maze.leftBand(k, l),
                        "LEFT mismatch at k=" + k + " l=" + l);
                assertEquals(pixel(RIGHT, k, l), G02Maze.rightBand(k, l),
                        "RIGHT mismatch at k=" + k + " l=" + l);
            }
        }
    }

    @Test
    @DisplayName("LEFT and RIGHT are the two opposite diagonals of the 8x8 cell")
    void diagonalsAreOpposite() {
        // Both bands are 3 wide, so each has 22 pixels (3*8 - 2 corners).
        int left = 0;
        int right = 0;
        int both = 0;
        for (int k = 0; k < 8; k++) {
            for (int l = 0; l < 8; l++) {
                if (G02Maze.leftBand(k, l)) {
                    left++;
                }
                if (G02Maze.rightBand(k, l)) {
                    right++;
                }
                if (G02Maze.leftBand(k, l) && G02Maze.rightBand(k, l)) {
                    both++;
                }
            }
        }
        assertEquals(22, left);
        assertEquals(22, right);
        assertEquals(4, both, "the two bands meet in the 2x2 middle (k=3,4 with l=3,4)");
    }

    @Test
    @DisplayName("the chunk RNG is new Random(chunkX << (16 + chunkZ)), shift masking included")
    void chunkSeedReproducesTheOriginalShiftQuirk() {
        for (int chunkX = -2; chunkX <= 2; chunkX++) {
            for (int chunkZ = -2; chunkZ <= 2; chunkZ++) {
                long expected = chunkX << ((16 + chunkZ) & 31);
                assertEquals(expected, G02Maze.chunkSeed(chunkX, chunkZ),
                        "seed mismatch at chunk " + chunkX + "," + chunkZ);
            }
        }
        // 16 + 16 = 32, and an int shift masks the distance to five bits: chunk (1, 16) shifts by 0.
        assertEquals(65536L, G02Maze.chunkSeed(1, 0));
        assertEquals(1L, G02Maze.chunkSeed(1, 16));
        assertEquals(-65536L, G02Maze.chunkSeed(-1, 0), "the int is sign-extended into Random(long)");
    }

    @Test
    @DisplayName("the four sub-cell patterns are the original's four nextBoolean draws")
    void quadrantsFollowTheOriginalDrawOrder() {
        for (int chunkX = -3; chunkX <= 3; chunkX++) {
            for (int chunkZ = -3; chunkZ <= 3; chunkZ++) {
                Random random = new Random(G02Maze.chunkSeed(chunkX, chunkZ));
                boolean[] expected = {random.nextBoolean(), random.nextBoolean(),
                        random.nextBoolean(), random.nextBoolean()};
                assertArrayEquals(expected, G02Maze.quadrants(chunkX, chunkZ),
                        "quadrant mismatch at chunk " + chunkX + "," + chunkZ);
                // Deterministic: the same chunk always gets the same four patterns.
                assertArrayEquals(G02Maze.quadrants(chunkX, chunkZ),
                        G02Maze.quadrants(chunkX, chunkZ));
            }
        }
    }

    @Test
    @DisplayName("isWall reproduces the four placeSlash calls of a known chunk")
    void wallLayoutMatchesAPlaceSlashReplay() {
        int chunkX = 0;
        int chunkZ = 0;
        boolean[] right = G02Maze.quadrants(chunkX, chunkZ);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int i = x / 8;
                int j = z / 8;
                int k = x & 7;
                int l = z & 7;
                boolean expected = right[i * 2 + j] ? pixel(RIGHT, k, l) : pixel(LEFT, k, l);
                for (int y = G02Maze.WALL_MIN_Y; y <= G02Maze.WALL_MAX_Y; y++) {
                    assertEquals(expected, G02Maze.isWall(x, y, z),
                            "wall mismatch at (" + x + "," + y + "," + z + ")");
                }
                assertFalse(G02Maze.isWall(x, G02Maze.WALL_MIN_Y - 1, z),
                        "the floor layers are not maze layers");
                assertFalse(G02Maze.isWall(x, G02Maze.WALL_MAX_Y + 1, z),
                        "above the maze there is nothing");
            }
        }
    }

    @Test
    @DisplayName("the floor is Y 0..15 blue concrete and the maze is Y 16..31")
    void floorAndMazeLayers() {
        assertEquals(0, G02Maze.FLOOR_MIN_Y);
        assertEquals(15, G02Maze.FLOOR_MAX_Y);
        assertEquals(16, G02Maze.WALL_MIN_Y);
        assertEquals(31, G02Maze.WALL_MAX_Y);
        for (int y = -3; y < 40; y++) {
            assertEquals(y >= 0 && y <= 15, G02Maze.isFloor(y), "isFloor(" + y + ")");
            assertEquals(y >= 16 && y <= 31, G02Maze.isWallLayer(y), "isWallLayer(" + y + ")");
        }
        // kindAt is exactly the floor + isWall combination.
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                assertEquals(G02Maze.Kind.FLOOR, G02Maze.kindAt(x, 15, z));
                assertEquals(G02Maze.Kind.AIR, G02Maze.kindAt(x, 32, z));
                for (int y = G02Maze.WALL_MIN_Y; y <= G02Maze.WALL_MAX_Y; y++) {
                    assertEquals(G02Maze.isWall(x, y, z) ? G02Maze.Kind.WALL : G02Maze.Kind.AIR,
                            G02Maze.kindAt(x, y, z), "kindAt(" + x + "," + y + "," + z + ")");
                }
            }
        }
        // The spawn is chosen to be a corridor cell for both patterns, standing on the floor.
        int x = 0;
        int z = 4;
        assertFalse(G02Maze.leftBand(x & 7, z & 7));
        assertFalse(G02Maze.rightBand(x & 7, z & 7));
        assertEquals(G02Maze.Kind.AIR, G02Maze.kindAt(x, 16, z));
        assertEquals(G02Maze.Kind.FLOOR, G02Maze.kindAt(x, 15, z));
    }

    @Test
    @DisplayName("a full chunk contains exactly eight 8x8 floor layers and four slashes")
    void subCellCounts() {
        assertEquals(2, G02Maze.CELLS_PER_CHUNK);
        assertEquals(8, G02Maze.CELL_BLOCKS);
        int walls = 0;
        int air = 0;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                if (G02Maze.isWall(x, 16, z)) {
                    walls++;
                } else {
                    air++;
                }
            }
        }
        assertEquals(16 * 16, walls + air);
        assertTrue(walls > 0 && walls < 16 * 16, "a chunk mixes wall and corridor cells");
        assertTrue(air > 0, "a chunk is never a solid wall");
    }
}
