package net.jhjack.infinity.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ArrivalWarmupsTest {
    @Test
    void fiveByFiveIsTheMinimumUnlessViewDistanceIsSmaller() {
        assertEquals(1, ArrivalWarmups.minimumRadius(1));
        assertEquals(2, ArrivalWarmups.minimumRadius(2));
        assertEquals(2, ArrivalWarmups.minimumRadius(12));
        assertEquals(2, ArrivalWarmups.minimumRadius(32));
    }

    @Test
    void expandOneFinishedRingAtATimeAndRespectChangesToViewDistance() {
        assertEquals(2, ArrivalWarmups.nextRadius(0, 0, 12));
        assertEquals(1, ArrivalWarmups.nextRadius(0, 0, 1));
        for (int view = 2; view <= 32; view++) {
            for (int radius = 2; radius < view; radius++) {
                assertEquals(radius, ArrivalWarmups.nextRadius(radius, radius - 1, view));
                assertEquals(radius + 1, ArrivalWarmups.nextRadius(radius, radius, view));
            }
            assertEquals(view, ArrivalWarmups.nextRadius(view, view, view));
            assertEquals(view, ArrivalWarmups.nextRadius(32, 31, view));
        }
    }

    @Test
    void baseWorkAndTickPressureAlwaysTakePriorityOverOuterRings() {
        assertTrue(ArrivalWarmups.canExpand(false, 0, 18_000_000, 22_000_000));
        assertFalse(ArrivalWarmups.canExpand(true, 0, 18_000_000, 22_000_000));
        assertFalse(ArrivalWarmups.canExpand(false, 1, 18_000_000, 22_000_000));
        assertFalse(ArrivalWarmups.canExpand(false, 0, 34_000_000, 22_000_000));
        assertFalse(ArrivalWarmups.canExpand(false, 0, 18_000_000, 38_000_000));
    }

    @Test
    void allTeamsShareOneBudgetWithTickHeadroom() {
        assertEquals(5_000_000L, ArrivalWarmups.budgetNanos(0));
        assertEquals(5_000_000L, ArrivalWarmups.budgetNanos(18_000_000L));
        assertEquals(1_000_000L, ArrivalWarmups.budgetNanos(38_000_000L));
        assertEquals(0, ArrivalWarmups.budgetNanos(39_000_000L));
        assertEquals(0, ArrivalWarmups.budgetNanos(51_000_000L));
    }

    @Test
    void cancellingAnUnknownOrAlreadyReleasedIdIsSafe() {
        ArrivalWarmups pending = new ArrivalWarmups(null);
        pending.cancel(52);
        pending.clear();
        pending.cancel(52);
        assertFalse(pending.ready(52));
        assertFalse(pending.failed(52));
    }
}
