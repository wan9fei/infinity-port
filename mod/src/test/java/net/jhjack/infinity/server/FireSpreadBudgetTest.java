package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class FireSpreadBudgetTest {
    @Test void nearbyFiresUseIndependentAllowancesAndResetOnANewTick() {
        var a = new FireSpreadBudget();
        var b = new FireSpreadBudget();
        for (int i = 0; i < FireSpreadBudget.LIMIT; ++i) assertEquals(0, a.delay(23, false, i));
        assertEquals(0, b.delay(23, false, 0));
        for (int jitter = -100; jitter < 100; jitter++) {
            int retry = a.delay(23, false, jitter);
            assertTrue(retry >= 10 && retry <= 41);
        }
        assertEquals(0, a.delay(24, false, 0));
    }

    @Test void distantRetriesNeverTakeSlotsFromNearbyFire() {
        var b = new FireSpreadBudget();
        for (int jitter = -100; jitter < 100; jitter++) {
            int retry = b.delay(0, true, jitter);
            assertTrue(retry >= 100 && retry <= 163);
        }
        for (int i = 0; i < FireSpreadBudget.LIMIT; i++) assertEquals(0, b.delay(0, false, i));
        assertNotEquals(0, b.delay(0, false, 15));
    }
}
