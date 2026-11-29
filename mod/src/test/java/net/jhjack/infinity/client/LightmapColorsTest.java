package net.jhjack.infinity.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for the 26.3 {@code lightmap.fsh} port and the M5c allocation-free
 * {@code buildTexture} path used by {@code LightmapMixin}.
 */
class LightmapColorsTest {

    private static LightmapColors.Input input() {
        return new LightmapColors.Input(
                1.4f,               // blockFactor
                1.0f,               // skyFactor
                0.0f,               // nightVisionEffectIntensity
                0.0f,               // darknessEffectScale
                0.0f,               // bossOverlayWorldDarkening
                0.5f,               // brightness (gamma)
                new float[] {0.9f, 0.8f, 0.7f}, // blockLightTint
                new float[] {1.0f, 1.0f, 1.0f}, // skyLightColor
                new float[] {0.1f, 0.1f, 0.1f}, // ambientColor
                new float[] {1.0f, 1.0f, 1.0f}  // nightVisionColor
        );
    }

    private static float[] constantNoise(float value) {
        float[] table = new float[LightmapNoise.TABLE_LENGTH];
        java.util.Arrays.fill(table, value);
        return table;
    }

    @Test
    @DisplayName("buildTexture() matches cell()+noise for every texel")
    void buildMatchesCell() {
        LightmapColors.Input input = input();
        float[] noise = LightmapNoise.table(7);
        int[] pixels = new int[256];
        LightmapColors.buildTexture(input, noise, pixels);

        for (int sky = 0; sky < 16; sky++) {
            for (int block = 0; block < 16; block++) {
                float[] expected = LightmapColors.withNoise(
                        LightmapColors.cell(input, block, sky), noise, block, sky);
                assertEquals(LightmapColors.toArgb(expected), pixels[sky * 16 + block],
                        "texel u=" + block + " v=" + sky);
            }
        }
    }

    @Test
    @DisplayName("noise is added before clamping and never exceeds the amplitude")
    void noiseIsAddedAndClamped() {
        LightmapColors.Input input = input();
        float[] noise = constantNoise(0.05f);
        int[] pixels = new int[256];
        LightmapColors.buildTexture(input, noise, pixels);

        for (int sky = 0; sky < 16; sky++) {
            for (int block = 0; block < 16; block++) {
                float[] plain = LightmapColors.cell(input, block, sky);
                int argb = pixels[sky * 16 + block];
                for (int channel = 0; channel < 3; channel++) {
                    int actual = argb >> (16 - channel * 8) & 0xFF;
                    int expected = Math.round(LightmapNoise.apply(plain[channel], 0.05f) * 255.0f);
                    assertEquals(expected, actual, "u=" + block + " v=" + sky + " ch=" + channel);
                }
            }
        }
    }

    @Test
    @DisplayName("a fully black cell stays black (the shader's 0/0 notGamma case)")
    void blackStaysBlack() {
        LightmapColors.Input black = new LightmapColors.Input(
                0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f,
                new float[] {1.0f, 1.0f, 1.0f},
                new float[] {1.0f, 1.0f, 1.0f},
                new float[] {0.0f, 0.0f, 0.0f},
                new float[] {1.0f, 1.0f, 1.0f});
        float[] cell = LightmapColors.cell(black, 0, 0);
        assertEquals(0.0f, cell[0], 0.0f);
        assertEquals(0.0f, cell[1], 0.0f);
        assertEquals(0.0f, cell[2], 0.0f);
        assertEquals(0xFF000000, LightmapColors.toArgb(cell));
    }

    @Test
    @DisplayName("toArgb packs channels with opaque alpha and clamps")
    void toArgbPacks() {
        assertEquals(0xFFFF0000, LightmapColors.toArgb(1.0f, 0.0f, 0.0f));
        assertEquals(0xFF808080, LightmapColors.toArgb(0.5f, 0.5f, 0.5f));
        assertEquals(0xFFFFFFFF, LightmapColors.toArgb(2.0f, 2.0f, 2.0f));
        assertEquals(0xFF000000, LightmapColors.toArgb(-1.0f, -1.0f, -1.0f));
    }

    @Test
    @DisplayName("full daylight sky light 15 is brighter than the same cell at sky light 0")
    void curveIsMonotonic() {
        float[] dark = LightmapColors.cell(input(), 0, 0);
        float[] bright = LightmapColors.cell(input(), 0, 15);
        assertTrue(bright[0] > dark[0], "sky light should brighten the texel");
        assertTrue(bright[1] > dark[1]);
        assertTrue(bright[2] > dark[2]);
    }

    @Test
    @DisplayName("buildTexture() rejects undersized scratch arrays")
    void rejectsUndersizedBuffers() {
        assertThrows(IllegalArgumentException.class,
                () -> LightmapColors.buildTexture(input(), new float[10], new int[256]));
        assertThrows(IllegalArgumentException.class,
                () -> LightmapColors.buildTexture(input(), constantNoise(0.0f), new int[10]));
    }
}
