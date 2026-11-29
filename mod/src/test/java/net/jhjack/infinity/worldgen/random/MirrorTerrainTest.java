package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure mirror arithmetic used by the M42-G inverted sample ({@link MirrorTerrain}).
 *
 * <p>No registry bootstrap: these methods only do integer arithmetic. The block-level swap is covered
 * separately in {@code MirrorTerrainBlockTest}, which needs {@code Blocks}.
 */
class MirrorTerrainTest {

    /** The overworld box used by the sample: min_y=-64, height=384. */
    private static final int OVERWORLD_MIN_Y = -64;
    private static final int OVERWORLD_HEIGHT = 384;

    @Test
    @DisplayName("overworld mirror: -64 <-> 319 and the middle pairs swap")
    void overworldMirrorBoundaries() {
        assertEquals(319, MirrorTerrain.mirrorY(-64, OVERWORLD_MIN_Y, OVERWORLD_HEIGHT),
                "the bottom block goes to the top");
        assertEquals(-64, MirrorTerrain.mirrorY(319, OVERWORLD_MIN_Y, OVERWORLD_HEIGHT),
                "the top block goes to the bottom");
        assertEquals(255, MirrorTerrain.mirrorY(0, OVERWORLD_MIN_Y, OVERWORLD_HEIGHT));
        assertEquals(0, MirrorTerrain.mirrorY(255, OVERWORLD_MIN_Y, OVERWORLD_HEIGHT));
        // The centre of [-64, 319] is 127.5, so the two central blocks swap.
        assertEquals(128, MirrorTerrain.mirrorY(127, OVERWORLD_MIN_Y, OVERWORLD_HEIGHT));
        assertEquals(127, MirrorTerrain.mirrorY(128, OVERWORLD_MIN_Y, OVERWORLD_HEIGHT));
        // Surface heights of a plains column (y=63) land at y=192, i.e. the again-walkable face of
        // the hanging land is around y≈192 and not at the build limit (the density-mirror failure).
        assertEquals(192, MirrorTerrain.mirrorY(63, OVERWORLD_MIN_Y, OVERWORLD_HEIGHT));
        assertEquals(63, MirrorTerrain.mirrorY(192, OVERWORLD_MIN_Y, OVERWORLD_HEIGHT));
    }

    @Test
    @DisplayName("mirror is a bijection: in range, involutive, nothing outside the box")
    void mirrorIsAValidInvolution() {
        for (int y = OVERWORLD_MIN_Y; y <= 319; y++) {
            int mirrored = MirrorTerrain.mirrorY(y, OVERWORLD_MIN_Y, OVERWORLD_HEIGHT);
            assertTrue(mirrored >= OVERWORLD_MIN_Y && mirrored <= 319,
                    "mirror escaped the box: y=" + y + " -> " + mirrored);
            assertEquals(y, MirrorTerrain.mirrorY(mirrored, OVERWORLD_MIN_Y, OVERWORLD_HEIGHT),
                    "mirror must be its own inverse at y=" + y);
            if (y < 127) {
                assertTrue(mirrored > y, "below-centre blocks must move up");
            } else if (y > 128) {
                assertTrue(mirrored < y, "above-centre blocks must move down");
            }
        }
    }

    @Test
    @DisplayName("other world boxes (0..383 and 0..15) mirror correctly")
    void otherBoxes() {
        assertEquals(383, MirrorTerrain.mirrorY(0, 0, 384));
        assertEquals(0, MirrorTerrain.mirrorY(383, 0, 384));
        assertEquals(0, MirrorTerrain.mirrorY(15, 0, 16));
        assertEquals(15, MirrorTerrain.mirrorY(0, 0, 16));
        // A cave-like box (height 128, min_y 0) used by some test presets.
        assertEquals(127, MirrorTerrain.mirrorY(0, 0, 128));
        assertEquals(63, MirrorTerrain.mirrorY(64, 0, 128));
    }

    @Test
    @DisplayName("chunk-local index mirror is just a flip and rejects empty boxes")
    void localIndexMirror() {
        assertEquals(OVERWORLD_HEIGHT - 1, MirrorTerrain.mirrorLocalY(0, OVERWORLD_HEIGHT));
        assertEquals(0, MirrorTerrain.mirrorLocalY(OVERWORLD_HEIGHT - 1, OVERWORLD_HEIGHT));
        assertEquals(19, MirrorTerrain.mirrorLocalY(12, 32));
        assertEquals(12, MirrorTerrain.mirrorLocalY(19, 32));
        assertThrows(IllegalArgumentException.class, () -> MirrorTerrain.mirrorLocalY(0, 0));
        assertThrows(IllegalArgumentException.class, () -> MirrorTerrain.mirrorLocalY(0, -1));
        assertThrows(IllegalArgumentException.class, () -> MirrorTerrain.mirrorLocalY(0, -1));
        assertThrows(IllegalArgumentException.class,
                () -> MirrorTerrain.mirrorY(0, OVERWORLD_MIN_Y, 0));
        assertFalse(MirrorTerrain.isSameRange(0, 384, -64, 384));
        assertTrue(MirrorTerrain.isSameRange(-64, 384, -64, 384));
    }
}
