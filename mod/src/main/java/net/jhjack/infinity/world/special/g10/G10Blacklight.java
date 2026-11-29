package net.jhjack.infinity.world.special.g10;

/**
 * The inverted-lightmap rule of 20w14inf's {@code G10} — {@code /warp blacklight}
 * (id {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G10}), as pure Java.
 *
 * <h2>Original (1.16, deobfuscated {@code G10})</h2>
 * <pre>
 * public void modifyLightmapColor(int blockLight, int skyLight, Vector3f color) {
 *     color.set(1.0F - color.x(), 1.0F - color.y(), 1.0F - color.z());
 * }
 * </pre>
 *
 * <p>{@code modifyLightmapColor} runs after the lightmap has been built for a texel, so the original
 * literally inverts the <b>finished</b> colour: full daylight becomes black, a dark cave becomes
 * white, and a torch — which brightens its texels — makes them darker instead. Because only the
 * final colour is inverted and the sky factor is still read from the world clock, the sky brightness
 * keeps following the day cycle (the sky itself is drawn by the sky renderer, not the lightmap).
 *
 * <p>26.3 builds the 16x16 lightmap in {@code core/lightmap.fsh} on the GPU; the batch-C mixin
 * rebuilds that texture in Java ({@code LightmapColors}, the existing shader port) and then inverts
 * every channel with {@link #invertArgb(int)} — the exact equivalent of the original hook. The
 * inversion is applied to RGB only; alpha stays opaque.
 *
 * <p>No Minecraft types are imported, so {@code G10BlacklightTest} can verify the formula.
 */
public final class G10Blacklight {

    /** The value the original feeds into {@code Vector3f.set}: {@code 1.0F}. */
    public static final float INVERT_BASE = 1.0F;

    private G10Blacklight() {}

    /**
     * {@code 1.0F - color}: one inverted lightmap channel, clamped to {@code 0..1}.
     *
     * <p>The clamp only matters for inputs outside {@code 0..1} (the shader already clamps, but the
     * pure function is total).
     */
    public static float invertChannel(float color) {
        return clamp01(INVERT_BASE - color);
    }

    /** {@code color.set(1 - x, 1 - y, 1 - z)} for an RGB triple. */
    public static float[] invertRgb(float[] color) {
        return new float[] {
                invertChannel(color[0]), invertChannel(color[1]), invertChannel(color[2])};
    }

    /**
     * Inverts the RGB channels of an opaque ARGB lightmap texel, preserving the alpha byte.
     *
     * @param argb the finished lightmap texel ({@code 0xAARRGGBB})
     * @return the inverted texel
     */
    public static int invertArgb(int argb) {
        int alpha = argb >>> 24 & 0xFF;
        int red = 255 - (argb >> 16 & 0xFF);
        int green = 255 - (argb >> 8 & 0xFF);
        int blue = 255 - (argb & 0xFF);
        return alpha << 24 | red << 16 | green << 8 | blue;
    }

    /** {@link #invertArgb(int)} for a whole 16x16 lightmap, in place. */
    public static void invertArgbInPlace(int[] argb) {
        for (int i = 0; i < argb.length; i++) {
            argb[i] = invertArgb(argb[i]);
        }
    }

    /** {@code "blacklight"}: the dimension's canonical name, for the report/logs. */
    public static String describe() {
        return "blacklight (lightmap inverted: 1 - c)";
    }

    private static float clamp01(float value) {
        if (!(value >= 0.0F)) {
            return 0.0F;
        }
        return Math.min(value, 1.0F);
    }
}
