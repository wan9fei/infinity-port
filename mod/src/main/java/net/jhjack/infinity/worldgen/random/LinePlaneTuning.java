package net.jhjack.infinity.worldgen.random;

import net.jhjack.infinity.config.TuningSupport;

/**
 * The M39 tuning keys of the 「直线 / 平面」(line / plane) dimension, and the translation of those
 * keys into a {@link LinePlaneParams}.
 *
 * <h2>Why this class exists next to {@code PlanTuning}</h2>
 *
 * <p>The M39 task split the line/plane work in two: the plan layer ({@code PlanTuning} /
 * {@code ResolvedPlan} / {@code RandomWorldPlan}, owned by the plan dev) decides <b>whether</b> a
 * dimension is a line/plane one and carries the two plan-level switches
 * ({@code linePlane.decoration}, {@code linePlane.biomeMaterials}); everything the geometry and the
 * single feature need at generation time ({@code linePlane.families.*}, spacing, thickness, the
 * "no horizontal plane/line" switches, the material-pool mode, the per-chunk budget) is defined
 * <b>here</b> and consumed through this class' getters only.
 *
 * <p>Both classes may {@code define} the same key ({@code TuningSupport.define} is idempotent and
 * keeps the first definition's comment); the value is always resolved by {@code TuningSupport}, so
 * the two views can never disagree. The plan-layer keys this class also defines
 * ({@code linePlane.biomeMaterials}) are read only for {@link #biomeMaterials()}, because
 * {@code LinePlaneFeature} needs the same boolean the plan recorded.
 *
 * <h2>Memoisation</h2>
 *
 * <p>Every getter goes through {@code TuningSupport}, which caches the first resolution for the
 * JVM's lifetime — {@code LinePlaneGeometry} runs on the chunk-generation hot path, so a raw
 * file read per key per chunk is exactly the M38 accident (5.5 s/chunk) this port must not repeat.
 * {@link #params()} is called once per chunk (not once per block) and is itself cheap (a dozen
 * cache hits).
 *
 * <h2>The two user-requested defaults</h2>
 *
 * <ul>
 *   <li>{@code linePlane.horizontalPlanes=false}: no family of horizontal planes
 *       ({@code normal = (0, ±1, 0)}) is generated, so the infinite floor/ceiling sheet is gone;</li>
 *   <li>{@code linePlane.horizontalLines=false} with {@code linePlane.lineMinDy=0.05}: no line family
 *       may run parallel to the ground plane.</li>
 * </ul>
 *
 * <p>Both are <b>defaults</b>, not hard rules: a user can set either flag to {@code true} (and the
 * floor spacing band is kept for exactly that case), and {@code LinePlaneParams} re-derives the
 * geometry deterministically from the resulting values.
 */
public final class LinePlaneTuning {

    // ---------------------------------------------------------------------------------------
    // Keys: the "no infinite sheet / line" switches (M39 user request)
    // ---------------------------------------------------------------------------------------

    /** {@code false} (default) = no plane family with the normal {@code (0, ±1, 0)}. */
    public static final String HORIZONTAL_PLANES = "linePlane.horizontalPlanes";

    /** {@code false} (default) = no line family with {@code |dy| < lineMinDy}. */
    public static final String HORIZONTAL_LINES = "linePlane.horizontalLines";

    /** Minimum {@code |dy|} of a line direction when {@link #HORIZONTAL_LINES} is off. */
    public static final String LINE_MIN_DY = "linePlane.lineMinDy";

    // ---------------------------------------------------------------------------------------
    // Keys: family counts and spacings
    // ---------------------------------------------------------------------------------------

    public static final String FAMILIES_MIN = "linePlane.families.min";
    public static final String FAMILIES_MAX = "linePlane.families.max";
    public static final String PLANE_FAMILIES_MIN = "linePlane.planeFamilies.min";
    public static final String PLANE_FAMILIES_MAX = "linePlane.planeFamilies.max";
    public static final String FLOOR_SPACING_MIN = "linePlane.floorSpacing.min";
    public static final String FLOOR_SPACING_MAX = "linePlane.floorSpacing.max";
    public static final String PLANE_SPACING_MIN = "linePlane.planeSpacing.min";
    public static final String PLANE_SPACING_MAX = "linePlane.planeSpacing.max";
    public static final String LINE_SPACING_MIN = "linePlane.lineSpacing.min";
    public static final String LINE_SPACING_MAX = "linePlane.lineSpacing.max";
    public static final String PLANE_THICKNESS_MIN = "linePlane.planeThickness.min";
    public static final String PLANE_THICKNESS_MAX = "linePlane.planeThickness.max";
    public static final String MIN_PLANE_NY = "linePlane.minPlaneNy";
    public static final String LINE_RADIUS_MIN_FACTOR = "linePlane.lineRadius.minFactor";
    public static final String LINE_RADIUS_MAX_FACTOR = "linePlane.lineRadius.maxFactor";
    public static final String LINE_RADIUS_SMALL = "linePlane.lineRadius.small";
    public static final String LINE_RADIUS_LARGE = "linePlane.lineRadius.large";
    public static final String LINE_RADIUS_LARGE_CHANCE = "linePlane.lineRadius.largeChance";
    public static final String BLOCKS_PER_CHUNK = "linePlane.blocksPerChunk";

    // ---------------------------------------------------------------------------------------
    // Keys: material pool (M39 user request: several blocks per line/plane/region)
    // ---------------------------------------------------------------------------------------

    /** {@code perFamily} (default) | {@code perRegion} | {@code single}. */
    public static final String MATERIAL_MODE = "linePlane.materialMode";

    /** {@code ground} (default) | {@code safe} | {@code dyed}. */
    public static final String MATERIAL_POOL = "linePlane.materialPool";

    public static final String PALETTE_SIZE_MIN = "linePlane.paletteSize.min";
    public static final String PALETTE_SIZE_MAX = "linePlane.paletteSize.max";

    /** Probability (0..1) that a family/region draws its colour from a dyed group. */
    public static final String DYED_CHANCE = "linePlane.dyedChance";

    /** Per-biome colour variation of the geometry material (plan layer switch, consumed here). */
    public static final String BIOME_MATERIALS = "linePlane.biomeMaterials";

    /** Deterministic 3×3 arrival pad in chunk (0,0) (see {@code LinePlaneFeature}). */
    public static final String ARRIVAL_PAD = "linePlane.arrivalPad";

    /** Valid material mode ids. */
    public static final String MODE_PER_FAMILY = "perFamily";
    public static final String MODE_PER_REGION = "perRegion";
    public static final String MODE_SINGLE = "single";
    /** Valid material pool ids. */
    public static final String POOL_GROUND = "ground";
    public static final String POOL_SAFE = "safe";
    public static final String POOL_DYED = "dyed";

    static {
        TuningSupport.define(HORIZONTAL_PLANES, "false",
                "M39 user request: generating horizontal planes (normal (0,+/-1,0) = an infinite"
                        + " floor/ceiling sheet) is off by default. true restores the M37 floor family"
                        + " (floorSpacing band below); visited dimensions keep their persisted plan.");
        TuningSupport.define(HORIZONTAL_LINES, "false",
                "M39 user request: generating horizontal lines (direction |dy| < lineMinDy = an"
                        + " infinite line parallel to the ground plane) is off by default."
                        + " true restores the M37 uniform-sphere line directions.");
        TuningSupport.define(LINE_MIN_DY, "0.05",
                "minimum |dy| of a line direction when horizontalLines=false (default 0.05);"
                        + " a family whose uniform-sphere draw is flatter than this is re-derived"
                        + " deterministically into a steeper direction.");
        TuningSupport.define(FAMILIES_MIN, "8",
                "minimum number of line/plane families of one dimension (default 8).");
        TuningSupport.define(FAMILIES_MAX, "24",
                "maximum number of line/plane families of one dimension (default 24).");
        TuningSupport.define(PLANE_FAMILIES_MIN, "3",
                "M39 DEFAULT CHANGE: minimum number of plane families (default 3, was 2; raising"
                        + " the plane count is the user's 'increase the plane density' request).");
        TuningSupport.define(PLANE_FAMILIES_MAX, "5",
                "M39 DEFAULT CHANGE: maximum number of plane families (default 5, was 4).");
        TuningSupport.define(FLOOR_SPACING_MIN, "128",
                "M39 DEFAULT CHANGE: minimum spacing of the horizontal floor family; only used when"
                        + " linePlane.horizontalPlanes=true (default 128 = the M37 value).");
        TuningSupport.define(FLOOR_SPACING_MAX, "256",
                "M39 DEFAULT CHANGE: maximum spacing of the horizontal floor family; only used when"
                        + " linePlane.horizontalPlanes=true (default 256 = the M37 value).");
        TuningSupport.define(PLANE_SPACING_MIN, "112",
                "M39 DEFAULT CHANGE: minimum spacing of a tilted plane family (default 112, was 192;"
                        + " shortening the spacing is the user's 'increase the plane density' request).");
        TuningSupport.define(PLANE_SPACING_MAX, "224",
                "M39 DEFAULT CHANGE: maximum spacing of a tilted plane family (default 224, was 384).");
        TuningSupport.define(LINE_SPACING_MIN, "48",
                "minimum lattice spacing of a line family (default 48 = the M37 value).");
        TuningSupport.define(LINE_SPACING_MAX, "128",
                "maximum lattice spacing of a line family (default 128 = the M37 value).");
        TuningSupport.define(PLANE_THICKNESS_MIN, "1",
                "minimum block thickness of one plane (default 1 = the M37 minimum).");
        TuningSupport.define(PLANE_THICKNESS_MAX, "1",
                "M39 DEFAULT CHANGE: maximum block thickness of one plane (default 1, was 2). With"
                        + " roughly twice as many plane families, a 1-2 block thickness would truncate"
                        + " many chunks at the 4096 budget; 1-block planes double the plane surface"
                        + " count at a safe write volume. Set it back to 2 for the pre-M39 thickness.");
        TuningSupport.define(MIN_PLANE_NY, "400",
                "minimum |normal.y| of a tilted plane in 1/1000 (default 400 = 0.40 = the M37 value);"
                        + " 0 would be a vertical wall, so the supported band is 50..999 and the M39"
                        + " 'no horizontal plane' rule is independent of this value.");
        TuningSupport.define(LINE_RADIUS_MIN_FACTOR, "0.55",
                "per-line radius factor minimum (default 0.55 = the M37 'thickness varies' band).");
        TuningSupport.define(LINE_RADIUS_MAX_FACTOR, "1.0",
                "per-line radius factor maximum (default 1.0 = the M37 value).");
        TuningSupport.define(LINE_RADIUS_SMALL, "1.0",
                "base radius of the common line families (default 1.0).");
        TuningSupport.define(LINE_RADIUS_LARGE, "1.75",
                "base radius of the thick line families (default 1.75).");
        TuningSupport.define(LINE_RADIUS_LARGE_CHANCE, "0.25",
                "fraction of the line families that use the large base radius (default 0.25).");
        TuningSupport.define(BLOCKS_PER_CHUNK, "4096",
                "hard cap of block writes of one chunk (default 4096 = the M37 value); the geometry"
                        + " truncates deterministically at this budget instead of ever writing more.");
        TuningSupport.define(MATERIAL_MODE, MODE_PER_FAMILY,
                "perFamily (default) = every plane/line family owns 1-2 colours and every individual"
                        + " plane/line picks one of them (the recommended look); perRegion = one colour"
                        + " per 4x4x4 region; single = every block is the dimension's ground block.");
        TuningSupport.define(MATERIAL_POOL, POOL_GROUND,
                "ground (default) = the dimension's GeneratorSpec ground pool; safe = the SAFE pool;"
                        + " dyed = ColoredBlocks 8 groups x 16 colours. Every state goes through"
                        + " ShapeMaterial.solidFallback, so an occluding block-entity-free state is"
                        + " always written.");
        TuningSupport.define(PALETTE_SIZE_MIN, "8",
                "minimum number of distinct materials taken from the pool (default 8).");
        TuningSupport.define(PALETTE_SIZE_MAX, "12",
                "maximum number of distinct materials taken from the pool (default 12).");
        TuningSupport.define(DYED_CHANCE, "0.25",
                "probability (0..1, default 0.25) that a family/region draws its colour from a dyed"
                        + " group instead of the main pool; 0 disables the dyed accent.");
        TuningSupport.define(BIOME_MATERIALS, "true",
                "M39 user request: shift the geometry colour by the biome of the written block, so"
                        + " biome borders become visible in a line/plane dimension (default true,"
                        + " per-biome offsets are cached). The plan layer records this boolean in the"
                        + " persisted plan.");
        TuningSupport.define(ARRIVAL_PAD, "true",
                "place a deterministic 3x3 landing pad of the dimension material in chunk (0,0) at"
                        + " the line/plane arrival height (default true). The horizontal floor family is"
                        + " gone in M39, so this keeps the spawn/portal arrival off a random tilted plane.");
    }

    private LinePlaneTuning() {}

    // ---------------------------------------------------------------------------------------
    // Params
    // ---------------------------------------------------------------------------------------

    /**
     * The live geometry parameters: every key resolved once through {@code TuningSupport}'s memoised
     * layer. Called once per generated chunk (see {@code LinePlaneFeature#place}) and once per
     * diagnostic, never per block.
     */
    public static LinePlaneParams params() {
        return new LinePlaneParams(
                familiesMin(), familiesMax(),
                planeFamiliesMin(), planeFamiliesMax(),
                horizontalPlanes(), horizontalLines(), lineMinDy(),
                floorSpacingMin(), floorSpacingMax(),
                planeSpacingMin(), planeSpacingMax(),
                lineSpacingMin(), lineSpacingMax(),
                planeThicknessMin(), planeThicknessMax(),
                minPlaneNy(),
                lineRadiusMinFactor(), lineRadiusMaxFactor(),
                lineRadiusSmall(), lineRadiusLarge(), lineRadiusLargeChance(),
                blocksPerChunk());
    }

    /**
     * The pre-M39 geometry: {@code LinePlaneParams.legacy()} with the legacy per-chunk budget.
     *
     * <p>Used by the density comparison (old vs new defaults) and by the report; a running server
     * must use {@link #params()} instead.
     */
    public static LinePlaneParams legacyParams() {
        return LinePlaneParams.legacy();
    }

    // ---------------------------------------------------------------------------------------
    // Getters: geometry
    // ---------------------------------------------------------------------------------------

    public static boolean horizontalPlanes() {
        return TuningSupport.flag(HORIZONTAL_PLANES, false);
    }

    public static boolean horizontalLines() {
        return TuningSupport.flag(HORIZONTAL_LINES, false);
    }

    public static double lineMinDy() {
        return TuningSupport.decimal(LINE_MIN_DY, 0.05D, 0.0D, 0.999D);
    }

    public static int[] familyCountRange() {
        return TuningSupport.integerRange(FAMILIES_MIN, 8, FAMILIES_MAX, 24, 1,
                LinePlaneParams.MAX_LEGAL_FAMILIES);
    }

    public static int familiesMin() {
        return familyCountRange()[0];
    }

    public static int familiesMax() {
        return familyCountRange()[1];
    }

    public static int[] planeFamilyRange() {
        return TuningSupport.integerRange(PLANE_FAMILIES_MIN, 3, PLANE_FAMILIES_MAX, 5, 0, 16);
    }

    public static int planeFamiliesMin() {
        return planeFamilyRange()[0];
    }

    public static int planeFamiliesMax() {
        return planeFamilyRange()[1];
    }

    public static int[] floorSpacingRange() {
        return TuningSupport.integerRange(FLOOR_SPACING_MIN, 128, FLOOR_SPACING_MAX, 256, 4,
                LinePlaneParams.MAX_LEGAL_SPACING);
    }

    public static int floorSpacingMin() {
        return floorSpacingRange()[0];
    }

    public static int floorSpacingMax() {
        return floorSpacingRange()[1];
    }

    public static int[] planeSpacingRange() {
        return TuningSupport.integerRange(PLANE_SPACING_MIN, 112, PLANE_SPACING_MAX, 224, 4,
                LinePlaneParams.MAX_LEGAL_SPACING);
    }

    public static int planeSpacingMin() {
        return planeSpacingRange()[0];
    }

    public static int planeSpacingMax() {
        return planeSpacingRange()[1];
    }

    public static int[] lineSpacingRange() {
        return TuningSupport.integerRange(LINE_SPACING_MIN, 48, LINE_SPACING_MAX, 128, 4,
                LinePlaneParams.MAX_LEGAL_SPACING);
    }

    public static int lineSpacingMin() {
        return lineSpacingRange()[0];
    }

    public static int lineSpacingMax() {
        return lineSpacingRange()[1];
    }

    /** Plane thickness band, default {@code [1,1]} (one block; see {@link #PLANE_THICKNESS_MAX}). */
    public static int[] planeThicknessRange() {
        return TuningSupport.integerRange(PLANE_THICKNESS_MIN, 1, PLANE_THICKNESS_MAX, 1, 1,
                LinePlaneParams.MAX_LEGAL_PLANE_THICKNESS);
    }

    public static int planeThicknessMin() {
        return planeThicknessRange()[0];
    }

    public static int planeThicknessMax() {
        return planeThicknessRange()[1];
    }

    /** Minimum {@code |normal.y|} of a tilted plane (default 0.40, spelled 400 in the config). */
    public static double minPlaneNy() {
        return TuningSupport.integer(MIN_PLANE_NY, 400, 50, 999) / 1000.0D;
    }

    public static double lineRadiusMinFactor() {
        return TuningSupport.decimal(LINE_RADIUS_MIN_FACTOR, 0.55D, 0.1D, 4.0D);
    }

    public static double lineRadiusMaxFactor() {
        return TuningSupport.decimal(LINE_RADIUS_MAX_FACTOR, 1.0D, 0.1D, 4.0D);
    }

    public static double lineRadiusSmall() {
        return TuningSupport.decimal(LINE_RADIUS_SMALL, 1.0D, 0.1D, 32.0D);
    }

    public static double lineRadiusLarge() {
        return TuningSupport.decimal(LINE_RADIUS_LARGE, 1.75D, 0.1D, 32.0D);
    }

    public static double lineRadiusLargeChance() {
        return TuningSupport.decimal(LINE_RADIUS_LARGE_CHANCE, 0.25D, 0.0D, 1.0D);
    }

    /** Hard per-chunk block budget (default 4096, the M37 value). */
    public static int blocksPerChunk() {
        return TuningSupport.integer(BLOCKS_PER_CHUNK, 4096, 256,
                LinePlaneParams.MAX_LEGAL_BLOCKS_PER_CHUNK);
    }

    // ---------------------------------------------------------------------------------------
    // Getters: materials
    // ---------------------------------------------------------------------------------------

    /** {@code perFamily} (default), {@code perRegion} or {@code single}. */
    public static LinePlaneMaterials.Mode materialMode() {
        return LinePlaneMaterials.Mode.parse(
                TuningSupport.text(MATERIAL_MODE, MODE_PER_FAMILY));
    }

    /** {@code ground} (default), {@code safe} or {@code dyed}. */
    public static LinePlaneMaterials.Pool materialPool() {
        return LinePlaneMaterials.Pool.parse(
                TuningSupport.text(MATERIAL_POOL, POOL_GROUND));
    }

    /** Number of distinct materials taken from the pool, default 8..12. */
    public static int[] paletteSizeRange() {
        return TuningSupport.integerRange(PALETTE_SIZE_MIN, 8, PALETTE_SIZE_MAX, 12, 1, 64);
    }

    public static int paletteSizeMin() {
        return paletteSizeRange()[0];
    }

    public static int paletteSizeMax() {
        return paletteSizeRange()[1];
    }

    public static double dyedChance() {
        return TuningSupport.decimal(DYED_CHANCE, 0.25D, 0.0D, 1.0D);
    }

    /** Per-biome colour variation (the plan layer records the same boolean). */
    public static boolean biomeMaterials() {
        return TuningSupport.flag(BIOME_MATERIALS, true);
    }

    /** Deterministic 3×3 arrival pad in chunk (0,0). */
    public static boolean arrivalPad() {
        return TuningSupport.flag(ARRIVAL_PAD, true);
    }

    // ---------------------------------------------------------------------------------------
    // Diagnostics
    // ---------------------------------------------------------------------------------------

    /** A compact summary for {@code /infinity info} and the startup log. */
    public static String describe() {
        return params().describe()
                + " materialMode=" + materialMode().id()
                + " materialPool=" + materialPool().id()
                + " paletteSize=" + paletteSizeMin() + ".." + paletteSizeMax()
                + " dyedChance=" + dyedChance()
                + " biomeMaterials=" + biomeMaterials();
    }
}
