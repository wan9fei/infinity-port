package net.jhjack.infinity.world.special.g27;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Golden tests for {@link G27Patterns}: the binary-counter bitmaps of 20w14inf's {@code patterns}
 * dimension ({@code G27.java:79-97}).
 *
 * <p>The original builds {@code value = (cellX & 0x7FFFFF) << 31 | (cellZ & 0x7FFFFF) << 8 | y} and
 * consumes 49 bits LSB-first into a 7×7 grid; the tests below pin the bit layout (so a wrong shift
 * would move the "count" to another axis), the resulting periods, and the air grid.
 */
class G27PatternsTest {

    @Test
    @DisplayName("the counter packs y in bits 0..7, z in bits 8..30 and x in bits 31..53")
    void counterLayout() {
        assertEquals(256, G27Patterns.Y_LAYERS);
        assertEquals(1L << 31, G27Patterns.patternValue(1, 0, 0));
        assertEquals(1L << 8, G27Patterns.patternValue(0, 1, 0));
        assertEquals(1L, G27Patterns.patternValue(0, 0, 1));
        assertEquals(0L, G27Patterns.patternValue(0, 0, 0));
        assertEquals((1L << 31) | (1L << 8) | 0xFFL,
                G27Patterns.patternValue(1, 1, 255));
        // The mask is 23 bits on both cell axes, and the y byte is the low byte.
        assertEquals(0x7FFFFF, G27Patterns.CELL_MASK);
        assertEquals(0L, G27Patterns.patternValue(1 << 23, 0, 0), "x wraps at 2^23 cells");
        assertEquals(0L, G27Patterns.patternValue(0, 1 << 23, 0), "z wraps at 2^23 cells");
        assertEquals(0L, G27Patterns.patternValue(0, 0, 256), "y is a byte");
        assertEquals(255L, G27Patterns.patternValue(0, 0, 255));
    }

    @Test
    @DisplayName("the 7x7 bitmap of cell (0,0) counts from 0 up, one bit per layer")
    void theOriginCountsInBinary() {
        // For small y the 49 visible bits are exactly y, so the number of white pixels is bitCount(y).
        for (int y = 0; y < 64; y++) {
            assertEquals(Integer.bitCount(y), G27Patterns.whiteCount(0, 0, y),
                    "white count of layer " + y);
            boolean[] pattern = G27Patterns.pattern(0, 0, y);
            for (int index = 0; index < pattern.length; index++) {
                assertEquals(((((long) y) >>> index) & 1L) != 0L, pattern[index], "bit " + index + " of " + y);
            }
        }
        // Layer 0 is all black, layer 1 has a single white pixel at bit 0 (k=0, l=0).
        assertFalse(G27Patterns.isWhite(0, 0, 0, 0, 0));
        assertTrue(G27Patterns.isWhite(0, 0, 1, 0, 0));
        assertFalse(G27Patterns.isWhite(0, 0, 1, 0, 1));
        // Layer 2 sets bit 1 (k=0, l=1); layer 3 sets both.
        assertTrue(G27Patterns.isWhite(0, 0, 2, 0, 1));
        assertFalse(G27Patterns.isWhite(0, 0, 2, 0, 0));
        assertTrue(G27Patterns.isWhite(0, 0, 3, 0, 0));
        assertTrue(G27Patterns.isWhite(0, 0, 3, 0, 1));
    }

    @Test
    @DisplayName("adjacent layers differ by one counter step, i.e. one flipped pixel plus carries")
    void adjacentLayersAreOneCountApart() {
        for (int y = 0; y < 63; y += 2) {
            // An even -> odd increment flips exactly one bit (no carry).
            int before = G27Patterns.whiteCount(3, 5, y);
            int after = G27Patterns.whiteCount(3, 5, y + 1);
            assertEquals(1, Math.abs(after - before),
                    "layers " + y + " and " + (y + 1) + " must differ by a single step");
        }
        // The full pattern of y and y+1 differs in exactly one of the 49 bits for even y.
        for (int y = 0; y < 40; y += 2) {
            boolean[] a = G27Patterns.pattern(0, 0, y);
            boolean[] b = G27Patterns.pattern(0, 0, y + 1);
            int differences = 0;
            for (int index = 0; index < a.length; index++) {
                if (a[index] != b[index]) {
                    differences++;
                }
            }
            assertEquals(1, differences, "y=" + y);
        }
    }

    @Test
    @DisplayName("X repeats every 2^21 blocks, Z every 2^26, Y every 256")
    void periodsMatchTheWiki() {
        assertEquals(1 << 18, G27Patterns.X_CELL_PERIOD);
        assertEquals(1 << 23, G27Patterns.Z_CELL_PERIOD);
        assertEquals(2_097_152, G27Patterns.X_BLOCK_PERIOD, "the wiki's 2,097,152");
        assertEquals(67_108_864, G27Patterns.Z_BLOCK_PERIOD);
        assertEquals(256, G27Patterns.Y_PERIOD);
        assertEquals(G27Patterns.X_CELL_PERIOD * G27Patterns.CELL_BLOCKS,
                G27Patterns.X_BLOCK_PERIOD);
        assertEquals(G27Patterns.Z_CELL_PERIOD * G27Patterns.CELL_BLOCKS,
                G27Patterns.Z_BLOCK_PERIOD);

        for (int y : new int[] {0, 1, 42, 255}) {
            for (int cellZ = -3; cellZ <= 3; cellZ++) {
                assertArrayEquals(G27Patterns.pattern(7, cellZ, y),
                        G27Patterns.pattern(7 + G27Patterns.X_CELL_PERIOD, cellZ, y),
                        "X period at cellZ=" + cellZ + " y=" + y);
                assertArrayEquals(G27Patterns.pattern(7, cellZ, y),
                        G27Patterns.pattern(7, cellZ + G27Patterns.Z_CELL_PERIOD, y),
                        "Z period at cellZ=" + cellZ + " y=" + y);
            }
        }
        // One cell short of the period the pattern is different (the period is exact).
        assertNotEquals(G27Patterns.patternValue(7, 0, 5),
                G27Patterns.patternValue(7 + G27Patterns.X_CELL_PERIOD - 1, 0, 5));
    }

    @Test
    @DisplayName("the 8th row and column of every cell are the air grid")
    void eighthRowAndColumnAreAir() {
        assertEquals(7, G27Patterns.PATTERN_SIZE);
        assertEquals(8, G27Patterns.CELL_BLOCKS);
        assertTrue(G27Patterns.isGap(7, 0));
        assertTrue(G27Patterns.isGap(0, 7));
        assertTrue(G27Patterns.isGap(7, 7));
        assertFalse(G27Patterns.isGap(6, 6));
        assertFalse(G27Patterns.isGap(0, 0));
        // A gap pixel is never white, whatever the counter says.
        for (int y = 0; y < 256; y++) {
            assertFalse(G27Patterns.isWhite(0, 0, y, 7, 0));
            assertFalse(G27Patterns.isWhite(0, 0, y, 0, 7));
        }
        assertEquals(49, G27Patterns.VISIBLE_BITS);
        assertEquals(0, G27Patterns.bitIndex(0, 0));
        assertEquals(6, G27Patterns.bitIndex(0, 6));
        assertEquals(7, G27Patterns.bitIndex(1, 0));
        assertEquals(48, G27Patterns.bitIndex(6, 6));
    }
}
