package net.jhjack.infinity.world.special.g24;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link G24DnaSpiral}: the quartz walkway annulus ({@code 6 <= r <= 9}, smooth at
 * {@code r == 7}) and the mirrored "block DNA" helix of the original {@code G24.Generator}.
 */
class G24DnaSpiralTest {

    private static final double EPSILON = 1.0e-9;

    @Test
    @DisplayName("the walkway is an annulus of radius 6..9 around chunk-local (8, 8)")
    void ringGeometry() {
        assertEquals(0.0, G24DnaSpiral.ringRadius(8, 8), EPSILON);
        assertEquals(6.0, G24DnaSpiral.ringRadius(8, 14), EPSILON);
        assertEquals(10.0, G24DnaSpiral.ringRadius(8, 18), EPSILON);

        assertFalse(G24DnaSpiral.isRing(8, 8), "the middle of the ring is empty");
        assertFalse(G24DnaSpiral.isRing(8, 13), "radius 5 is inside the ring");
        assertTrue(G24DnaSpiral.isRing(8, 14), "radius 6 is the inner edge");
        assertTrue(G24DnaSpiral.isRing(8, 17), "radius 9 is the outer edge");
        assertFalse(G24DnaSpiral.isRing(8, 18), "radius 10 is outside the walkway");
    }

    @Test
    @DisplayName("only the radius-7 band is smooth quartz")
    void smoothQuartzBand() {
        assertTrue(G24DnaSpiral.isSmoothQuartz(8, 15), "radius 7");
        assertFalse(G24DnaSpiral.isSmoothQuartz(8, 14), "radius 6 is chiseled");
        assertFalse(G24DnaSpiral.isSmoothQuartz(8, 16), "radius 8 is chiseled");
        assertFalse(G24DnaSpiral.isSmoothQuartz(8, 13), "outside the annulus");
        // Both axes: (8+7, 8) is radius 7 as well.
        assertTrue(G24DnaSpiral.isSmoothQuartz(15, 8));
    }

    @Test
    @DisplayName("the ring corners are outside the annulus")
    void ringCorners() {
        assertFalse(G24DnaSpiral.isRing(0, 0), "radius 11.31");
        assertFalse(G24DnaSpiral.isRing(15, 15), "radius 9.9");
        assertTrue(G24DnaSpiral.isRing(15, 8), "radius 7");
    }

    @Test
    @DisplayName("the spiral length is 10 + nextInt(75), i.e. 10..84")
    void spiralLength() {
        assertEquals(10, G24DnaSpiral.spiralLength(0));
        assertEquals(84, G24DnaSpiral.spiralLength(74));
        // Defensive: a draw outside [0, 75) still lands in a valid range.
        assertEquals(10, G24DnaSpiral.spiralLength(75));
        assertEquals(10, G24DnaSpiral.spiralLength(-75));
        assertEquals(20, G24DnaSpiral.spiralSteps(10));
        assertEquals(168, G24DnaSpiral.spiralSteps(84));
    }

    @Test
    @DisplayName("the helix is centred on (8, 8) and its strands are mirrored on y = 128")
    void helixFormula() {
        for (int step = -84; step < 84; step++) {
            int x = G24DnaSpiral.spiralX(0.05, step);
            int z = G24DnaSpiral.spiralZ(0.05, step);
            assertTrue(x >= 3 && x <= 13, "x " + x + " outside the 5-block amplitude");
            assertTrue(z >= 3 && z <= 13, "z " + z + " outside the 5-block amplitude");
            assertEquals(256, G24DnaSpiral.upperY(step) + G24DnaSpiral.lowerY(step),
                    "the two strands are mirrored on y = 128");
            assertEquals(G24DnaSpiral.MID_Y, G24DnaSpiral.upperY(0));
            assertEquals(G24DnaSpiral.MID_Y, G24DnaSpiral.lowerY(0));
        }
        // A zero slant draws a straight vertical strand through the middle.
        assertEquals(8, G24DnaSpiral.spiralX(0.0, 42));
        assertEquals(8, G24DnaSpiral.spiralZ(0.0, -42));
        assertEquals(128, G24DnaSpiral.MID_Y);
        assertEquals(129, G24DnaSpiral.SPAWN_Y);
    }

    @Test
    @DisplayName("the DNA pool excludes air and the technical blocks")
    void dnaPool() {
        assertTrue(G24DnaSpiral.isDnaBlock("minecraft:stone"));
        assertTrue(G24DnaSpiral.isDnaBlock("minecraft:note_block"));
        assertTrue(G24DnaSpiral.isDnaBlock("minecraft:command_block"));
        assertFalse(G24DnaSpiral.isDnaBlock("minecraft:air"));
        assertFalse(G24DnaSpiral.isDnaBlock("minecraft:cave_air"));
        assertFalse(G24DnaSpiral.isDnaBlock("minecraft:light"));
        assertFalse(G24DnaSpiral.isDnaBlock("minecraft:moving_piston"));
        assertFalse(G24DnaSpiral.isDnaBlock(null));
        assertFalse(G24DnaSpiral.isDnaBlock(""));
    }

    @Test
    @DisplayName("only chunk (0, 0) carries a museum")
    void museumChunk() {
        assertTrue(G24DnaSpiral.isMuseumChunk(0, 0));
        assertFalse(G24DnaSpiral.isMuseumChunk(1, 0));
        assertFalse(G24DnaSpiral.isMuseumChunk(0, 1));
        assertFalse(G24DnaSpiral.isMuseumChunk(-1, -1));
    }

    @Test
    @DisplayName("the per-chunk seed is deterministic and chunk specific")
    void chunkSeed() {
        assertEquals(G24DnaSpiral.chunkSeed(0, 0), G24DnaSpiral.chunkSeed(0, 0));
        assertFalse(G24DnaSpiral.chunkSeed(0, 0) == G24DnaSpiral.chunkSeed(0, 1));
    }
}
