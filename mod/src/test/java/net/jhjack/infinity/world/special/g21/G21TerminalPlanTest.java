package net.jhjack.infinity.world.special.g21;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link G21TerminalPlan}: the sixteen-layer slab, the {@code (0, 15, 0)} terminal and
 * the chunk gate of the original {@code G21.Generator}.
 */
class G21TerminalPlanTest {

    @Test
    @DisplayName("the slab is sixteen layers of black concrete")
    void slabGeometry() {
        assertEquals(16, G21TerminalPlan.FILL_DEPTH);
        assertEquals(15, G21TerminalPlan.FILL_TOP_Y);
        assertTrue(G21TerminalPlan.isTerminalLayer(0));
        assertTrue(G21TerminalPlan.isTerminalLayer(15));
        assertFalse(G21TerminalPlan.isTerminalLayer(16));
        assertFalse(G21TerminalPlan.isTerminalLayer(-1));
    }

    @Test
    @DisplayName("the structure sits at (0, 15, 0), on top of the slab, and the arrival is y=16")
    void structurePlacement() {
        assertEquals(0, G21TerminalPlan.STRUCTURE_X);
        assertEquals(15, G21TerminalPlan.STRUCTURE_Y);
        assertEquals(0, G21TerminalPlan.STRUCTURE_Z);
        assertEquals(G21TerminalPlan.FILL_TOP_Y, G21TerminalPlan.STRUCTURE_Y,
                "the terminal is placed on the top layer of the slab");
        assertEquals(G21TerminalPlan.FILL_TOP_Y + 1, G21TerminalPlan.SPAWN_Y);
        assertEquals("infinity:command.com", G21TerminalPlan.structureId());
    }

    @Test
    @DisplayName("only chunk (0, 0) carries the terminal")
    void terminalChunk() {
        assertTrue(G21TerminalPlan.isTerminalChunk(0, 0));
        assertFalse(G21TerminalPlan.isTerminalChunk(1, 0));
        assertFalse(G21TerminalPlan.isTerminalChunk(0, 1));
        assertFalse(G21TerminalPlan.isTerminalChunk(-1, -1));
        assertEquals(0, G21TerminalPlan.STRUCTURE_CHUNK_X);
        assertEquals(0, G21TerminalPlan.STRUCTURE_CHUNK_Z);
    }

    @Test
    @DisplayName("the cursor block is the one 20w14-only block the terminal uses")
    void cursorBlockNames() {
        assertEquals("minecraft:cursor", G21TerminalPlan.CURSOR_BLOCK_116);
        assertEquals("infinity:cursor", G21TerminalPlan.CURSOR_BLOCK_263);
        assertEquals("minecraft:lime_concrete", G21TerminalPlan.PROMPT_BLOCK);
    }

    @Test
    @DisplayName("the original spawn height is 30")
    void spawnHeight() {
        assertEquals(30, G21TerminalPlan.SPAWN_HEIGHT);
    }
}
