package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.IntPredicate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure arrival arithmetic of the M42-G inverted sample: where the hanging "ceiling" of one column is
 * and where the hand-built arrival ledge must be placed so the player is under it and never falls
 * into the void.
 *
 * <p>No bootstrap: the column is a {@code boolean[]} mapped to an {@code IntPredicate}, exactly the
 * shape of the world-facing lambda in {@code InvertedSamplePlacement}.
 */
class InvertedArrivalMathTest {

    /** The sample's overworld box. */
    private static final int MIN_Y = -64;
    private static final int MAX_Y_EXCLUSIVE = 320;

    @Test
    @DisplayName("ceiling = the first downward-facing surface from the top")
    void ceilingOfAMirroredColumn() {
        // A mirrored plains column: air below (world bottom + added bedrock floor handled by the
        // caller's predicate: only the hanging body is solid here), the body at 193..319.
        boolean[] solid = new boolean[MAX_Y_EXCLUSIVE - MIN_Y];
        for (int y = 193; y <= 319; y++) {
            solid[y - MIN_Y] = true;
        }
        assertEquals(193, SampleDimensions.ceilingY(MIN_Y, MAX_Y_EXCLUSIVE, predicate(solid)));
    }

    @Test
    @DisplayName("with detached masses the lowest one provides the visible ceiling")
    void ceilingPicksTheLowestMass() {
        boolean[] solid = new boolean[MAX_Y_EXCLUSIVE - MIN_Y];
        for (int y = 200; y <= 240; y++) {
            solid[y - MIN_Y] = true;
        }
        for (int y = 260; y <= 319; y++) {
            solid[y - MIN_Y] = true;
        }
        assertEquals(200, SampleDimensions.ceilingY(MIN_Y, MAX_Y_EXCLUSIVE, predicate(solid)),
                "scanning upward finds the bottom of the lowest hanging mass, which is the ceiling"
                        + " the player under the landscape sees; the upper mass is irrelevant");
    }

    @Test
    @DisplayName("open/fully-solid columns report minY and fall back to open-space placement")
    void ceilingFallbacks() {
        boolean[] nothing = new boolean[MAX_Y_EXCLUSIVE - MIN_Y];
        assertEquals(MIN_Y, SampleDimensions.ceilingY(MIN_Y, MAX_Y_EXCLUSIVE, predicate(nothing)));
        boolean[] floorOnly = new boolean[MAX_Y_EXCLUSIVE - MIN_Y];
        floorOnly[(-64) - MIN_Y] = true;
        floorOnly[(-63) - MIN_Y] = true;
        assertEquals(MIN_Y, SampleDimensions.ceilingY(MIN_Y, MAX_Y_EXCLUSIVE, predicate(floorOnly)));
        boolean[] full = new boolean[MAX_Y_EXCLUSIVE - MIN_Y];
        java.util.Arrays.fill(full, true);
        assertEquals(MIN_Y, SampleDimensions.ceilingY(MIN_Y, MAX_Y_EXCLUSIVE, predicate(full)));
    }

    @Test
    @DisplayName("the ledge sits ARRIVAL_GAP below the ceiling, clamped inside the box")
    void platformPlacement() {
        int expected = 193 - SampleDimensions.ARRIVAL_GAP;
        assertEquals(expected, SampleDimensions.platformY(MIN_Y, MAX_Y_EXCLUSIVE, 193));
        // Never inside the bedrock floor: floor is minY..minY+FLOOR_LAYERS-1, margin keeps air.
        // A missing ceiling (ceilingY <= minY) falls back to ARRIVAL_GAP above the floor.
        int lowest = MIN_Y + SampleDimensions.ARRIVAL_FLOOR_MARGIN;
        assertEquals(lowest + SampleDimensions.ARRIVAL_GAP,
                SampleDimensions.platformY(MIN_Y, MAX_Y_EXCLUSIVE, MIN_Y - 6));
        assertEquals(lowest + SampleDimensions.ARRIVAL_GAP,
                SampleDimensions.platformY(MIN_Y, MAX_Y_EXCLUSIVE, MIN_Y));
        // A ceiling just above the floor can only ask for a platform below the floor margin; the
        // clamp keeps it above the floor margin.
        assertEquals(lowest, SampleDimensions.platformY(MIN_Y, MAX_Y_EXCLUSIVE, MIN_Y + 7));
        // Never at/above the build limit.
        int highest = MAX_Y_EXCLUSIVE - 1 - SampleDimensions.ARRIVAL_TOP_MARGIN;
        assertEquals(highest, SampleDimensions.platformY(MIN_Y, MAX_Y_EXCLUSIVE, 360));
        // A tall ceiling still leaves a usable ledge (top-of-world bedrock cap on ocean columns).
        assertEquals(319 - SampleDimensions.ARRIVAL_GAP,
                SampleDimensions.platformY(MIN_Y, MAX_Y_EXCLUSIVE, 319));
    }

    @Test
    @DisplayName("a small box still yields a platform inside the box")
    void smallBox() {
        // height 32 (minY=-16, maxYExclusive=16): the requested ceiling-40 is above the box, so the
        // top margin wins.
        int y = SampleDimensions.platformY(-16, 16, -16);
        assertEquals(16 - 1 - SampleDimensions.ARRIVAL_TOP_MARGIN, y);
        // height 16 (minY=-16, maxYExclusive=0): floor margin and top margin collide, fall back to
        // the box middle instead of leaking outside the build height.
        int tight = SampleDimensions.platformY(-16, 0, -16);
        assertEquals(-16 + 8, tight);
        assertTrue(tight > -16 && tight < 0, "tight platform inside the box: " + tight);
    }

    private static IntPredicate predicate(boolean[] solid) {
        return y -> y >= MIN_Y && y < MAX_Y_EXCLUSIVE && solid[y - MIN_Y];
    }
}
