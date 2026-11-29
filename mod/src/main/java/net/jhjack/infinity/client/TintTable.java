package net.jhjack.infinity.client;

import org.jspecify.annotations.Nullable;

/**
 * The 20w14 {@code getExtraTint} / {@code getEntityExtraTint} table rules, as pure Java.
 *
 * <p>The original stores {@code tintVariants} as a {@code Vector3f[]} of 2..7 random RGB values and
 * indexes it with the object's registry id:
 *
 * <pre>{@code
 * getExtraTint(BlockState state, BlockPos pos)
 *     -> tintVariants[Block.BLOCK_STATE_REGISTRY.getId(state) % tintVariants.length]
 * getEntityExtraTint(LivingEntity entity)
 *     -> tintVariants[Registry.ENTITY_TYPE.getId(entity.getType()) % tintVariants.length]
 * }</pre>
 *
 * <p>{@code DimensionSpec} flattens the table into {@code 3 * count} floats; this class owns the
 * modulo/index/ARGB conversion so the three block-tint hooks (vanilla {@code ModelBlockRenderer},
 * Fabric Indigo and Sodium) stay one-liners and the arithmetic - including the Sodium-specific
 * {@link #multiplyArgb(int, int)} - is unit-testable without Minecraft.
 *
 * <p>Fidelity note: the original ids come from 1.16's block-state / entity-type registries. 26.3's
 * ids are different, so the variant picked for a given block or entity is not necessarily the same
 * one 20w14 would have picked; the distribution and determinism are identical, the exact assignment
 * is not. Reproducing that would require a 1.16 registry dump, which the project does not carry.
 *
 * <p>No Minecraft types are imported, so {@code TintTableTest} runs in the plain-JVM suite.
 */
public final class TintTable {

    /** Every variant is an RGB triple. */
    public static final int CHANNELS = 3;

    /** {@code ARGB} value for "no tint"; multiplying by it is the identity. */
    public static final int NO_TINT = -1;

    private TintTable() {}

    /**
     * Number of RGB variants in a flattened table.
     *
     * @param variants the flattened table, or {@code null}
     * @return {@code length / 3}, or {@code 0} when absent/too short
     */
    public static int variantCount(@Nullable float[] variants) {
        if (variants == null || variants.length < CHANNELS) {
            return 0;
        }
        return variants.length / CHANNELS;
    }

    /**
     * {@code registryId % variantCount}, with Java's negative-modulo pitfall removed.
     *
     * @return the variant index in {@code 0 .. count-1}, or {@code -1} when there are no variants
     */
    public static int variantIndex(int registryId, int variantCount) {
        if (variantCount <= 0) {
            return -1;
        }
        return Math.floorMod(registryId, variantCount);
    }

    /**
     * The tint colour for a registry id, as an opaque ARGB int.
     *
     * @param variants   the flattened {@code tintVariants}, or {@code null}
     * @param registryId the block-state / entity-type registry id (any int)
     * @return an opaque ARGB tint, or {@link #NO_TINT} when the dimension has no variants
     */
    public static int argb(@Nullable float[] variants, int registryId) {
        int index = variantIndex(registryId, variantCount(variants));
        if (index < 0) {
            return NO_TINT;
        }
        int base = index * CHANNELS;
        return 0xFF000000
                | channelByte(variants[base]) << 16
                | channelByte(variants[base + 1]) << 8
                | channelByte(variants[base + 2]);
    }

    /**
     * Multiplies a vanilla ARGB colour (or {@code -1}) by the extra tint, i.e. exactly
     * {@code ARGB.multiply} for the cases the render path produces.
     *
     * @return the tinted colour, or the input untouched when the dimension has no variants
     */
    public static int apply(int vanillaArgb, @Nullable float[] variants, int registryId) {
        int tint = argb(variants, registryId);
        return tint == NO_TINT ? vanillaArgb : multiply(vanillaArgb, tint);
    }

    /**
     * Multiplies an ARGB colour's RGB channels by another ARGB colour's RGB channels, keeping the
     * first colour's alpha.
     *
     * <p>This is the Sodium counterpart of {@link #apply(int, float[], int)}: Sodium's
     * {@code MutableQuadViewImpl#baseColor(int)} is the quad's sprite colour (usually opaque white,
     * but translucent for cutout overlays and coloured for some block models), and
     * {@code BlockRenderer#bufferQuad} writes it into the vertex colour as-is. 20w14's
     * {@code f4/f5/f6 *= getExtraTint(...)} only ever scaled colour, never opacity, so alpha is
     * copied from {@code argb} rather than multiplied: multiplying two alphas
     * ({@code ColorMixer.mulComponentWise}) would make a translucent quad more transparent than it
     * was before the tint ran. The tint is opaque anyway, so for the common
     * {@code 0xFF......} case this is exactly a channel-wise {@code × tint / 255}.
     *
     * <p>Channels are masked to {@code 0..255}, so the result cannot overflow and stays in gamut;
     * rounding is truncation ({@code 255 × c / 255 == c}), identical to
     * {@code ARGB.multiply} and to {@link #multiply(int, int)}. The {@link #NO_TINT} shortcut keeps
     * the "dimension without a tint table" path to one comparison.
     *
     * <p>Pure arithmetic, no Minecraft types (see {@link #multiply(int, int)}), so
     * {@code TintTableTest} covers it on a plain JVM.
     *
     * @param argb the base vertex/sprite colour (ARGB, alpha preserved)
     * @param tint the extra tint from {@link #argb(float[], int)} (ARGB, usually opaque)
     * @return {@code argb} with its RGB scaled by {@code tint}; unchanged when {@code tint} is
     *         {@link #NO_TINT}
     */
    public static int multiplyArgb(int argb, int tint) {
        if (tint == NO_TINT) {
            return argb;
        }
        int alpha = alpha(argb);
        int red = red(argb) * red(tint) / 255;
        int green = green(argb) * green(tint) / 255;
        int blue = blue(argb) * blue(tint) / 255;
        return alpha << 24 | red << 16 | green << 8 | blue;
    }

    /**
     * Snapshots {@code DimensionSpec#tintVariants()} (flattened {@code double}s) into the
     * {@code float} table the render path uses, clamping every channel to {@code 0..1}.
     *
     * @return a new array, or {@code null} when the dimension has no extra tint
     */
    @Nullable
    public static float[] snapshot(@Nullable double[] variants) {
        if (variants == null) {
            return null;
        }
        float[] out = new float[variants.length];
        for (int i = 0; i < variants.length; i++) {
            out[i] = clamp((float) variants[i], 0.0f, 1.0f);
        }
        return out;
    }

    /** {@code ARGB.multiply(lhs, rhs)} for opaque-ish colours, including the {@code -1} fast path. */
    static int multiply(int lhs, int rhs) {
        if (lhs == NO_TINT) {
            return rhs;
        }
        if (rhs == NO_TINT) {
            return lhs;
        }
        int alpha = alpha(lhs) * alpha(rhs) / 255;
        int red = red(lhs) * red(rhs) / 255;
        int green = green(lhs) * green(rhs) / 255;
        int blue = blue(lhs) * blue(rhs) / 255;
        return alpha << 24 | red << 16 | green << 8 | blue;
    }

    private static int channelByte(float channel) {
        int rounded = Math.round(clamp(channel, 0.0f, 1.0f) * 255.0f);
        return Math.max(0, Math.min(255, rounded));
    }

    private static int alpha(int argb) {
        return argb >>> 24 & 0xFF;
    }

    private static int red(int argb) {
        return argb >> 16 & 0xFF;
    }

    private static int green(int argb) {
        return argb >> 8 & 0xFF;
    }

    private static int blue(int argb) {
        return argb & 0xFF;
    }

    private static float clamp(float value, float min, float max) {
        if (!(value >= min)) {
            return min;
        }
        return Math.min(value, max);
    }
}
