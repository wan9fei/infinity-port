package net.jhjack.infinity.world.special.g36;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Golden tests for {@link G36Axes}: the coordinate cross of 20w14inf's {@code origin} dimension
 * ({@code G36.java:71-86}).
 *
 * <p>The original writes a diamond block at {@code (0,0,0)} and then, for {@code i = 1..4},
 * {@code (0,i,0)} lime glass, {@code (i,0,0)} red glass and {@code (0,0,i)} blue glass — only in
 * chunk (0,0). Every assertion below is one line of that loop.
 */
class G36AxesTest {

    @Test
    @DisplayName("the origin is a diamond block and the axes are four blocks long")
    void originAndAxisLength() {
        assertEquals(4, G36Axes.AXIS_LENGTH, "for (int i = 1; i <= 4; i++)");
        assertEquals(1 + 3 * 4, G36Axes.blockCount());
        assertEquals(G36Axes.Kind.ORIGIN, G36Axes.kindAt(0, 0, 0));
    }

    @Test
    @DisplayName("+X is red, +Y is lime and +Z is blue, each 1..4 blocks out")
    void theThreeAxes() {
        for (int i = 1; i <= G36Axes.AXIS_LENGTH; i++) {
            assertEquals(G36Axes.Kind.AXIS_Y, G36Axes.kindAt(0, i, 0), "+Y at " + i);
            assertEquals(G36Axes.Kind.AXIS_X, G36Axes.kindAt(i, 0, 0), "+X at " + i);
            assertEquals(G36Axes.Kind.AXIS_Z, G36Axes.kindAt(0, 0, i), "+Z at " + i);
        }
        // One block further there is nothing, and the negative halves of the axes do not exist.
        assertEquals(G36Axes.Kind.AIR, G36Axes.kindAt(0, G36Axes.AXIS_LENGTH + 1, 0));
        assertEquals(G36Axes.Kind.AIR, G36Axes.kindAt(G36Axes.AXIS_LENGTH + 1, 0, 0));
        assertEquals(G36Axes.Kind.AIR, G36Axes.kindAt(0, 0, G36Axes.AXIS_LENGTH + 1));
        assertEquals(G36Axes.Kind.AIR, G36Axes.kindAt(0, -1, 0));
        assertEquals(G36Axes.Kind.AIR, G36Axes.kindAt(-1, 0, 0));
        assertEquals(G36Axes.Kind.AIR, G36Axes.kindAt(0, 0, -1));
    }

    @Test
    @DisplayName("nothing else in the world is solid: the cross is 13 blocks in one chunk")
    void everythingElseIsVoid() {
        int solid = 0;
        for (int x = -8; x <= 8; x++) {
            for (int y = -4; y <= 8; y++) {
                for (int z = -8; z <= 8; z++) {
                    G36Axes.Kind kind = G36Axes.kindAt(x, y, z);
                    assertEquals(kind != G36Axes.Kind.AIR, G36Axes.isAxis(x, y, z),
                            "isAxis disagrees at " + x + "," + y + "," + z);
                    if (kind != G36Axes.Kind.AIR) {
                        solid++;
                        assertTrue(Math.abs(x) <= G36Axes.AXIS_LENGTH
                                        && Math.abs(y) <= G36Axes.AXIS_LENGTH
                                        && Math.abs(z) <= G36Axes.AXIS_LENGTH,
                                "solid block outside the 5x5x5 cube at " + x + "," + y + "," + z);
                    }
                }
            }
        }
        assertEquals(G36Axes.blockCount(), solid);
        assertTrue(G36Axes.isOriginChunk(0, 0));
        assertFalse(G36Axes.isOriginChunk(1, 0));
        assertFalse(G36Axes.isOriginChunk(0, -1));
    }

    @Test
    @DisplayName("the spawn stands on the top lime glass of the +Y axis")
    void spawnSitsOnTheYAxis() {
        assertEquals(G36Axes.Kind.AXIS_Y, G36Axes.kindAt(0, G36Axes.AXIS_LENGTH, 0),
                "the last +Y block is the spawn floor");
        assertEquals(G36Axes.Kind.AIR, G36Axes.kindAt(0, G36Axes.AXIS_LENGTH + 1, 0),
                "the spawn block itself is free");
    }
}
