package net.jhjack.infinity.portal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LandingScanTest {
    @Test
    void keepsFeetAtTheSendableCenterIncludingNegativeWorldCoordinates() {
        for (int origin = -32; origin <= 32; origin++) {
            int count = 0;
            for (int x = origin - 15; x <= origin + 15; x++) {
                if (ArrivalPortal.LandingScan.insideCenter(x, origin)) {
                    count++;
                    assertEquals(Math.floorDiv(origin, 16), Math.floorDiv(x, 16));
                    for (int dx = -3; dx <= 3; dx++) {
                        assertTrue(Math.abs(Math.floorDiv(x + dx, 16) - Math.floorDiv(origin, 16)) <= 1);
                    }
                }
            }
            assertEquals(16, count);
        }
    }
}
