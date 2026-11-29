package net.jhjack.infinity.worldgen.random;

/**
 * The fully parameterised geometry of a 「直线 / 平面」(line / plane) random dimension (M39).
 *
 * <h2>Why a record instead of the old constants</h2>
 *
 * <p>Until M39 every geometric constant of {@link LinePlaneGeometry} was a {@code static final}; the
 * M39 user request needs them adjustable (denser planes, no horizontal floor family, no horizontal
 * lines). A record keeps {@link LinePlaneGeometry} a <b>pure function</b>:
 *
 * <pre>
 * families(dimensionId, params)   and   writeChunk(dimensionId, chunkX, chunkZ, params, ...)
 * </pre>
 *
 * <p>so the unit test can pin both the pre-M39 geometry ({@link #legacy()}) and the M39 defaults
 * ({@link #m39Defaults()}) without touching the config file, and a running server reads the live
 * values through {@link LinePlaneTuning#params()} exactly once per call site.
 *
 * <h2>Two of this record's fields are the user's explicit request</h2>
 *
 * <ul>
 *   <li>{@link #horizontalPlanes()} - when {@code false} (the M39 default) <b>no plane family has the
 *       normal {@code (0, +1, 0)} / {@code (0, -1, 0)}</b>, i.e. no infinite horizontal floor/ceiling
 *       sheet ever generates. The old family 0 (the horizontal floor family) only exists when this is
 *       {@code true}; the {@link #floorSpacingMin()}..{@link #floorSpacingMax()} band is then used
 *       for it and for nothing else.</li>
 *   <li>{@link #horizontalLines()} / {@link #lineMinDy()} - when {@code horizontalLines} is
 *       {@code false} (the M39 default) a line family whose direction has {@code |dy| < lineMinDy}
 *       (default 0.05) is deterministically re-derived into a non-horizontal direction, so no
 *       line runs parallel to the ground plane forever.</li>
 * </ul>
 *
 * <h2>Normalisation</h2>
 *
 * <p>The canonical constructor clamps every field into its legal band ({@code min <= max},
 * non-negative spaces, positive thickness, {@code minPlaneNy >= }{@value #MIN_PLANE_NY_FLOOR}
 * because the plane writer divides by {@code ny}), so a malformed config value (already clamped by
 * {@code TuningSupport} too) can never produce a degenerate geometry (a zero-width slab, an
 * {@code Infinity} y window or a division by zero).
 */
public record LinePlaneParams(
        /* family counts */
        int familiesMin,
        int familiesMax,
        int planeFamiliesMin,
        int planeFamiliesMax,
        /* the two "no infinite sheet/line" switches */
        boolean horizontalPlanes,
        boolean horizontalLines,
        double lineMinDy,
        /* spacings */
        int floorSpacingMin,
        int floorSpacingMax,
        int planeSpacingMin,
        int planeSpacingMax,
        int lineSpacingMin,
        int lineSpacingMax,
        /* thickness / radius */
        int planeThicknessMin,
        int planeThicknessMax,
        double minPlaneNy,
        double lineRadiusMinFactor,
        double lineRadiusMaxFactor,
        double lineRadiusSmall,
        double lineRadiusLarge,
        double lineRadiusLargeChance,
        /* budget */
        int blocksPerChunk) {

    /** Legal floor of {@link #minPlaneNy}: below this a plane is a wall and the y-window explodes. */
    public static final double MIN_PLANE_NY_FLOOR = 0.05D;

    /** Legal floor of {@link #lineMinDy} when horizontal lines are off. */
    public static final double MIN_LINE_DY_FLOOR = 0.01D;

    /** Largest legal family count (a typo cannot ask for a million families). */
    public static final int MAX_LEGAL_FAMILIES = 64;

    /** Largest legal spacing (the per-chunk enumeration guards stop above this band anyway). */
    public static final int MAX_LEGAL_SPACING = 4096;

    /** Largest legal plane thickness; a thicker slab is simply a solid plateau. */
    public static final int MAX_LEGAL_PLANE_THICKNESS = 16;

    /** Largest legal per-chunk budget (the writer allocates a primitive set of this size). */
    public static final int MAX_LEGAL_BLOCKS_PER_CHUNK = 16384;

    public LinePlaneParams {
        familiesMin = Math.max(1, Math.min(MAX_LEGAL_FAMILIES, familiesMin));
        familiesMax = Math.max(familiesMin, Math.min(MAX_LEGAL_FAMILIES, familiesMax));
        planeFamiliesMin = Math.max(0, Math.min(familiesMax, planeFamiliesMin));
        planeFamiliesMax = Math.max(planeFamiliesMin, Math.min(familiesMax, planeFamiliesMax));
        if (Double.isNaN(lineMinDy) || lineMinDy < 0.0D) {
            lineMinDy = 0.0D;
        }
        lineMinDy = Math.min(0.999D, lineMinDy);
        if (!horizontalLines) {
            lineMinDy = Math.max(MIN_LINE_DY_FLOOR, lineMinDy);
        }
        floorSpacingMin = clampSpacing(floorSpacingMin);
        floorSpacingMax = Math.max(floorSpacingMin, clampSpacing(floorSpacingMax));
        planeSpacingMin = clampSpacing(planeSpacingMin);
        planeSpacingMax = Math.max(planeSpacingMin, clampSpacing(planeSpacingMax));
        lineSpacingMin = clampSpacing(lineSpacingMin);
        lineSpacingMax = Math.max(lineSpacingMin, clampSpacing(lineSpacingMax));
        planeThicknessMin = Math.max(1, Math.min(MAX_LEGAL_PLANE_THICKNESS, planeThicknessMin));
        planeThicknessMax = Math.max(planeThicknessMin,
                Math.min(MAX_LEGAL_PLANE_THICKNESS, planeThicknessMax));
        if (Double.isNaN(minPlaneNy)) {
            minPlaneNy = MIN_PLANE_NY_FLOOR;
        }
        minPlaneNy = Math.max(MIN_PLANE_NY_FLOOR, Math.min(0.999D, minPlaneNy));
        if (Double.isNaN(lineRadiusMinFactor) || lineRadiusMinFactor <= 0.0D) {
            lineRadiusMinFactor = 0.1D;
        }
        lineRadiusMinFactor = Math.min(4.0D, lineRadiusMinFactor);
        if (Double.isNaN(lineRadiusMaxFactor)) {
            lineRadiusMaxFactor = 1.0D;
        }
        lineRadiusMaxFactor = Math.max(lineRadiusMinFactor, Math.min(4.0D, lineRadiusMaxFactor));
        lineRadiusSmall = clampRadius(lineRadiusSmall, 1.0D);
        lineRadiusLarge = Math.max(lineRadiusSmall, clampRadius(lineRadiusLarge, 1.75D));
        if (Double.isNaN(lineRadiusLargeChance)) {
            lineRadiusLargeChance = 0.25D;
        }
        lineRadiusLargeChance = Math.max(0.0D, Math.min(1.0D, lineRadiusLargeChance));
        blocksPerChunk = Math.max(1, Math.min(MAX_LEGAL_BLOCKS_PER_CHUNK, blocksPerChunk));
    }

    private static int clampSpacing(int value) {
        return Math.max(4, Math.min(MAX_LEGAL_SPACING, value));
    }

    private static double clampRadius(double value, double fallback) {
        if (Double.isNaN(value) || value <= 0.0D) {
            return fallback;
        }
        return Math.min(32.0D, value);
    }

    /**
     * The <b>pre-M39</b> geometry, bit for bit: the horizontal floor family is on (family 0), the
     * line directions are a uniform sphere (horizontal lines allowed), planes are 2-4 families spaced
     * 192-384 and the budget is 4096.
     *
     * <p>Kept as a named constant so the density comparison in the M39 report and the
     * "the new defaults really are denser" unit test use one authoritative copy of the old values.
     */
    public static LinePlaneParams legacy() {
        return new LinePlaneParams(
                LinePlaneGeometry.MIN_FAMILIES, LinePlaneGeometry.MAX_FAMILIES,
                LinePlaneGeometry.LEGACY_MIN_PLANE_FAMILIES,
                LinePlaneGeometry.LEGACY_MAX_PLANE_FAMILIES,
                true, true, 0.0D,
                LinePlaneGeometry.FLOOR_SPACING_MIN, LinePlaneGeometry.FLOOR_SPACING_MAX,
                LinePlaneGeometry.PLANE_SPACING_MIN, LinePlaneGeometry.PLANE_SPACING_MAX,
                LinePlaneGeometry.LINE_SPACING_MIN, LinePlaneGeometry.LINE_SPACING_MAX,
                1, 2,
                LinePlaneGeometry.MIN_PLANE_NY,
                LinePlaneGeometry.LINE_RADIUS_MIN_FACTOR, 1.0D,
                LinePlaneGeometry.LINE_RADIUS_SMALL, LinePlaneGeometry.LINE_RADIUS_LARGE, 0.25D,
                LinePlaneGeometry.MAX_BLOCKS_PER_CHUNK);
    }

    /**
     * The <b>M39 defaults</b>: no horizontal plane family, no horizontal line, 3-5 tilted plane
     * families spaced 112-224 blocks, 1-block plane thickness, budget 4096.
     *
     * <p>Numbers measured over 24 line/plane ids x 16 chunks each (see
     * {@code docs/research/91-lineplane-fixes.md}): the pre-M39 geometry averages 2463 blocks/chunk
     * with 5.0 plane layers per column; these defaults produce 2993 blocks/chunk (+21.5 %) and 10.0
     * plane layers per column (+99 %) at the same 4096 budget. The 1-block thickness is what makes
     * that possible: with the doubled plane family count a 1-2 block thickness would truncate far
     * more chunks, while 1-block planes keep the geometry crisp and the budget safe.
     *
     * <p>This is the same object the live {@link LinePlaneTuning} resolves when no key is configured;
     * it is a method rather than the canonical constructor so the config layer stays the only place
     * that decides the effective defaults.
     */
    public static LinePlaneParams m39Defaults() {
        return new LinePlaneParams(
                8, 24,
                3, 5,
                false, false, 0.05D,
                128, 256,
                112, 224,
                48, 128,
                1, 1,
                0.40D,
                0.55D, 1.0D,
                1.0D, 1.75D, 0.25D,
                4096);
    }

    /** {@code true} when a horizontal plane family ({@code normal = (0,1,0)}) may generate. */
    public boolean hasHorizontalPlanes() {
        return this.horizontalPlanes && this.planeFamiliesMin > 0;
    }

    /** {@code true} when a line family may have a horizontal direction ({@code |dy| < lineMinDy}). */
    public boolean hasHorizontalLines() {
        return this.horizontalLines;
    }

    /** A compact one-line summary, for {@code /infinity info} and the report. */
    public String describe() {
        return "families=" + this.familiesMin + ".." + this.familiesMax
                + " planes=" + this.planeFamiliesMin + ".." + this.planeFamiliesMax
                + " horizontalPlanes=" + this.horizontalPlanes
                + " horizontalLines=" + this.horizontalLines
                + " minLineDy=" + this.lineMinDy
                + " floorSpacing=" + this.floorSpacingMin + ".." + this.floorSpacingMax
                + " planeSpacing=" + this.planeSpacingMin + ".." + this.planeSpacingMax
                + " lineSpacing=" + this.lineSpacingMin + ".." + this.lineSpacingMax
                + " thickness=" + this.planeThicknessMin + ".." + this.planeThicknessMax
                + " minPlaneNy=" + this.minPlaneNy
                + " blocksPerChunk=" + this.blocksPerChunk;
    }
}
