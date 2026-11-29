package net.jhjack.infinity.world.special.g01;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Golden tests for {@link G01Checkerboard}: the coordinate arithmetic of 20w14inf's
 * {@code checkerboard} dimension ({@code G01.java:74-92}).
 *
 * <p>The expected numbers are transcribed from the original loops, not from the port's own code:
 * {@code j = clearSign(chunkX) ^ i ^ clearSign(chunkZ)} with {@code i = y / 16}, and
 * {@code (k ^ y ^ i1) % 16} for the colour. If either formula changes, the blocks a player sees
 * change, so the values are pinned here.
 */
class G01CheckerboardTest {

    @Test
    @DisplayName("the pattern is 8 layers of 16x16x16, i.e. Y 0..127")
    void patternExtent() {
        assertEquals(16, G01Checkerboard.LAYER_HEIGHT);
        assertEquals(8, G01Checkerboard.LAYERS);
        assertEquals(128, G01Checkerboard.PATTERN_HEIGHT);
        assertFalse(G01Checkerboard.inside(-1));
        assertTrue(G01Checkerboard.inside(0));
        assertTrue(G01Checkerboard.inside(127));
        assertFalse(G01Checkerboard.inside(128));
        assertEquals(0, G01Checkerboard.layer(0));
        assertEquals(0, G01Checkerboard.layer(15));
        assertEquals(1, G01Checkerboard.layer(16));
        assertEquals(7, G01Checkerboard.layer(127));
    }

    @Test
    @DisplayName("a whole 16-block layer shares one dye family, the next layer rotates it")
    void familyIsPerLayerAndChunk() {
        // j = clearSign(chunkX) ^ i ^ clearSign(chunkZ); % 8 for the array index.
        assertEquals(0, G01Checkerboard.familyIndex(0, 0, 0));
        assertEquals(1, G01Checkerboard.familyIndex(0, 16, 0));
        assertEquals(7, G01Checkerboard.familyIndex(0, 112, 0));
        assertEquals(1, G01Checkerboard.familyIndex(1, 0, 0));
        assertEquals(1, G01Checkerboard.familyIndex(0, 0, 1));
        assertEquals(0, G01Checkerboard.familyIndex(1, 0, 1));
        // clearSign(-1) is Integer.MAX_VALUE, so the two negatives cancel: MAX ^ layer ^ MAX = layer.
        assertEquals(7, G01Checkerboard.familyIndex(-1, 0, 0), "0x7FFFFFFF % 8 = 7");
        assertEquals(1, G01Checkerboard.familyIndex(-1, 16, -1), "MAX ^ 1 ^ MAX = 1");
        assertEquals(3, G01Checkerboard.familyIndex(2, 32, 3), "2 ^ 2 ^ 3 = 3");

        // Every one of the eight layers of one chunk uses a different family when the chunk is 0,0.
        Set<Integer> families = new LinkedHashSet<>();
        for (int layer = 0; layer < G01Checkerboard.LAYERS; layer++) {
            families.add(G01Checkerboard.familyIndex(0, layer * G01Checkerboard.LAYER_HEIGHT, 0));
        }
        assertEquals(8, families.size(), "the eight layers of chunk (0,0) must cover all 8 families");
    }

    @Test
    @DisplayName("clearSign only clears the sign bit: it is not an absolute value")
    void clearSignClearsTheSignBit() {
        assertEquals(0, G01Checkerboard.clearSign(0));
        assertEquals(1, G01Checkerboard.clearSign(1));
        // -1 & 0x7FFFFFFF, i.e. Integer.MAX_VALUE — the reason the port must not use Math.abs here.
        assertEquals(Integer.MAX_VALUE, G01Checkerboard.clearSign(-1));
        assertEquals(0x7FFFFFF9, G01Checkerboard.clearSign(-7));
        assertEquals(0, G01Checkerboard.clearSign(Integer.MIN_VALUE));
        assertEquals(0x7FFFCFC7, G01Checkerboard.clearSign(-12345));
        for (int value = -64; value <= 64; value++) {
            assertEquals(value & 0x7FFFFFFF, G01Checkerboard.clearSign(value), "clearSign(" + value + ")");
        }
    }

    @Test
    @DisplayName("the colour inside a family is (x ^ y ^ z) & 15, i.e. the original k ^ y ^ i1")
    void colourIsTheXorOfTheThreeCoordinates() {
        assertEquals(0, G01Checkerboard.colourIndex(0, 0, 0));
        assertEquals(1, G01Checkerboard.colourIndex(1, 0, 0));
        assertEquals(1, G01Checkerboard.colourIndex(0, 1, 0));
        assertEquals(1, G01Checkerboard.colourIndex(0, 0, 1));
        assertEquals(1, G01Checkerboard.colourIndex(1, 1, 1), "1 ^ 1 ^ 1 = 1");
        assertEquals(3, G01Checkerboard.colourIndex(0, 1, 2), "0 ^ 1 ^ 2 = 3");
        assertEquals(0, G01Checkerboard.colourIndex(1, 1, 0), "1 ^ 1 ^ 0 = 0");
        assertEquals(15, G01Checkerboard.colourIndex(15, 0, 0));
        assertEquals(0, G01Checkerboard.colourIndex(16, 0, 0), "colour repeats every 16 blocks");
        assertEquals(G01Checkerboard.colourIndex(3, 5, 7), G01Checkerboard.colourIndex(3, 5, 7));
        for (int x = -8; x < 8; x++) {
            for (int y = 0; y < 128; y += 17) {
                for (int z = -8; z < 8; z++) {
                    int colour = G01Checkerboard.colourIndex(x, y, z);
                    assertTrue(colour >= 0 && colour < 16, "colour index out of range: " + colour);
                    // The original indexes the family array with (k ^ y ^ i1) % 16 where
                    // k = x & 15, i1 = z & 15, and y is already 0..127.
                    assertEquals(((x & 15) ^ y ^ (z & 15)) & 15, colour);
                }
            }
        }
    }

    @Test
    @DisplayName("a 16^3 sub-pattern repeats every 16 blocks in X and Z but not in Y")
    void subPatternTilesInXZOnly() {
        // The colour repeats every 16 blocks in X and Z ...
        assertEquals(G01Checkerboard.colourIndex(4, 21, 9), G01Checkerboard.colourIndex(20, 21, 9));
        assertEquals(G01Checkerboard.colourIndex(4, 21, 9), G01Checkerboard.colourIndex(4, 21, 25));
        // ... and the family does not change inside a layer ...
        assertEquals(G01Checkerboard.familyIndex(3, 5, 4), G01Checkerboard.familyIndex(3, 15, 4));
        // ... but the next layer flips it, which is what makes the tiles 16 blocks tall.
        assertNotEquals(G01Checkerboard.familyIndex(3, 5, 4), G01Checkerboard.familyIndex(3, 16, 4));
    }
}
