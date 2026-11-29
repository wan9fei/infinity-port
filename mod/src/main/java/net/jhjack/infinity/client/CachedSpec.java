package net.jhjack.infinity.client;

import net.jhjack.infinity.core.DimensionSpec;
import org.jspecify.annotations.Nullable;

/**
 * The client-side slice of a {@link DimensionSpec} that the render hooks need (M5a + M5b).
 *
 * <p>Kept as a separate, Minecraft-free record for two reasons:
 *
 * <ul>
 *   <li>the render hooks must not compute {@code DimensionSpec.from(id)} per frame (it allocates a
 *       list and runs the 23-step RNG sequence), so the values are snapshotted here once per
 *       dimension change;</li>
 *   <li>it is directly unit-testable against the golden vectors.</li>
 * </ul>
 *
 * <p>Scalars are transported as {@code float}s because that is what the 26.3 render code consumes
 * ({@code Vector3f}/{@code Vector4f} components, {@code byFace} returns {@code float}); the raw
 * spec values are {@code double}s in {@code 0..1}. The array fields are snapshots, never the
 * spec's arrays: nothing on the render path can mutate the spec.
 *
 * @param id           the dimension id this snapshot was derived from
 * @param sunSize      {@code DimensionSpec#sunSize()} - the scale 26.3 should use instead of 30
 * @param moonSize     {@code DimensionSpec#moonSize()} - the scale 26.3 should use instead of 20
 * @param sunRed       sun tint red channel ({@code 1} = vanilla white)
 * @param sunGreen     sun tint green channel
 * @param sunBlue      sun tint blue channel
 * @param moonRed      moon tint red channel
 * @param moonGreen    moon tint green channel
 * @param moonBlue     moon tint blue channel
 * @param fogA         M5b fog A vector (3 components, brightness multiplier of the fog formula)
 * @param fogB         M5b fog B vector (3 components, constant term of the fog formula)
 * @param foggy        M5b {@code isFoggyAt}: the short fog distances written by M1
 * @param customShade  M5b per-face shade (6 components, DOWN..EAST), or {@code null} for vanilla
 * @param lightmapNoise M5b {@code modifyLightmapColor}: add 16x16 RGB noise to the lightmap
 * @param tintVariants M5c {@code getExtraTint}/{@code getEntityExtraTint}: flattened RGB variants
 *                     ({@code 3 * count} floats, index = {@code registryId % count}), or
 *                     {@code null} for the two thirds of dimensions without extra tint
 */
public record CachedSpec(
        int id,
        float sunSize,
        float moonSize,
        float sunRed,
        float sunGreen,
        float sunBlue,
        float moonRed,
        float moonGreen,
        float moonBlue,
        float[] fogA,
        float[] fogB,
        boolean foggy,
        @Nullable float[] customShade,
        boolean lightmapNoise,
        @Nullable float[] tintVariants) {

    /** Number of channels/faces every array in this record carries. */
    public static final int FOG_CHANNELS = FogFormula.CHANNELS;

    /** Snapshot of a fully derived spec. */
    public static CachedSpec from(DimensionSpec spec) {
        double[] sun = spec.sunTint();
        double[] moon = spec.moonTint();
        double[] fogA = spec.fogA();
        double[] fogB = spec.fogB();
        return new CachedSpec(
                spec.id(),
                spec.sunSize(),
                spec.moonSize(),
                (float) sun[0],
                (float) sun[1],
                (float) sun[2],
                (float) moon[0],
                (float) moon[1],
                (float) moon[2],
                new float[] {(float) fogA[0], (float) fogA[1], (float) fogA[2]},
                new float[] {(float) fogB[0], (float) fogB[1], (float) fogB[2]},
                spec.foggy(),
                ShadeTable.snapshot(spec.customShade()),
                spec.lightmapNoise(),
                TintTable.snapshot(spec.tintVariants()));
    }

    /** Re-derives the spec from the id (pure computation, same result on client and server). */
    public static CachedSpec forId(int id) {
        return from(DimensionSpec.from(id));
    }

    /** True when the dimension has a per-face shade table to apply. */
    public boolean hasCustomShade() {
        return customShade != null;
    }

    /** True when the dimension has extra-tint variants to apply. */
    public boolean hasTintVariants() {
        return tintVariants != null;
    }

    /** Number of RGB variants in {@link #tintVariants()}; {@code 0} when absent. */
    public int tintVariantCount() {
        return TintTable.variantCount(tintVariants);
    }
}
