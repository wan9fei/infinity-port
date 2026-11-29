package net.jhjack.infinity.world.special.g14;

import net.jhjack.infinity.world.special.SpecialDimensionIds;
import org.jspecify.annotations.Nullable;

/**
 * The channel filter of 20w14inf's {@code G14} — {@code red} / {@code green} / {@code blue}.
 *
 * <h2>Original</h2>
 * Each colour dimension is a {@code NormalDimension} (the ordinary overworld) whose only twist is
 * client-side: {@code G14.create(selector)} builds the dimension with one {@code Vector3f} and
 * overrides every render hook that can tint the frame with that vector:
 *
 * <pre>
 * getExtraTint(state, pos)             -&gt; selector      // every block vertex colour
 * getEntityExtraTint(entity)           -&gt; selector      // every living-entity model colour
 * getBrightnessDependentFogColor(..)   -&gt; selector      // the fog colour itself
 * modifyLightmapColor(u, v, colour)    -&gt; colour * selector  // the 16x16 lightmap
 * getSunTint() / getMoonTint()         -&gt; selector      // sun and moon
 * </pre>
 *
 * <p>Selectors are pure channel masks ({@code (1,0,0)}, {@code (0,1,0)}, {@code (0,0,1)}), which has
 * one useful property the port relies on: multiplying by a selector is <b>idempotent</b>, so applying
 * the filter at several render stages (block quads, lightmap, fog) cannot darken the picture twice.
 *
 * <h2>This class</h2>
 * The arithmetic only: an id → selector lookup, an ARGB multiplier and the ARGB packing the 26.3
 * mixins use. No Minecraft client types are imported, so {@code G14ChannelFilterTest} runs in the
 * plain-JVM suite and the client hooks stay one-liners.
 */
public final class G14ChannelFilter {

    /** Every selector is an RGB triple. */
    public static final int CHANNELS = 3;

    /** {@code 0xFFFFFFFF}: the opaque "no selector" colour (multiplying by it is the identity). */
    public static final int NO_FILTER = 0xFFFFFFFF;

    private G14ChannelFilter() {}

    /** True for the three {@code G14} ids ({@code red} / {@code green} / {@code blue}). */
    public static boolean isG14(int id) {
        return SpecialDimensionIds.isSpecial(id) && G14Dimension.forId(id) != null;
    }

    /**
     * The channel mask of a dimension id.
     *
     * @return a fresh {@code [r, g, b]} triple, or {@code null} for every non-{@code G14} id
     */
    @Nullable
    public static float[] selector(int id) {
        G14Dimension dimension = G14Dimension.forId(id);
        return dimension == null ? null : dimension.tint();
    }

    /**
     * The selector as an opaque ARGB colour, for {@code QuadInstance#multiplyColor(int)}.
     *
     * @param selector an {@code [r, g, b]} triple, or {@code null}
     * @return {@code 0xFFFF0000}/{@code 0xFF00FF00}/{@code 0xFF0000FF} for the three channels,
     *         {@link #NO_FILTER} when there is no selector
     */
    public static int argb(@Nullable float[] selector) {
        if (selector == null || selector.length < CHANNELS) {
            return NO_FILTER;
        }
        return 0xFF000000
                | channelByte(selector[0]) << 16
                | channelByte(selector[1]) << 8
                | channelByte(selector[2]);
    }

    /**
     * Multiplies an ARGB colour by a selector, keeping its alpha.
     *
     * <p>Both sides are treated as a per-channel factor in {@code 0..255}; a selector channel of
     * {@code 0} drops the channel entirely and {@code 1} keeps it, which is exactly 20w14's
     * {@code Vector3f} multiplication.
     *
     * @param colour   the vanilla ARGB colour ({@code -1} means "unmodified")
     * @param selector an {@code [r, g, b]} triple, or {@code null} for "leave it alone"
     * @return the filtered colour
     */
    public static int apply(int colour, @Nullable float[] selector) {
        if (selector == null || selector.length < CHANNELS) {
            return colour;
        }
        int alpha = colour >>> 24 & 0xFF;
        int red = Math.round((colour >> 16 & 0xFF) * clampChannel(selector[0]));
        int green = Math.round((colour >> 8 & 0xFF) * clampChannel(selector[1]));
        int blue = Math.round((colour & 0xFF) * clampChannel(selector[2]));
        return alpha << 24
                | Math.min(255, red) << 16
                | Math.min(255, green) << 8
                | Math.min(255, blue);
    }

    /**
     * Multiplies one float RGB vector by a selector (the {@code modifyLightmapColor} /
     * {@code getSunTint} cases of the original).
     *
     * @return a fresh three-element array, or a copy of {@code rgb} when there is no selector
     */
    public static float[] multiply(float[] rgb, @Nullable float[] selector) {
        float[] out = {rgb.length > 0 ? rgb[0] : 1.0F, rgb.length > 1 ? rgb[1] : 1.0F,
                rgb.length > 2 ? rgb[2] : 1.0F};
        if (selector == null || selector.length < CHANNELS) {
            return out;
        }
        for (int i = 0; i < CHANNELS; i++) {
            out[i] = out[i] * clampChannel(selector[i]);
        }
        return out;
    }

    /**
     * The {@code G14} id whose selector keeps {@code channel} ({@code 0}=red, {@code 1}=green,
     * {@code 2}=blue), for diagnostics.
     *
     * @return the id, or {@code -1} when {@code channel} is not 0..2
     */
    public static int idForChannel(int channel) {
        return switch (channel) {
            case 0 -> SpecialDimensionIds.G14_RED;
            case 1 -> SpecialDimensionIds.G14_GREEN;
            case 2 -> SpecialDimensionIds.G14_BLUE;
            default -> -1;
        };
    }

    /** The channel a selector keeps ({@code 0..2}), or {@code -1} for a non-unit selector. */
    public static int channelOf(@Nullable float[] selector) {
        if (selector == null || selector.length < CHANNELS) {
            return -1;
        }
        for (int i = 0; i < CHANNELS; i++) {
            if (clampChannel(selector[i]) == 1.0F) {
                return i;
            }
        }
        return -1;
    }

    private static int channelByte(float channel) {
        return Math.max(0, Math.min(255, Math.round(clampChannel(channel) * 255.0F)));
    }

    private static float clampChannel(float channel) {
        if (!(channel >= 0.0F)) {
            return 0.0F;
        }
        return Math.min(channel, 1.0F);
    }

    @Override
    public String toString() {
        return "G14ChannelFilter[channels=" + CHANNELS + "]";
    }
}
