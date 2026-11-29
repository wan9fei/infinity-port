package net.jhjack.infinity.world.special.g10;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.client.LightmapColors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for 20w14inf's G10 ({@code /warp blacklight}) — the {@code 1 - c} lightmap
 * inversion.
 *
 * <p>The lightmap shader itself is already ported to Java ({@link LightmapColors}), so the "daylight
 * becomes black, a cave becomes bright, a torch becomes dark" behaviour can be asserted without a
 * client: build the finished texel colours exactly like the shader does, then invert them.
 */
class G10BlacklightTest {

    /** The frame's lightmap uniforms, matching the shader's inputs (no effects active). */
    private static LightmapColors.Input plainInput(float ambient) {
        return new LightmapColors.Input(
                1.0F,                                   // BlockFactor
                1.0F,                                   // SkyFactor
                0.0F,                                   // NightVisionFactor
                0.0F,                                   // DarknessScale
                0.0F,                                   // BossOverlayWorldDarkeningFactor
                0.0F,                                   // BrightnessFactor (no gamma mix)
                new float[] {1.0F, 1.0F, 1.0F},         // BlockLightTint
                new float[] {1.0F, 1.0F, 1.0F},         // SkyLightColor
                new float[] {ambient, ambient, ambient},// AmbientColor
                new float[] {0.0F, 0.0F, 0.0F});        // NightVisionColor
    }

    @Test
    @DisplayName("1 - c: endpoints flip and the middle is mirrored")
    void invertChannelEndpoints() {
        assertEquals(1.0F, G10Blacklight.invertChannel(0.0F));
        assertEquals(0.0F, G10Blacklight.invertChannel(1.0F));
        assertEquals(0.75F, G10Blacklight.invertChannel(0.25F));
        assertEquals(0.5F, G10Blacklight.invertChannel(0.5F));
        assertEquals(0.1F, G10Blacklight.invertChannel(0.9F), 1.0E-6F);
    }

    @Test
    @DisplayName("out-of-range inputs clamp to 0..1 instead of going negative")
    void invertChannelClamps() {
        assertEquals(0.0F, G10Blacklight.invertChannel(1.5F));
        assertEquals(1.0F, G10Blacklight.invertChannel(-0.5F));
    }

    @Test
    @DisplayName("ARGB inversion keeps alpha and flips RGB")
    void invertArgbKeepsAlpha() {
        assertEquals(0xFFFFFFFF, G10Blacklight.invertArgb(0xFF000000));
        assertEquals(0xFF000000, G10Blacklight.invertArgb(0xFFFFFFFF));
        assertEquals(0xFF00FF00, G10Blacklight.invertArgb(0xFFFF00FF));
        assertEquals(0x80010203, G10Blacklight.invertArgb(0x80FEFDFC));
    }

    @Test
    @DisplayName("inverting twice is the identity")
    void inversionIsAnInvolution() {
        int[] texels = {0xFF000000, 0xFFFFFFFF, 0x80123456, 0xFF00FF00, 0xFF102030};
        for (int texel : texels) {
            assertEquals(texel, G10Blacklight.invertArgb(G10Blacklight.invertArgb(texel)));
        }
        int[] copy = texels.clone();
        G10Blacklight.invertArgbInPlace(copy);
        for (int i = 0; i < copy.length; i++) {
            assertEquals(G10Blacklight.invertArgb(texels[i]), copy[i]);
        }
    }

    @Test
    @DisplayName("daylight (sky 15) becomes black; a dark cave (sky 0) becomes bright")
    void daylightBecomesBlackAndCavesBecomeBright() {
        LightmapColors.Input input = plainInput(0.0F);
        float[] daylight = LightmapColors.cell(input, 0, 15);
        float[] cave = LightmapColors.cell(input, 0, 0);

        assertTrue(daylight[0] > 0.9F, "the shader renders full sky light as white: " + daylight[0]);
        assertEquals(0.0F, cave[0], 1.0E-6F, "no sky and no block light is black");

        float[] invertedDaylight = G10Blacklight.invertRgb(daylight);
        float[] invertedCave = G10Blacklight.invertRgb(cave);
        assertEquals(0.0F, invertedDaylight[0], 1.0E-6F);
        assertEquals(1.0F, invertedCave[0], 1.0E-6F);
        assertTrue(invertedDaylight[0] < invertedCave[0],
                "the inversion must make the sunlit texel darker than the cave texel");
    }

    @Test
    @DisplayName("a torch (block light 15, no sky light) also becomes dark after inversion")
    void torchLightBecomesDark() {
        LightmapColors.Input input = plainInput(0.0F);
        float[] torch = LightmapColors.cell(input, 15, 0);
        assertTrue(torch[0] > 0.9F, "a full block-light texel is white before the inversion");
        float[] inverted = G10Blacklight.invertRgb(torch);
        assertEquals(0.0F, inverted[0], 1.0E-6F);
        assertEquals(0.0F, inverted[1], 1.0E-6F);
        assertEquals(0.0F, inverted[2], 1.0E-6F);
    }

    @Test
    @DisplayName("the description names the formula")
    void describeMentionsTheFormula() {
        assertTrue(G10Blacklight.describe().contains("1 - c"));
        assertEquals(1.0F, G10Blacklight.INVERT_BASE);
    }
}
