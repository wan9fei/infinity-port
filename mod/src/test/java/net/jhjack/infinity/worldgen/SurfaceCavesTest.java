package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Sanity bounds for the SURFACE cave fields: surface stays solid, underground is carved but not hollow. */
class SurfaceCavesTest {

    private static final int MIN_Y = -64;
    private static final int SURFACE_Y = 80;

    @Test
    void neverCarvesTheSurfaceMargin() {
        InfinityNoise noise = new InfinityNoise(1234L);
        for (int y = SURFACE_Y - 3; y <= SURFACE_Y; y++) {
            for (int x = -32; x <= 32; x += 8) {
                for (int z = -32; z <= 32; z += 8) {
                    assertFalse(SurfaceCaves.isNoiseCave(noise, x, y, z, SURFACE_Y, MIN_Y),
                            "surface margin carved at " + x + "," + y + "," + z);
                }
            }
        }
    }

    @Test
    void neverCarvesBedrockFloor() {
        InfinityNoise noise = new InfinityNoise(42L);
        assertFalse(SurfaceCaves.isNoiseCave(noise, 0, MIN_Y, 0, SURFACE_Y, MIN_Y));
        assertFalse(SurfaceCaves.isNoiseCave(noise, 0, MIN_Y + 1, 0, SURFACE_Y, MIN_Y));
    }

    @Test
    void carvesSomeButNotMostOfTheUnderground() {
        InfinityNoise noise = new InfinityNoise(2026L);
        int carved = 0;
        int total = 0;
        for (int y = MIN_Y + 4; y < SURFACE_Y - 6; y += 3) {
            for (int x = -48; x <= 48; x += 4) {
                for (int z = -48; z <= 48; z += 4) {
                    total++;
                    if (SurfaceCaves.isNoiseCave(noise, x, y, z, SURFACE_Y, MIN_Y)) {
                        carved++;
                    }
                }
            }
        }
        double ratio = carved / (double) total;
        assertTrue(ratio > 0.005, "caves too rare: " + ratio);
        assertTrue(ratio < 0.35, "caves too dense: " + ratio);
    }

    @Test
    void isDeterministic() {
        InfinityNoise a = new InfinityNoise(7L);
        InfinityNoise b = new InfinityNoise(7L);
        for (int y = -20; y < 40; y += 7) {
            assertEquals(SurfaceCaves.isNoiseCave(a, 13, y, -9, SURFACE_Y, MIN_Y),
                    SurfaceCaves.isNoiseCave(b, 13, y, -9, SURFACE_Y, MIN_Y));
        }
    }
}
