package net.jhjack.infinity.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for the per-dimension sky colour.
 *
 * <p>{@link SkyColor} only depends on {@link DimensionSpec#fogA()} / {@code fogB()}, so this runs in
 * the same plain-JVM suite as the golden-vector tests: no Minecraft, no Fabric, no bootstrap.
 */
class SkyColorTest {

    private static final int[] SAMPLE_IDS = {0, 1, 7, 31, 4242, 628381};

    @Test
    @DisplayName("the colour is a pure function of the spec (same id -> same colour)")
    void deterministic() {
        for (int id : SAMPLE_IDS) {
            assertArrayEquals(SkyColor.derive(DimensionSpec.from(id)),
                    SkyColor.derive(DimensionSpec.from(id)), "id " + id);
        }
    }

    @Test
    @DisplayName("every channel is in 0.15..1 for a broad id sweep")
    void channelsStayInRange() {
        for (int id = -200; id < 2_000; id += 3) {
            float[] colour = SkyColor.derive(DimensionSpec.from(id));
            assertEquals(SkyColor.CHANNELS, colour.length, "channels id " + id);
            for (float channel : colour) {
                assertTrue(channel >= SkyColor.DAY_LIFT - 1.0e-6f,
                        "channel below DAY_LIFT for id " + id + ": " + channel);
                assertTrue(channel <= 1.0f, "channel above 1 for id " + id + ": " + channel);
            }
        }
    }

    @Test
    @DisplayName("different ids give different colours (>99% distinct over 1000 ids)")
    void differentIdsGiveDifferentColours() {
        Set<Integer> colours = new HashSet<>();
        int count = 0;
        for (int id = 0; id < 1_000; id++) {
            colours.add(SkyColor.toRgb24(SkyColor.derive(DimensionSpec.from(id))));
            count++;
        }
        assertTrue(colours.size() >= 995,
                "expected >= 995 distinct RGB values over " + count + " ids, got " + colours.size());
    }

    @Test
    @DisplayName("adjacent ids are not accidentally identical")
    void adjacentIdsDiffer() {
        for (int id = 0; id < 200; id++) {
            assertNotEquals(SkyColor.toRgb24(SkyColor.derive(DimensionSpec.from(id))),
                    SkyColor.toRgb24(SkyColor.derive(DimensionSpec.from(id + 1))),
                    "ids " + id + " and " + (id + 1));
        }
    }

    @Test
    @DisplayName("the documented sample colours stay stable")
    void sampleColoursArePinned() {
        // Filled from the same formula; pinned so a future refactor cannot silently repaint every
        // dimension. See docs/research/28-particles-and-sky.md.
        assertEquals("#a272dd", SkyColor.hex(SkyColor.derive(DimensionSpec.from(0))), "id 0");
        assertEquals("#439c8e", SkyColor.hex(SkyColor.derive(DimensionSpec.from(1))), "id 1");
        assertEquals("#d19192", SkyColor.hex(SkyColor.derive(DimensionSpec.from(7))), "id 7");
        assertEquals("#62c17c", SkyColor.hex(SkyColor.derive(DimensionSpec.from(31))), "id 31");
        assertEquals("#e26bc4", SkyColor.hex(SkyColor.derive(DimensionSpec.from(4242))), "id 4242");
        assertEquals("#6ca0cc", SkyColor.hex(SkyColor.derive(DimensionSpec.from(628381))), "id 628381");
    }

    @Test
    @DisplayName("the formula is the lifted 50/50 blend of fogA and fogB")
    void formulaUsesTheTintBlend() {
        double[] fogA = {1.0, 0.0, 0.5};
        double[] fogB = {0.0, 1.0, 0.5};
        float[] colour = SkyColor.derive(fogA, fogB);
        // mix = (0.5, 0.5, 0.5) -> day = 0.15 + 0.85 * 0.5
        for (float channel : colour) {
            assertEquals(0.575f, channel, 1.0e-6f);
        }
        // mix = (0, 0, 0) is lifted to the floor, never pure black.
        float[] dark = SkyColor.derive(new double[] {0, 0, 0}, new double[] {0, 0, 0});
        for (float channel : dark) {
            assertEquals(SkyColor.DAY_LIFT, channel, 1.0e-6f);
        }
    }

    @Test
    @DisplayName("malformed fog vectors are rejected")
    void malformedVectorsThrow() {
        assertThrows(IllegalArgumentException.class,
                () -> SkyColor.derive(new double[] {0, 0}, new double[] {0, 0, 0}));
        assertThrows(IllegalArgumentException.class,
                () -> SkyColor.derive(new double[] {0, 0, 0}, new double[] {0, 0, 0, 0}));
        assertThrows(IllegalArgumentException.class,
                () -> SkyColor.applyNight(new float[] {1, 1}, 1.0f));
        assertThrows(IllegalArgumentException.class,
                () -> SkyColor.toRgb24(new float[] {1, 1}));
    }

    @Test
    @DisplayName("night factor is 1 at noon, 15% at midnight, clamped")
    void nightFactor() {
        assertEquals(1.0f, SkyColor.nightFactor(1.0f), 1.0e-6f);
        assertEquals(SkyColor.NIGHT_FLOOR, SkyColor.nightFactor(0.0f), 1.0e-6f);
        assertEquals(0.575f, SkyColor.nightFactor(0.5f), 1.0e-6f);
        assertEquals(SkyColor.NIGHT_FLOOR, SkyColor.nightFactor(-3.0f), 1.0e-6f);
        assertEquals(1.0f, SkyColor.nightFactor(7.0f), 1.0e-6f);
        assertEquals(SkyColor.NIGHT_FLOOR, SkyColor.nightFactor(Float.NaN), 1.0e-6f);
    }

    @Test
    @DisplayName("applyNight scales the day colour and never leaves 0..1")
    void applyNightScales() {
        float[] day = {0.8f, 0.4f, 1.0f};
        assertArrayEquals(day, SkyColor.applyNight(day, 1.0f), 1.0e-6f);
        float[] midnight = SkyColor.applyNight(day, 0.0f);
        assertEquals(0.8f * SkyColor.NIGHT_FLOOR, midnight[0], 1.0e-6f);
        assertEquals(0.4f * SkyColor.NIGHT_FLOOR, midnight[1], 1.0e-6f);
        assertEquals(1.0f * SkyColor.NIGHT_FLOOR, midnight[2], 1.0e-6f);
        for (float channel : SkyColor.applyNight(new float[] {1.0f, 1.0f, 1.0f}, 5.0f)) {
            assertTrue(channel >= 0.0f && channel <= 1.0f);
        }
    }

    @Test
    @DisplayName("luminance uses the documented 0.3/0.59/0.11 weights")
    void luminanceWeights() {
        assertEquals(0.0f, SkyColor.luminance(0, 0, 0), 1.0e-6f);
        assertEquals(1.0f, SkyColor.luminance(1, 1, 1), 1.0e-6f);
        assertEquals(0.3f, SkyColor.luminance(1, 0, 0), 1.0e-6f);
        assertEquals(0.59f, SkyColor.luminance(0, 1, 0), 1.0e-6f);
        assertEquals(0.11f, SkyColor.luminance(0, 0, 1), 1.0e-6f);
    }

    @Test
    @DisplayName("channel clamping maps NaN to 0 and clamps out-of-range values")
    void channelClamping() {
        assertEquals(0.0f, SkyColor.clamp01(Float.NaN), 0.0f);
        assertEquals(0.0f, SkyColor.clamp01(-4.0f), 0.0f);
        assertEquals(1.0f, SkyColor.clamp01(4.0f), 0.0f);
        assertEquals(0.25f, SkyColor.clamp01(0.25f), 0.0f);
    }
}
