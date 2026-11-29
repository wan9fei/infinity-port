package net.jhjack.infinity.client;

import org.jspecify.annotations.Nullable;

/**
 * Face-index rules for the 20w14 {@code customShade} table.
 *
 * <p>The original stores {@code EnumMap<Direction, Float> customShade}, filled by iterating
 * {@code Direction.values()}. 26.3's {@code Direction} also declares its constants in exactly that
 * order and {@code Direction#get3DDataValue()} returns it:
 *
 * <pre>
 * DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5
 * </pre>
 *
 * <p>{@code DimensionSpec} generates {@code customShade} in the same order (its {@code SHADE_BASE}
 * is {@code {0.5, 1.0, 0.8, 0.8, 0.6, 0.6}}, i.e. 26.3's {@code CardinalLighting.DEFAULT}), so the
 * array can be indexed directly by the data value. This class makes that assumption explicit and
 * unit-tested instead of hiding a bare array index in the mixin.
 *
 * <p>No Minecraft types are imported, so {@code ShadeTableTest} runs in the plain-JVM suite.
 */
public final class ShadeTable {

    /** Number of faces in {@code customShade}. */
    public static final int FACE_COUNT = 6;

    /** Face indices, in {@code Direction.values()}/{@code get3DDataValue()} order. */
    public static final int DOWN = 0;
    /** @see #DOWN */
    public static final int UP = 1;
    /** @see #DOWN */
    public static final int NORTH = 2;
    /** @see #DOWN */
    public static final int SOUTH = 3;
    /** @see #DOWN */
    public static final int WEST = 4;
    /** @see #DOWN */
    public static final int EAST = 5;

    private ShadeTable() {}

    /**
     * Maps a 26.3 {@code Direction#get3DDataValue()} to the {@code customShade} index.
     *
     * @throws IllegalArgumentException when the value is not one of the six faces
     */
    public static int indexFor(int directionDataValue) {
        if (directionDataValue < 0 || directionDataValue >= FACE_COUNT) {
            throw new IllegalArgumentException("not a 3D direction data value: " + directionDataValue);
        }
        return directionDataValue;
    }

    /**
     * Snapshots the spec's {@code double[6]} into the immutable-by-convention {@code float[6]} the
     * render path uses, clamping every face to {@code 0..1} (the original does the same).
     *
     * @param customShade the spec table, or {@code null} when the dimension has no custom shade
     * @return a new 6-element array, or {@code null}
     * @throws IllegalArgumentException when a non-null table is not exactly 6 components
     */
    @Nullable
    public static float[] snapshot(@Nullable double[] customShade) {
        if (customShade == null) {
            return null;
        }
        if (customShade.length != FACE_COUNT) {
            throw new IllegalArgumentException(
                    "customShade must have " + FACE_COUNT + " faces, got " + customShade.length);
        }
        float[] out = new float[FACE_COUNT];
        for (int i = 0; i < FACE_COUNT; i++) {
            out[i] = clamp((float) customShade[i], 0.0f, 1.0f);
        }
        return out;
    }

    /**
     * The shade a face should use.
     *
     * @param shade          the cached table, or {@code null} for "no override"
     * @param directionDataValue the face, as {@code Direction#get3DDataValue()}
     * @param vanilla        the 26.3 value, returned when there is no override
     */
    public static float shade(@Nullable float[] shade, int directionDataValue, float vanilla) {
        if (shade == null) {
            return vanilla;
        }
        return shade[indexFor(directionDataValue)];
    }

    private static float clamp(float value, float min, float max) {
        if (!(value >= min)) {
            return min;
        }
        return Math.min(value, max);
    }
}
