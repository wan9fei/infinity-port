package net.jhjack.infinity.worldgen.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Pins the {@code 1 .. 15} radius window and the {@code lerp} used by one placement. */
class ShapeRadiiTest {

    @Test
    void rollZeroKeepsTheMinimumRadius() {
        ShapeRadii radii = ShapeRadii.draw(0.0F, 0.0F);
        assertEquals(1.0F, radii.min());
        assertEquals(1.0F, radii.max());
    }

    @Test
    void maximumRollsSaturateAtFifteen() {
        ShapeRadii radii = ShapeRadii.draw(1.0F, 1.0F);
        assertEquals(6.0F, radii.min());
        // 6 + 10 = 16, clamped to 15.
        assertEquals(15.0F, radii.max());
    }

    @Test
    void midRollsKeepTheOriginalFormula() {
        ShapeRadii radii = ShapeRadii.draw(0.5F, 0.5F);
        assertEquals(3.5F, radii.min(), 1.0E-6F);
        assertEquals(8.5F, radii.max(), 1.0E-6F);
    }

    @Test
    void maxIsAlwaysAtLeastMinAndAtMostFifteen() {
        for (int i = 0; i <= 20; i++) {
            for (int j = 0; j <= 20; j++) {
                ShapeRadii radii = ShapeRadii.draw(i / 20.0F, j / 20.0F);
                assertTrue(radii.min() >= 1.0F && radii.min() <= 6.0F, "min " + radii);
                assertTrue(radii.max() >= radii.min() && radii.max() <= 15.0F, "max " + radii);
            }
        }
    }

    @Test
    void lerpHitsBothEnds() {
        ShapeRadii radii = ShapeRadii.draw(0.5F, 0.5F);
        assertEquals(radii.min(), radii.lerp(0.0F), 1.0E-6F);
        assertEquals(radii.max(), radii.lerp(1.0F), 1.0E-6F);
        assertEquals((radii.min() + radii.max()) / 2.0F, radii.lerp(0.5F), 1.0E-6F);
    }

    @Test
    void degenerateWindowsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new ShapeRadii(0.0F, 1.0F));
        assertThrows(IllegalArgumentException.class, () -> new ShapeRadii(5.0F, 4.0F));
    }
}
