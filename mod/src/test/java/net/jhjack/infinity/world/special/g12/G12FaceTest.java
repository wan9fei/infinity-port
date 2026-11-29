package net.jhjack.infinity.world.special.g12;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Golden tests for {@link G12Face}: the creeper-face mask, the two-noise height formula and the
 * per-cell palette draw of 20w14inf's {@code brand} dimension ({@code G12.java:28-176}).
 *
 * <p>The 8×8 mask is asserted both as a {@code long} and as the ASCII art it renders as; the height
 * formula is pinned at its three interesting noise values (the clamp bounds and 0); the palette draw
 * is replayed with a plain {@link Random} on the original's {@code setBaseChunkSeed} value, which is
 * exactly what the original does.
 */
class G12FaceTest {

    /** The original {@code G12.FACE[64]}: rows = k (x), columns = l (z), {@code index = k * 8 + l}. */
    private static final String[] FACE = {
            "........",
            ".##..##.",
            ".##..##.",
            "...##...",
            "...##...",
            "..####..",
            "..#..#..",
            "........",
    };

    private static boolean facePixel(int k, int l) {
        return FACE[k].charAt(l) == '#';
    }

    @Test
    @DisplayName("the mask is the original G12.FACE[64]: 18 pixels forming the creeper face")
    void maskIsTheCreeperFace() {
        assertEquals(8, FACE.length);
        int set = 0;
        for (int k = 0; k < 8; k++) {
            assertEquals(8, FACE[k].length());
            for (int l = 0; l < 8; l++) {
                assertEquals(facePixel(k, l), G12Face.isFacePixel(k, l),
                        "FACE mismatch at k=" + k + " l=" + l);
                if (facePixel(k, l)) {
                    set++;
                }
            }
        }
        assertEquals(18, set);
        assertEquals(18, G12Face.facePixelCount());
        assertEquals(18, Long.bitCount(G12Face.FACE_BITS));

        // The two 2x2 eyes and the mouth are symmetric around the middle of the cell.
        for (int k = 0; k < 8; k++) {
            for (int l = 0; l < 8; l++) {
                assertEquals(G12Face.isFacePixel(k, l), G12Face.isFacePixel(k, 7 - l),
                        "the face is mirrored in the k direction at " + k + "," + l);
            }
        }
        assertFalse(G12Face.isFacePixel(7, 7), "the 8th row/column of the cell is never a face pixel");
        assertFalse(G12Face.isFacePixel(-1, 0));
        assertFalse(G12Face.isFacePixel(0, 8));
    }

    @Test
    @DisplayName("height = (1 + clamp(noise)) * 16, so the face lives in Y 1..31")
    void heightFormula() {
        assertEquals(16.0, G12Face.HEIGHT_FACTOR);
        assertEquals(0.0, G12Face.columnHeight(-1.0), 0.0);
        assertEquals(8.0, G12Face.columnHeight(-0.5), 0.0);
        assertEquals(16.0, G12Face.columnHeight(0.0), 0.0);
        assertEquals(24.0, G12Face.columnHeight(0.5), 0.0);
        assertEquals(32.0, G12Face.columnHeight(1.0), 0.0);
        // The clamp keeps the documented Y range even if a noise field overshoots.
        assertEquals(0.0, G12Face.columnHeight(-7.0), 0.0);
        assertEquals(32.0, G12Face.columnHeight(7.0), 0.0);
        assertEquals(16.0, G12Face.columnHeight(Double.NaN), 0.0);
        for (int step = -50; step <= 50; step++) {
            double noise = step / 10.0;
            double height = G12Face.columnHeight(noise);
            assertTrue(height >= 0.0 && height <= G12Face.MAX_HEIGHT,
                    "height out of range for noise " + noise + ": " + height);
        }
        assertEquals(32, G12Face.MAX_HEIGHT);
        assertEquals(1, G12Face.MIN_FILL_Y);
    }

    @Test
    @DisplayName("the fill loop is y in 1 .. ceil(height)-1, exactly for (y = 1; y < height; y++)")
    void fillLoopIsFaithfulToTheDoubleComparison() {
        assertFalse(G12Face.fills(0, 16.0), "y=0 is never filled");
        assertTrue(G12Face.fills(1, 2.0));
        assertFalse(G12Face.fills(2, 2.0), "y < height is strict");
        // 5.3 fills 1..5, i.e. five blocks (the original's `i1 < d2` on a double).
        int filled = 0;
        for (int y = 0; y < 40; y++) {
            if (G12Face.fills(y, 5.3)) {
                filled++;
            }
        }
        assertEquals(5, filled);
        // 1.0 fills nothing: the loop body never runs.
        assertFalse(G12Face.fills(1, 1.0));
        assertFalse(G12Face.fills(1, 0.0));
    }

    @Test
    @DisplayName("the per-cell palette is the original Random(setBaseChunkSeed(cellX, cellZ)) draw")
    void cellPaletteMatchesTheOriginalDraw() {
        assertEquals(341873128712L, G12Face.CHUNK_SEED_X);
        assertEquals(132897987541L, G12Face.CHUNK_SEED_Z);
        for (int cellX = -4; cellX <= 4; cellX++) {
            for (int cellZ = -4; cellZ <= 4; cellZ++) {
                long seed = (long) cellX * G12Face.CHUNK_SEED_X
                        + (long) cellZ * G12Face.CHUNK_SEED_Z;
                assertEquals(seed, G12Face.cellSeed(cellX, cellZ));

                Random random = new Random(seed);
                int family = random.nextInt(8);
                int faceColour = random.nextInt(16);
                int groundColour = random.nextInt(16);

                G12Face.Cell cell = G12Face.cell(cellX, cellZ, 0.0, 0.0);
                assertEquals(family, cell.family(), "family at " + cellX + "," + cellZ);
                assertEquals(faceColour, cell.faceColour());
                assertEquals(groundColour, cell.groundColour());
                assertEquals(16.0, cell.faceHeight(), 0.0);
                assertEquals(16.0, cell.groundHeight(), 0.0);
                assertTrue(cell.family() >= 0 && cell.family() < 8);
                assertTrue(cell.faceColour() >= 0 && cell.faceColour() < 16);
                assertTrue(cell.groundColour() >= 0 && cell.groundColour() < 16);
            }
        }
    }

    @Test
    @DisplayName("a cell keeps its two blocks apart and exposes them per pixel")
    void cellPicksTheBlockPerPixel() {
        G12Face.Cell cell = G12Face.cell(0, 0, 0.5, -0.5);
        assertEquals(24.0, cell.faceHeight(), 0.0);
        assertEquals(8.0, cell.groundHeight(), 0.0);
        for (int k = 0; k < 8; k++) {
            for (int l = 0; l < 8; l++) {
                boolean face = G12Face.isFacePixel(k, l);
                assertEquals(face ? 24.0 : 8.0, cell.heightAt(face), 0.0);
                assertEquals(face ? cell.faceColour() : cell.groundColour(), cell.colourAt(face));
            }
        }
        // Neighbouring cells draw independently, so they normally differ in at least one field.
        G12Face.Cell neighbour = G12Face.cell(1, 0, 0.5, -0.5);
        assertNotEquals(cell.family() + "-" + cell.faceColour() + "-" + cell.groundColour(),
                neighbour.family() + "-" + neighbour.faceColour() + "-" + neighbour.groundColour());
        assertNotNull(neighbour);
    }
}
