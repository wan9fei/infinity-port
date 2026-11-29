package net.jhjack.infinity.content;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

/** The four-turn identity and the white/black asymmetry of Langton's Ant. */
class AntRulesTest {

    @Test
    void whiteTurnsRight() {
        assertEquals(Direction.EAST, AntRules.turned(Direction.NORTH, AntRules.Cell.WHITE));
        assertEquals(Direction.SOUTH, AntRules.turned(Direction.EAST, AntRules.Cell.WHITE));
    }

    @Test
    void blackTurnsLeft() {
        assertEquals(Direction.WEST, AntRules.turned(Direction.NORTH, AntRules.Cell.BLACK));
        assertEquals(Direction.NORTH, AntRules.turned(Direction.EAST, AntRules.Cell.BLACK));
    }

    @Test
    void fourTurnsAreIdentity() {
        for (Direction start : Direction.Plane.HORIZONTAL) {
            Direction d = start;
            for (int i = 0; i < 4; i++) {
                d = AntRules.turned(d, AntRules.Cell.WHITE);
            }
            assertEquals(start, d, "four clockwise turns");
            d = start;
            for (int i = 0; i < 4; i++) {
                d = AntRules.turned(d, AntRules.Cell.BLACK);
            }
            assertEquals(start, d, "four counter-clockwise turns");
        }
    }

    @Test
    void paintedFlipsTheCell() {
        assertEquals(AntRules.Cell.BLACK, AntRules.painted(AntRules.Cell.WHITE));
        assertEquals(AntRules.Cell.WHITE, AntRules.painted(AntRules.Cell.BLACK));
    }
}
