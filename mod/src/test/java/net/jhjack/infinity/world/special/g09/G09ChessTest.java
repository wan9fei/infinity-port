package net.jhjack.infinity.world.special.g09;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for 20w14inf's G09 ({@code /warp chess}) — the 3-D checkerboard tint.
 */
class G09ChessTest {

    @Test
    @DisplayName("((x^y^z)&1) is 0 for white, 1 for black")
    void parityMatchesTheOriginal() {
        assertFalse(G09Chess.isBlack(0, 0, 0));
        assertTrue(G09Chess.isBlack(1, 0, 0));
        assertTrue(G09Chess.isBlack(0, 1, 0));
        assertTrue(G09Chess.isBlack(0, 0, 1));
        assertFalse(G09Chess.isBlack(1, 1, 0));
        assertFalse(G09Chess.isBlack(1, 0, 1));
        assertFalse(G09Chess.isBlack(0, 1, 1));
        assertTrue(G09Chess.isBlack(1, 1, 1));
    }

    @Test
    @DisplayName("the XOR parity is the parity of x+y+z for every sign combination")
    void xorParityEqualsSumParity() {
        for (int x = -8; x <= 8; x++) {
            for (int y = -8; y <= 8; y++) {
                for (int z = -8; z <= 8; z++) {
                    assertEquals(G09Chess.isBlackBySum(x, y, z), G09Chess.isBlack(x, y, z),
                            "parity mismatch at " + x + "," + y + "," + z);
                }
            }
        }
        // Same statement in the research notes' words: x+y+z odd.
        assertTrue(G09Chess.isBlackBySum(2, 3, 4), "9 is odd");
        assertFalse(G09Chess.isBlackBySum(2, 3, 5), "10 is even");
        assertTrue(G09Chess.isBlack(-1, 0, 0), "-1 is odd");
    }

    @Test
    @DisplayName("every face neighbour flips colour (a real 3-D checkerboard)")
    void everyFaceNeighbourFlips() {
        for (int x = -3; x <= 3; x++) {
            for (int y = -3; y <= 3; y++) {
                for (int z = -3; z <= 3; z++) {
                    boolean here = G09Chess.isBlack(x, y, z);
                    assertTrue(here != G09Chess.isBlack(x + 1, y, z));
                    assertTrue(here != G09Chess.isBlack(x, y + 1, z));
                    assertTrue(here != G09Chess.isBlack(x, y, z + 1));
                }
            }
        }
    }

    @Test
    @DisplayName("the multipliers are pure black and pure white, fully opaque")
    void argbIsBlackOrWhite() {
        assertEquals(0xFF000000, G09Chess.BLACK);
        assertEquals(0xFFFFFFFF, G09Chess.WHITE);
        assertEquals(0xFF000000, G09Chess.argb(1, 0, 0));
        assertEquals(0xFFFFFFFF, G09Chess.argb(0, 0, 0));
        assertEquals("black", G09Chess.describe(1, 0, 0));
        assertEquals("white", G09Chess.describe(2, 0, 0));
    }
}
