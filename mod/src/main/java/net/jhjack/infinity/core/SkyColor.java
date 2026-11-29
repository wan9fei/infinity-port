package net.jhjack.infinity.core;

/**
 * Deterministic sky colour of a random 20w14 dimension, as pure Java.
 *
 * <h2>Why a derived colour and not a new random draw</h2>
 * The original {@code GeneratedDimension} never randomised the sky: 1.16 rendered
 * {@code Biome#getSkyColor} (a function of temperature) and the port reproduced that as the biome
 * attribute {@code visual/sky_color}. The result is the familiar day-blue in almost every random
 * dimension, while the dimension's random tint only showed up in the fog formula
 * ({@code FogFormula}, built from {@code fogA}/{@code fogB}). This class turns that tint into a sky
 * colour <b>without consuming any RNG</b>, so the 23-step {@link DimensionSpec} stream — and every
 * golden vector that pins it — is untouched.
 *
 * <h2>Formula</h2>
 * <pre>{@code
 * mix[i] = 0.5 * fogA[i] + 0.5 * fogB[i]          // 50/50 blend of the two tint vectors
 * day[i] = 0.15 + 0.85 * mix[i]                   // visibility lift, see below
 * night[i] = day[i] * (0.15 + 0.85 * brightness)  // 1.16 sun-height brightness
 * }</pre>
 *
 * <p>{@code mix} is a 50/50 blend of the dimension's two random tint vectors. Both are uniform draws
 * in {@code 0..1}, so the blend also stays in {@code 0..1} and uses both halves of the dimension's
 * random colour. It is deliberately <b>not</b> the M5b fog formula at a fixed brightness (that would
 * be {@code brightness * fogA + fogB} and can exceed 1), but it is built from the same two vectors,
 * so the sky and the fog of one dimension share the same random source instead of being unrelated
 * colours. The {@code 0.15} lift matters: {@code fogA}/{@code fogB} are uniform draws, so roughly 6%
 * of dimensions have at least one channel below 0.1 and would show a nearly black sky at noon.
 * Lifting every channel keeps the hue but guarantees a visible day sky.
 *
 * <p>The night variant keeps the same hue at 15% brightness instead of 26.3's timeline
 * {@code visual/sky_color} multiply, which reaches pure black at midnight. The day/night factor is
 * 1.16's {@code FogFormula#brightness} (1 at noon, 0.5 at sunrise/sunset, 0 at midnight), so the
 * original day cycle is reproduced.
 *
 * <p>This class imports no Minecraft type (only {@link DimensionSpec}), so it is covered by the
 * plain-JVM test suite ({@code SkyColorTest}).
 */
public final class SkyColor {

    /** RGB has three channels, like the client's {@code FogFormula}. */
    public static final int CHANNELS = 3;

    /**
     * Minimum value of a day-sky channel: {@code day = DAY_LIFT + (1 - DAY_LIFT) * mix}.
     *
     * <p>Chosen so a uniform {@code mix = 0} still renders a readable colour while the hue of the
     * 94% of dimensions with all channels above 0.1 is preserved almost unchanged.
     */
    public static final float DAY_LIFT = 0.15f;

    /**
     * Night sky brightness relative to the day colour: {@code night = day * NIGHT_FLOOR} at
     * midnight. The original 1.16 factor reached zero (black); 15% keeps the dimension's hue
     * recognisable at night, which is the point of the feature.
     */
    public static final float NIGHT_FLOOR = 0.15f;

    private SkyColor() {}

    /**
     * The day colour of a dimension, from its spec.
     *
     * @param spec the dimension spec (only {@link DimensionSpec#fogA()} / {@code fogB} are read)
     * @return a new 3-element RGB array in {@code DAY_LIFT..1}
     */
    public static float[] derive(DimensionSpec spec) {
        return derive(spec.fogA(), spec.fogB());
    }

    /**
     * The day colour from the raw fog vectors.
     *
     * @param fogA the dimension's fog A vector (3 doubles, {@code 0..1})
     * @param fogB the dimension's fog B vector (3 doubles, {@code 0..1})
     * @return a new 3-element RGB array in {@code DAY_LIFT..1}
     * @throws IllegalArgumentException when either vector is not exactly 3 components
     * @throws NullPointerException     when either vector is {@code null}
     */
    public static float[] derive(double[] fogA, double[] fogB) {
        if (fogA.length != CHANNELS || fogB.length != CHANNELS) {
            throw new IllegalArgumentException("sky colour needs 3 fog A/B channels");
        }
        float[] out = new float[CHANNELS];
        for (int i = 0; i < CHANNELS; i++) {
            double mix = 0.5 * fogA[i] + 0.5 * fogB[i];
            out[i] = clamp01((float) (DAY_LIFT + (1.0 - DAY_LIFT) * mix));
        }
        return out;
    }

    /**
     * The 1.16 sun-height multiplier used for the night variant.
     *
     * @param brightness {@code FogFormula#brightness(sunAngle)} in {@code 0..1}
     * @return {@code NIGHT_FLOOR..1}, clamped; a non-finite input falls back to the night floor
     */
    public static float nightFactor(float brightness) {
        if (!Float.isFinite(brightness)) {
            return NIGHT_FLOOR;
        }
        return NIGHT_FLOOR + (1.0f - NIGHT_FLOOR) * clamp01(brightness);
    }

    /**
     * Applies {@link #nightFactor(float)} to a day colour.
     *
     * @param dayColour a 3-element RGB array (usually {@link #derive(DimensionSpec)})
     * @param brightness {@code FogFormula#brightness(sunAngle)} in {@code 0..1}
     * @return a new 3-element RGB array
     * @throws IllegalArgumentException when the colour is not exactly 3 components
     */
    public static float[] applyNight(float[] dayColour, float brightness) {
        if (dayColour.length != CHANNELS) {
            throw new IllegalArgumentException("sky colour needs 3 channels");
        }
        float factor = nightFactor(brightness);
        float[] out = new float[CHANNELS];
        for (int i = 0; i < CHANNELS; i++) {
            out[i] = clamp01(dayColour[i] * factor);
        }
        return out;
    }

    /**
     * Rec. 601 luminance, the same weights 1.16 used when it blended the rain colour into the sky.
     *
     * @param red   red channel in {@code 0..1}
     * @param green green channel in {@code 0..1}
     * @param blue  blue channel in {@code 0..1}
     * @return {@code 0.3r + 0.59g + 0.11b}
     */
    public static float luminance(float red, float green, float blue) {
        return 0.3f * red + 0.59f * green + 0.11f * blue;
    }

    /**
     * The colour as {@code 0xRRGGBB}, for docs and the {@code -Dinfinity.debug.render} evidence line.
     *
     * @param colour a 3-element RGB array in {@code 0..1}
     * @return the packed 24-bit colour
     */
    public static int toRgb24(float[] colour) {
        if (colour.length != CHANNELS) {
            throw new IllegalArgumentException("sky colour needs 3 channels");
        }
        int red = channel(colour[0]);
        int green = channel(colour[1]);
        int blue = channel(colour[2]);
        return (red << 16) | (green << 8) | blue;
    }

    /** {@code #rrggbb} form of {@link #toRgb24(float[])}. */
    public static String hex(float[] colour) {
        return String.format(java.util.Locale.ROOT, "#%06x", toRgb24(colour));
    }

    private static int channel(float value) {
        return Math.max(0, Math.min(255, Math.round(clamp01(value) * 255.0f)));
    }

    /**
     * Clamps a channel to {@code 0..1}; NaN maps to 0 so a broken attribute can never leak NaN into
     * the sky colour.
     */
    public static float clamp01(float value) {
        if (!(value >= 0.0f)) {
            return 0.0f;
        }
        return Math.min(value, 1.0f);
    }
}
