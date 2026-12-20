package net.jhjack.infinity.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class ArrivalWarmupsTest {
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
