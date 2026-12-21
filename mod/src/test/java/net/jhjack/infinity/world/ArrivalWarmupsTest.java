package net.jhjack.infinity.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.level.ChunkPos;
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
    void playerStrengthGridHasNoHolesNoExcessAndSendableInteriorAtEveryViewDistance() {
        var origin = new ChunkPos(-27, 17);
        for (int view = 1; view <= 32; view++) {
            var sites = ArrivalWarmups.ticketCenters(origin, view);
            int size = ArrivalWarmups.minimumRadius(view);
            int[][] strength = new int[2 * view + 1][2 * view + 1];
            for (var pos : sites) {
                int cx = pos.x() - origin.x(), cz = pos.z() - origin.z();
                assertTrue(Math.max(Math.abs(cx), Math.abs(cz)) + size <= view);
                for (int dx = -size; dx <= size; dx++) {
                    for (int dz = -size; dz <= size; dz++) {
                        int x = cx + dx + view, z = cz + dz + view;
                        int depth = 1 + size - Math.max(Math.abs(dx), Math.abs(dz));
                        strength[x][z] = Math.max(strength[x][z], depth);
                    }
                }
            }
            for (int x = -view; x <= view; x++) {
                for (int z = -view; z <= view; z++) {
                    int required = Math.max(Math.abs(x), Math.abs(z)) == view ? 1 : 2;
                    assertTrue(strength[x + view][z + view] >= required);
                }
            }
        }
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
    void largeArrivalTicketsOutliveTheTransitionAndDoNotDrainTogether() {
        int last = -3;
        var times = new java.util.ArrayList<Integer>();
        for (int tick = 1200; tick <= 1210; tick++) {
            if (ArrivalWarmups.dueForRelease(tick, 1200, last)) {
                times.add(tick);
                last = tick;
            }
        }
        assertEquals(java.util.List.of(1203, 1206, 1209), times);
        assertFalse(ArrivalWarmups.dueForRelease(1212, 1210, last));
        assertTrue(ArrivalWarmups.dueForRelease(1213, 1210, last));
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
