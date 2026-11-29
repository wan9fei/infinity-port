package net.jhjack.infinity.world.special.g04;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for 20w14inf's G04 ({@code /warp ant}).
 *
 * <p>No Minecraft bootstrap: the generator's coordinates live in {@link G04Layout} exactly so they can
 * be asserted here, and the dimension constants are plain fields.
 */
class G04LayoutTest {

    @Test
    @DisplayName("the terrain is a single white concrete layer at y=0 of a 256-high void world")
    void surfaceIsOneLayerOfAVoidWorld() {
        assertEquals(0, G04Layout.MIN_Y);
        assertEquals(256, G04Layout.GEN_DEPTH);
        assertEquals(0, G04Layout.SURFACE_Y, "1.16 G04.fillFromNoise writes WHITE_CONCRETE at y=0");
        assertTrue(G04Layout.isSurfaceY(0));
        assertFalse(G04Layout.isSurfaceY(1));
        assertEquals(256, G04Dimension.HEIGHT);
        assertEquals(0, G04Dimension.MIN_Y);
        assertEquals(1.0F, G04Dimension.AMBIENT_LIGHT, "SpecialDimensionBase(level, type, 1.0F)");
    }

    @Test
    @DisplayName("the ant stands directly on the concrete plane")
    void antStandsOnTheSurface() {
        assertEquals(G04Layout.SURFACE_Y + 1, G04Layout.ANT_Y, "ant at (0, 1, 0) on the plane at y=0");
        assertEquals(0, G04Layout.ANT_X);
        assertEquals(0, G04Layout.ANT_Z);
    }

    @Test
    @DisplayName("the PATIENCE sign floats two blocks above the ant")
    void signFloatsAboveTheAnt() {
        assertEquals(3, G04Layout.SIGN_Y);
        assertEquals(G04Layout.ANT_Y + 2, G04Layout.SIGN_Y);
        assertEquals(G04Layout.ANT_X, G04Layout.SIGN_X);
        assertEquals(G04Layout.ANT_Z, G04Layout.SIGN_Z);
    }

    @Test
    @DisplayName("only chunk (0,0) is decorated with the ant and the sign")
    void onlyOriginChunkIsDecorated() {
        assertTrue(G04Layout.isDecoratedChunk(0, 0));
        assertFalse(G04Layout.isDecoratedChunk(1, 0));
        assertFalse(G04Layout.isDecoratedChunk(0, 1));
        assertFalse(G04Layout.isDecoratedChunk(1, 1));
        assertFalse(G04Layout.isDecoratedChunk(-1, 0));
        assertFalse(G04Layout.isDecoratedChunk(0, -1));
        assertFalse(G04Layout.isDecoratedChunk(16, 16));
    }

    @Test
    @DisplayName("'PATIENCE' is on the original's line index 1 (the second line)")
    void signTextIsPatienceOnTheSecondLine() {
        assertEquals(1, G04Layout.SIGN_LINE, "setMessage(1, ...) is the second sign line");
        assertEquals("PATIENCE", G04Layout.SIGN_TEXT);
        String[] lines = G04Layout.signLines();
        assertEquals(4, lines.length, "a sign has four lines");
        assertEquals("PATIENCE", lines[1]);
        assertEquals("", lines[0]);
        assertEquals("", lines[2]);
        assertEquals("", lines[3]);
    }

    @Test
    @DisplayName("the ant's first step is scheduled 100 ticks after generation")
    void firstAntStepUsesTheOriginalDelay() {
        assertEquals(100, G04Layout.ANT_FIRST_DELAY_TICKS);
    }

    @Test
    @DisplayName("the arrival point is on the plane, not the original's 30-block fall")
    void spawnIsOnThePlane() {
        assertEquals(0, G04Layout.SPAWN_X);
        assertEquals(G04Layout.SURFACE_Y + 1, G04Layout.SPAWN_Y);
        assertEquals(0, G04Layout.SPAWN_Z);
        assertEquals(30, G04Layout.SPAWN_HEIGHT, "the original getSpawnHeight() is kept as information");
    }
}
