package net.jhjack.infinity.worldgen;

import java.util.Locale;

/**
 * Pure parameters of the overworld-family relief rebuild ({@link ReliefTuning}).
 *
 * <p>The vanilla overworld density is
 *
 * <pre>
 * sloped = 4 * quarterNegative( (depth + jaggedness * halfNegative(jaggedNoise)) * factor )
 *          + base3dNoise
 * depth  = yGradient(-64:1.5 .. 320:-1.5) + offset
 * </pre>
 *
 * so a column's height is (approximately)
 *
 * <pre>
 * height = 63.5 + (offsetClimate + jaggedness * jaggedNoise - base3dNoise / (4*factor))
 *                / 0.0078125
 * </pre>
 *
 * The four knobs therefore map one-to-one onto the four visible properties:
 *
 * <ul>
 *   <li>{@link #relief()} scales the <b>climate</b> part of {@code offset} (mountains and
 *       valleys), leaving the {@code -0.50375} sea-level baseline and (by default) the negative
 *       ocean part untouched. 1 = vanilla, 0.5 = half the relief, 0 = sea-level plane;</li>
 *   <li>{@link #sharpness()} multiplies {@code factor}; the base 3D noise contribution is
 *       divided by it, so larger values flatten the small-scale bumps. This is the exact
 *       opposite of the amplified transform ({@code factor -> 1.25 - 6.25/(factor+5)});</li>
 *   <li>{@link #jaggedness()} scales the jagged ridge spline (amplified doubles it);</li>
 *   <li>{@link #baseScale()} and {@link #baseFreq()} replace the {@code base_3d_noise}
 *       {@code BlendedNoise(0.25, 0.125, 80, 160, 8)} with a scaled / lower-frequency copy.
 *       Changing the frequency is the only way to make the surface genuinely broader rather
 *       than merely lower.</li>
 * </ul>
 *
 * <p>{@link #caves()} keeps the vanilla cave graph. The old {@code gentle} experiments dropped
 * it (and therefore also dropped the vanilla {@code slide}/{@code beardifier}); that made the
 * density disagree with the surface rule's preliminary surface and produced grass/dirt slices.
 */
public record ReliefParams(
        float relief,
        float sharpness,
        float jaggedness,
        float baseScale,
        float baseFreq,
        boolean caves,
        int cellXZ,
        int cellY,
        float yScale) {

    /** Default interpolation cell: vanilla's 4 (xz) by 8 (y). */
    public static final int DEFAULT_CELL_XZ = 4;
    public static final int DEFAULT_CELL_Y = 8;

    /** Backwards-compatible constructor using the vanilla 4x8 interpolation cells. */
    public ReliefParams(float relief, float sharpness, float jaggedness, float baseScale,
                        float baseFreq, boolean caves) {
        this(relief, sharpness, jaggedness, baseScale, baseFreq, caves,
                DEFAULT_CELL_XZ, DEFAULT_CELL_Y, 1.0F);
    }

    /** Constructor with explicit cells and the default vertical scale. */
    public ReliefParams(float relief, float sharpness, float jaggedness, float baseScale,
                        float baseFreq, boolean caves, int cellXZ, int cellY) {
        this(relief, sharpness, jaggedness, baseScale, baseFreq, caves, cellXZ, cellY, 1.0F);
    }

    /** Vanilla terrain: no rebuild at all. */
    public static final ReliefParams NONE = new ReliefParams(1.0F, 1.0F, 1.0F, 1.0F, 1.0F, true);

    /** Smallest accepted relief (0 would erase the climate relief completely). */
    public static final float MIN_RELIEF = 0.0F;

    /** Largest accepted relief; 1 is vanilla. */
    public static final float MAX_RELIEF = 1.0F;

    /** Smallest accepted factor multiplier (softer than vanilla). */
    public static final float MIN_SHARPNESS = 0.25F;

    /** Largest accepted factor multiplier (much smoother small-scale noise). */
    public static final float MAX_SHARPNESS = 8.0F;

    /**
     * Derives the parameters of the historical {@code gentle=} option.
     *
     * <p>{@code gentle} is the fraction of relief removed, but the relief floor is 0.40: below that
     * a 171-block mountain would become a nearly flat plain at y≈85, which is not "a lower
     * mountain". The remaining noise is smoothed as well (factor and jaggedness), which is what the
     * old bias-only version failed to do.
     */
    public static ReliefParams fromGentle(double gentle) {
        float g = (float) Math.max(0.0D, Math.min(0.95D, gentle));
        if (g < 0.01F) {
            return NONE;
        }
        return new ReliefParams(
                Math.max(0.40F, 1.0F - g),
                1.0F + 8.0F * g,
                1.0F - g,
                0.85F,
                1.0F - 0.80F * g,
                true,
                2,
                4);
    }

    /** The {@code smooth} shorthand: the configuration accepted in the M19 visual test. */
    public static final ReliefParams SMOOTH = new ReliefParams(0.50F, 5.00F, 0.0F, 0.80F, 0.50F,
            true, 2, 4);

    /** The {@code spiky} shorthand: keep the height but make the ridges and noise finer. */
    public static final ReliefParams SPIKY = new ReliefParams(1.0F, 0.80F, 1.30F, 1.10F, 1.30F, true);

    public boolean isIdentity() {
        return relief == 1.0F
                && sharpness == 1.0F
                && jaggedness == 1.0F
                && baseScale == 1.0F
                && baseFreq == 1.0F
                && cellXZ == DEFAULT_CELL_XZ
                && cellY == DEFAULT_CELL_Y
                && yScale == 1.0F
                && caves;
    }

    /** Key fragment for the non-default values, in a stable order. */
    public String tag() {
        StringBuilder tag = new StringBuilder();
        append(tag, "_rf", relief);
        append(tag, "_sh", sharpness);
        append(tag, "_jg", jaggedness);
        append(tag, "_bs", baseScale);
        append(tag, "_bf", baseFreq);
        if (cellXZ != DEFAULT_CELL_XZ || cellY != DEFAULT_CELL_Y) {
            tag.append("_cx").append(cellXZ).append("cy").append(cellY);
        }
        if (yScale != 1.0F) {
            tag.append("_ys").append(Math.max(1, Math.round(yScale * 1000.0F)));
        }
        if (!caves) {
            tag.append("_nc");
        }
        return tag.toString();
    }

    /** Player-facing description. */
    public String describe() {
        if (isIdentity() && caves) {
            return "vanilla";
        }
        StringBuilder text = new StringBuilder(String.format(Locale.ROOT,
                "relief=%.3f sharp=%.3f jagged=%.3f base=%.3f freq=%.3f",
                relief, sharpness, jaggedness, baseScale, baseFreq));
        if (cellXZ != DEFAULT_CELL_XZ || cellY != DEFAULT_CELL_Y) {
            text.append(String.format(Locale.ROOT, " cells=%dx%d", cellXZ, cellY));
        }
        if (yScale != 1.0F) {
            text.append(String.format(Locale.ROOT, " yScale=%.3f", yScale));
        }
        if (!caves) {
            text.append(" noVanillaCaves");
        }
        return text.toString();
    }

    private static void append(StringBuilder tag, String prefix, float value) {
        if (Math.abs(value - 1.0F) > 1.0e-6F) {
            tag.append(prefix).append(Math.max(0, Math.round(value * 1000.0F)));
        }
    }
}
