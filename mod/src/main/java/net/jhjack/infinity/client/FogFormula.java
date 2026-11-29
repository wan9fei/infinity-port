package net.jhjack.infinity.client;

/**
 * The 20w14 brightness-dependent fog colour formula, as pure Java.
 *
 * <p>The original {@code GeneratedDimension#getBrightnessDependentFogColor(Vec3 color, float f)}
 * is:
 *
 * <pre>{@code
 * return color.multiply(f * fogA.x + fogB.x,
 *                       f * fogA.y + fogB.y,
 *                       f * fogA.z + fogB.z);
 * }</pre>
 *
 * <p>where {@code color} is the biome fog colour and {@code f} is the sun-height brightness in
 * {@code 0..1}. 1.16's {@code FogRenderer} computed that brightness as
 * {@code clamp(cos(timeOfDay * 2*PI) * 2 + 0.5, 0, 1)} (1 at noon, 0.5 at sunrise/sunset, 0 at
 * midnight). 26.3 has no {@code getTimeOfDay} on the client any more, but its
 * {@code EnvironmentAttributes.SUN_ANGLE} is exactly the same angle measured from "sun overhead":
 * 0 degrees at noon, 90 at sunset, 180 at midnight, 270 at sunrise. Therefore the original
 * brightness can be reproduced verbatim from the attribute:
 *
 * <pre>{@code
 * brightness = clamp(cos(toRadians(sunAngle)) * 2 + 0.5, 0, 1)
 * }</pre>
 *
 * <p>This class deliberately imports no Minecraft type, so it is covered by {@code FogFormulaTest}.
 */
public final class FogFormula {

    /** Fog colours are RGB triples. */
    public static final int CHANNELS = 3;

    private FogFormula() {}

    /**
     * The 1.16 sun-height brightness for a 26.3 {@code visual/sun_angle} value.
     *
     * @param sunAngleDegrees {@code EnvironmentAttributes.SUN_ANGLE} (0 = noon, 180 = midnight)
     * @return the original {@code f} in {@code 0..1}
     */
    public static float brightness(float sunAngleDegrees) {
        double radians = sunAngleDegrees * (Math.PI / 180.0);
        return clamp((float) (Math.cos(radians) * 2.0 + 0.5), 0.0f, 1.0f);
    }

    /**
     * The original formula for one channel: {@code base * (brightness * fogA + fogB)}, clamped.
     *
     * @param base       biome/ambient fog colour channel in {@code 0..1}
     * @param fogA       the dimension's A vector channel
     * @param fogB       the dimension's B vector channel
     * @param brightness sun-height brightness in {@code 0..1}
     * @return the resulting channel in {@code 0..1}
     */
    public static float channel(float base, float fogA, float fogB, float brightness) {
        return clamp(base * (brightness * fogA + fogB), 0.0f, 1.0f);
    }

    /**
     * Applies {@link #channel} to an RGB triple.
     *
     * @param base       base colour (biome fog colour, e.g. 26.3's {@code visual/fog_color})
     * @param fogA       the dimension's {@code fogA}, exactly 3 components
     * @param fogB       the dimension's {@code fogB}, exactly 3 components
     * @param brightness sun-height brightness in {@code 0..1}
     * @return a new 3-element RGB array, every channel clamped to {@code 0..1}
     * @throws IllegalArgumentException when either vector is not exactly 3 components
     */
    public static float[] apply(float[] base, float[] fogA, float[] fogB, float brightness) {
        if (base.length != CHANNELS || fogA.length != CHANNELS || fogB.length != CHANNELS) {
            throw new IllegalArgumentException("fog base/A/B must have 3 channels");
        }
        float[] out = new float[CHANNELS];
        for (int i = 0; i < CHANNELS; i++) {
            out[i] = channel(base[i], fogA[i], fogB[i], brightness);
        }
        return out;
    }

    private static float clamp(float value, float min, float max) {
        // NaN -> min, so a broken attribute can never leak NaN into a fog colour.
        if (!(value >= min)) {
            return min;
        }
        return Math.min(value, max);
    }
}
