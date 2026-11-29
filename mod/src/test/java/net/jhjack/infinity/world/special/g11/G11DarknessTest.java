package net.jhjack.infinity.world.special.g11;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for 20w14inf's G11 ({@code /warp darkness}) — the radial light falloff.
 */
class G11DarknessTest {

    @Test
    @DisplayName("fully lit inside 50 blocks, black from 100 blocks on")
    void falloffEndpoints() {
        assertEquals(1.0F, G11Darkness.brightness(0.0));
        assertEquals(1.0F, G11Darkness.brightness(25.0));
        assertEquals(1.0F, G11Darkness.brightness(G11Darkness.INNER_RADIUS));
        assertEquals(0.5F, G11Darkness.brightness(75.0), 1.0E-6F);
        assertEquals(0.0F, G11Darkness.brightness(G11Darkness.OUTER_RADIUS));
        assertEquals(0.0F, G11Darkness.brightness(500.0));
    }

    @Test
    @DisplayName("the fade is linear between 50 and 100")
    void falloffIsLinear() {
        assertEquals(0.9F, G11Darkness.brightness(55.0), 1.0E-6F);
        assertEquals(0.6F, G11Darkness.brightness(70.0), 1.0E-6F);
        assertEquals(0.2F, G11Darkness.brightness(90.0), 1.0E-6F);
        float previous = 2.0F;
        for (int distance = 0; distance <= 150; distance++) {
            float current = G11Darkness.brightness(distance);
            assertTrue(current <= previous, "brightness must not increase with distance");
            assertTrue(current >= 0.0F && current <= 1.0F);
            previous = current;
        }
    }

    @Test
    @DisplayName("the distance is horizontal: x/z only, symmetric in all four quadrants")
    void distanceIsHorizontalAndSymmetric() {
        assertEquals(1.0F, G11Darkness.brightness(30, 40), 1.0E-6F, "3-4-5 triangle: distance 50");
        assertEquals(0.0F, G11Darkness.brightness(60, 80), 1.0E-6F, "distance 100");
        assertEquals(0.5F, G11Darkness.brightness(45, 60), 1.0E-6F, "distance 75");
        assertEquals(G11Darkness.brightness(30, 40), G11Darkness.brightness(-30, 40));
        assertEquals(G11Darkness.brightness(30, 40), G11Darkness.brightness(30, -40));
        assertEquals(G11Darkness.brightness(30, 40), G11Darkness.brightness(-30, -40));
    }

    @Test
    @DisplayName("the multipliers are opaque greys: white at the origin, black past 100")
    void argbIsOpaqueGrey() {
        assertEquals(0xFFFFFFFF, G11Darkness.argb(0, 0));
        assertEquals(0xFF000000, G11Darkness.argb(101, 0));
        assertEquals(0xFF808080, G11Darkness.argb(75, 0), "0.5 rounds to 128");
        assertEquals(0xFFFFFFFF, G11Darkness.WHITE);
        assertEquals(0xFF000000, G11Darkness.BLACK);
        assertEquals(0xFF000000, G11Darkness.greyArgb(-1.0F));
        assertEquals(0xFFFFFFFF, G11Darkness.greyArgb(2.0F));
    }

    @Test
    @DisplayName("radius constants and description match the 50..100 rule")
    void constants() {
        assertEquals(50.0, G11Darkness.INNER_RADIUS);
        assertEquals(100.0, G11Darkness.OUTER_RADIUS);
        assertTrue(G11Darkness.describe().contains("50"));
        assertTrue(G11Darkness.describe().contains("100"));
        assertEquals(0x000000, G11Dimension.FOG_COLOR, "G11.getBrightnessDependentFogColor -> Vec3.ZERO");
    }
}
