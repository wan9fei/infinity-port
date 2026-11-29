package net.jhjack.infinity.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for the M5c lightmap noise table.
 *
 * <p>The fix under test is the spatial coherence: the M5b white hash produced a checkerboard because
 * neighbouring lightmap texels (i.e. neighbouring light levels) were uncorrelated. 20w14 sampled a
 * perlin field, which is smooth, so the table must be smooth too.
 */
class LightmapNoiseTest {

    @Test
    @DisplayName("the table is 16x16x3 floats indexed [sky*16+block]")
    void tableShape() {
        float[] table = LightmapNoise.table(0);
        assertEquals(768, table.length);

        assertEquals(0, LightmapNoise.index(0, 0));
        assertEquals(3, LightmapNoise.index(1, 0));
        assertEquals(16 * 3, LightmapNoise.index(0, 1));
        assertEquals(768 - 3, LightmapNoise.index(15, 15));
    }

    @Test
    @DisplayName("the same dimension id always produces the same table")
    void deterministic() {
        float[] first = LightmapNoise.table(7);
        float[] second = LightmapNoise.table(7);
        assertEquals(first.length, second.length);
        for (int i = 0; i < first.length; i++) {
            assertEquals(first[i], second[i], 0.0f, "index " + i);
        }
    }

    @Test
    @DisplayName("different dimension ids produce different tables")
    void dimensionSpecific() {
        float[] a = LightmapNoise.table(0);
        float[] b = LightmapNoise.table(1);
        int differences = 0;
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                differences++;
            }
        }
        assertTrue(differences > a.length / 2, "expected mostly different values, got " + differences);
    }

    @Test
    @DisplayName("every channel stays within +/-AMPLITUDE")
    void bounded() {
        float[] table = LightmapNoise.table(123456);
        for (int i = 0; i < table.length; i++) {
            assertTrue(Math.abs(table[i]) <= LightmapNoise.AMPLITUDE + 1e-6f,
                    "channel out of range at " + i + ": " + table[i]);
        }
    }

    @Test
    @DisplayName("neighbouring texels are correlated (soft grain, not white-noise checkerboard)")
    void smoothAcrossNeighbouringTexels() {
        float[] table = LightmapNoise.table(0);
        float maxStep = 0.0f;
        for (int sky = 0; sky < LightmapNoise.SIZE; sky++) {
            for (int block = 0; block < LightmapNoise.SIZE - 1; block++) {
                for (int channel = 0; channel < LightmapNoise.CHANNELS; channel++) {
                    float left = table[LightmapNoise.index(block, sky) + channel];
                    float right = table[LightmapNoise.index(block + 1, sky) + channel];
                    maxStep = Math.max(maxStep, Math.abs(right - left));
                }
            }
        }
        assertTrue(maxStep <= 0.45f * LightmapNoise.AMPLITUDE,
                "adjacent lightmap texels differ by up to " + maxStep
                        + " (smoothness must scale with AMPLITUDE; white noise was ~0.2 at 1/10 scale)");
    }

    @Test
    @DisplayName("apply() adds and clamps to 0..1")
    void applyClamps() {
        assertEquals(0.5f, LightmapNoise.apply(0.45f, 0.05f), 1e-6f);
        assertEquals(1.0f, LightmapNoise.apply(0.99f, 0.05f), 1e-6f);
        assertEquals(0.0f, LightmapNoise.apply(0.01f, -0.05f), 1e-6f);
        assertEquals(1.0f, LightmapNoise.apply(0.5f, 1.0f), 1e-6f);
    }
}
