package net.jhjack.infinity.worldgen.random;

import net.jhjack.infinity.config.TuningSupport;

/**
 * The M39 tuning keys of the plan/world phase (owner: plan-dev).
 *
 * <p>Every key is registered through {@link TuningSupport#define} in the static block below, so the
 * first read appends the option (with its comment) to {@code config/infinity.properties}. Values are
 * memoised by {@link TuningSupport}, i.e. safe to read from worldgen paths: no file I/O per chunk.
 *
 * <h2>Default = pre-M39 behaviour, bit for bit</h2>
 *
 * <p>Every default below is the constant the pre-M39 code used, so the default config reproduces the
 * existing worlds exactly. A few defaults are <b>deliberately different</b> because the user asked
 * for the behaviour change, and they are marked {@code DEFAULT CHANGE} (M39 or M40):
 *
 * <ul>
 *   <li>{@code world.floating.dropToMinY=true} - floating island bodies may generate below y=0
 *       (the old default was the hard-coded {@code false}); old dimensions are protected by the
 *       persisted {@link ResolvedPlan} ({@code legacyHistorical} keeps {@code false}).</li>
 *   <li>{@code linePlane.decoration=true}/{@code linePlane.biomeMaterials=true} - the line/plane
 *       dimension gets normal decoration and per-biome materials (the old plan was "geometry only",
 *       see {@code docs/research/76-line-plane-dimension.md}); old dimensions keep {@code false}
 *       through their persisted plan.</li>
 *   <li>{@code noodle.randomSurface=true} (M40) - a noodle dimension paints a per-biome random
 *       20w14 surface instead of the pack's fixed overworld material rule (grass/stone). Old
 *       dimensions load their persisted plan with {@code noodleRandomSurface=false}, which keeps
 *       the old look; the key is also the A/B switch.</li>
 * </ul>
 *
 * <h2>Safe vs mapping-changing keys</h2>
 *
 * <p>Keys whose default equals the pre-M39 constant and which reproduce the <b>same id -> value
 * mapping</b> (shares/one-in denominators, clamp ranges, 1024-block biome size) can be changed
 * without touching old dimensions: their default is the old constant and the formula is unchanged.
 * The three 1-in-N kind shares ({@code plan.weight.surface/caves/floating}) are <b>weighted-only</b>
 * ({@code plan.mode=weighted}) and use a new hash, so they change the id -> kind mapping; the
 * persisted plan is what keeps visited dimensions safe.
 *
 * <p>Keys that change an RNG modulus ({@code feature.modern.count.min/max},
 * {@code biome.modern.count.min/max}) keep their default {@code floorMod} formula, so the defaults
 * are id-identical; non-default values produce a different (still deterministic) selection.
 */
public final class PlanTuning {

    private PlanTuning() {}

    // ---------------------------------------------------------------------------------------
    // plan.*
    // ---------------------------------------------------------------------------------------

    private static final String PLAN_MODE = "plan.mode";
    private static final String PLAN_WEIGHT_SURFACE = "plan.weight.surface";
    private static final String PLAN_WEIGHT_CAVES = "plan.weight.caves";
    private static final String PLAN_WEIGHT_FLOATING = "plan.weight.floating";
    private static final String PLAN_WEIGHT_VOID = "plan.weight.void";
    private static final String PLAN_WEIGHT_FLAT = "plan.weight.flat";
    private static final String PLAN_WEIGHT_AMPLIFIED = "plan.weight.amplified";
    private static final String PLAN_WEIGHT_SINGLE_BIOME = "plan.weight.singleBiome";
    /**
     * M39b: weighted-only weight of the noodle family. {@code -1} (default) = keep the id predicate
     * of {@link #PLAN_NOODLE_ONE_IN}; a value {@code >= 0} only takes effect together with a
     * configured {@link #PLAN_WEIGHT_LINE_PLANE} and moves BOTH kinds into the seven-way draw.
     */
    private static final String PLAN_WEIGHT_NOODLE = "plan.weight.noodle";
    /** M39b: weighted-only weight of the line/plane family (see {@link #PLAN_WEIGHT_NOODLE}). */
    private static final String PLAN_WEIGHT_LINE_PLANE = "plan.weight.linePlane";
    private static final String PLAN_NOODLE_ONE_IN = "plan.noodle.oneIn";
    private static final String PLAN_LINE_PLANE_ONE_IN = "plan.linePlane.oneIn";
    private static final String PLAN_LUSH_SURFACE_ONE_IN = "plan.lush.surfaceOneIn";
    private static final String PLAN_LUSH_FLOATING_ONE_IN = "plan.lush.floatingOneIn";
    private static final String PLAN_SKY_ISLANDS_ONE_IN = "plan.skyIslands.oneIn";
    /**
     * M40: legacy-mode denominator of the packed-void id predicate ({@code 0} = the kind never
     * appears). The packed kind is a void world whose single structure type fills the whole height;
     * {@code 0} keeps every existing id's plan bit-identical (the resolver short-circuits before it
     * reads any {@code packed.*} key).
     */
    private static final String PLAN_PACKED_ONE_IN = "plan.packed.oneIn";
    /**
     * M40: weighted-only relative weight of the packed-void kind ({@code 0} = never). Non-zero puts
     * it in the same normalised draw as the other kinds, appended <b>after</b> the last bucket, so a
     * zero weight leaves every existing id -> kind mapping unchanged.
     */
    private static final String PLAN_WEIGHT_PACKED = "plan.weight.packed";
    private static final String PLAN_WEIGHT_INVERTED = "plan.weight.inverted";
    private static final String PLAN_WEIGHT_MEGASTRUCTURE = "plan.weight.megastructure";
    private static final String PLAN_FORCE_REROLL = "plan.forceRerollExisting";

    // ---------------------------------------------------------------------------------------
    // world.*
    // ---------------------------------------------------------------------------------------

    private static final String WORLD_MIN_Y = "world.minY";
    private static final String WORLD_HEIGHT = "world.height";
    private static final String WORLD_MIN_Y_MIN = "world.minY.min";
    private static final String WORLD_MIN_Y_MAX = "world.minY.max";
    private static final String WORLD_HEIGHT_MIN = "world.height.min";
    private static final String WORLD_HEIGHT_MAX = "world.height.max";
    private static final String WORLD_CAVE_CEILING_MIN = "world.caveCeiling.min";
    private static final String WORLD_CAVE_CEILING_MAX = "world.caveCeiling.max";
    private static final String WORLD_SEA_LEVEL_MIN = "world.seaLevel.min";
    private static final String WORLD_SEA_LEVEL_MAX = "world.seaLevel.max";
    private static final String WORLD_FLOATING_DROP = "world.floating.dropToMinY";

    // ---------------------------------------------------------------------------------------
    // feature.*
    // ---------------------------------------------------------------------------------------

    private static final String FEATURE_BALANCE = "feature.balanceFamilies";
    private static final String VARIABLE_SHAPES = "feature.variableShapes";
    private static final String FLOATING_FIELD_PERCENT = "feature.floatingFieldPercent";
    private static final String WILD_FORMS = "feature.wildForms";
    private static final String MEGA_NATURE = "feature.megaNature";
    private static final String SKY_FORMS = "feature.skyForms";
    private static final String FEATURE_COUNT_MIN = "feature.count.min";
    private static final String FEATURE_COUNT_MAX = "feature.count.max";
    private static final String FEATURE_STEP_COUNT = "feature.step.count";
    private static final String FEATURE_MODERN_COUNT_MIN = "feature.modern.count.min";
    private static final String FEATURE_MODERN_COUNT_MAX = "feature.modern.count.max";
    private static final String FEATURE_WEIGHT_STRUCTURE = "feature.weight.structureFeature";
    private static final String FEATURE_WEIGHT_EMPTY = "feature.weight.empty";
    private static final String FEATURE_WEIGHT_SHAPE = "feature.weight.shape";
    private static final String FEATURE_WEIGHT_OTHER = "feature.weight.other";

    // ---------------------------------------------------------------------------------------
    // structure.* (keys only: consumption lives in RandomStructureSelection/GeneratedStructureRegistry)
    // ---------------------------------------------------------------------------------------

    private static final String STRUCTURE_COUNT_MIN = "structure.count.min";
    private static final String STRUCTURE_COUNT_MAX = "structure.count.max";
    private static final String STRUCTURE_ALL_COUNT_MIN = "structure.all.count.min";
    private static final String STRUCTURE_ALL_COUNT_MAX = "structure.all.count.max";
    private static final String STRUCTURE_MODERN_COUNT_MIN = "structure.modern.count.min";
    private static final String STRUCTURE_MODERN_COUNT_MAX = "structure.modern.count.max";
    private static final String[] STRUCTURE_WEIGHTS = {
            "mineshaft", "pillagerOutpost", "fortress", "stronghold", "ship", "ruinedPortal",
            "ancientCity", "trialChambers", "netherFossil"
    };
    private static final String STRUCTURE_WEIGHT_PREFIX = "structure.weight.";

    // ---------------------------------------------------------------------------------------
    // shape.*
    // ---------------------------------------------------------------------------------------

    private static final String SHAPE_RADIUS_MIN = "shape.radius.min";
    private static final String SHAPE_RADIUS_MAX = "shape.radius.max";
    private static final String SHAPE_COUNT_MIN = "shape.count.min";
    private static final String SHAPE_COUNT_MAX = "shape.count.max";

    // ---------------------------------------------------------------------------------------
    // biome.*
    // ---------------------------------------------------------------------------------------

    private static final String BIOME_COUNT_MIN = "biome.count.min";
    private static final String BIOME_COUNT_MAX = "biome.count.max";
    private static final String BIOME_MODERN_COUNT_MIN = "biome.modern.count.min";
    private static final String BIOME_MODERN_COUNT_MAX = "biome.modern.count.max";
    private static final String BIOME_SIZE_MIN = "biome.size.min";
    private static final String BIOME_SIZE_MAX = "biome.size.max";
    private static final String BIOME_SINGLE_SHARE = "biome.singleShare";

    // ---------------------------------------------------------------------------------------
    // linePlane.* (definition only; geometry consumption is the lineplane-dev side)
    // ---------------------------------------------------------------------------------------

    private static final String LINE_PLANE_DECORATION = "linePlane.decoration";
    private static final String LINE_PLANE_BIOME_MATERIALS = "linePlane.biomeMaterials";
    private static final String LINE_PLANE_FAMILIES_MIN = "linePlane.families.min";
    private static final String LINE_PLANE_FAMILIES_MAX = "linePlane.families.max";
    private static final String LINE_PLANE_PLANE_FAMILIES_MIN = "linePlane.planeFamilies.min";
    private static final String LINE_PLANE_PLANE_FAMILIES_MAX = "linePlane.planeFamilies.max";
    private static final String LINE_PLANE_FLOOR_SPACING_MIN = "linePlane.floorSpacing.min";
    private static final String LINE_PLANE_FLOOR_SPACING_MAX = "linePlane.floorSpacing.max";
    private static final String LINE_PLANE_PLANE_SPACING_MIN = "linePlane.planeSpacing.min";
    private static final String LINE_PLANE_PLANE_SPACING_MAX = "linePlane.planeSpacing.max";
    private static final String LINE_PLANE_LINE_SPACING_MIN = "linePlane.lineSpacing.min";
    private static final String LINE_PLANE_LINE_SPACING_MAX = "linePlane.lineSpacing.max";
    private static final String LINE_PLANE_MIN_PLANE_NY = "linePlane.minPlaneNy";
    private static final String LINE_PLANE_BLOCKS_PER_CHUNK = "linePlane.blocksPerChunk";
    private static final String LINE_PLANE_VERTICAL_PLANES = "linePlane.verticalPlanes";
    private static final String LINE_PLANE_Y0_LINE = "linePlane.y0Line";

    // ---------------------------------------------------------------------------------------
    // noodle.* (definition only; consumption is the lineplane-dev/noodle side)
    // ---------------------------------------------------------------------------------------

    private static final String NOODLE_SEA_LEVEL = "noodle.seaLevel";
    private static final String NOODLE_THRESHOLD = "noodle.razor.threshold";
    /** M40: {@code true} = per-biome random 20w14 surface, {@code false} = the pack's overworld rule. */
    private static final String NOODLE_RANDOM_SURFACE = "noodle.randomSurface";

    static {
        // plan: mode and the 1-in-N / share coins -------------------------------------------
        TuningSupport.define(PLAN_MODE, "legacy",
                "legacy|weighted. legacy = the pre-M39 id predicate, bit for bit (default)."
                        + " weighted = one normalised draw from the weights below; it changes the"
                        + " id -> kind mapping, visited dimensions are protected by the persisted plan.");
        TuningSupport.define(PLAN_WEIGHT_SURFACE, "333",
                "weighted-only relative weight of the SURFACE family (default 333 ~ 1/3).");
        TuningSupport.define(PLAN_WEIGHT_CAVES, "333",
                "weighted-only relative weight of the CAVES (nether) family (default 333 ~ 1/3)."
                        + " Lower it to reduce the 'nether-like' dimensions.");
        TuningSupport.define(PLAN_WEIGHT_FLOATING, "334",
                "weighted-only relative weight of the FLOATING family (default 334 ~ 1/3).");
        TuningSupport.define(PLAN_WEIGHT_VOID, "30",
                "weighted-only relative weight of the void router (default 30 ~ pre-M39 3%).");
        TuningSupport.define(PLAN_WEIGHT_FLAT, "20",
                "weighted-only relative weight of the flat router (default 20 ~ pre-M39 2%).");
        TuningSupport.define(PLAN_WEIGHT_AMPLIFIED, "50",
                "weighted-only second coin after a SURFACE draw: amplified preset (default 50/1000).");
        TuningSupport.define(PLAN_WEIGHT_SINGLE_BIOME, "30",
                "single-biome reduction share in 1/1000 (default 30 = pre-M39 3%); legacy mode reads"
                        + " the same value, so changing it is mapping-safe.");
        TuningSupport.define(PLAN_WEIGHT_NOODLE, "-1",
                "weighted-only relative weight of the noodle family (default -1 = use the"
                        + " plan.noodle.oneIn id predicate). Set BOTH plan.weight.noodle and"
                        + " plan.weight.linePlane to 0..1000 to move noodle/line-plane into the same"
                        + " normalised draw as surface/caves/floating/void/flat; the ratios then hold"
                        + " exactly. -1 on either side keeps the pre-M39 predicate path.");
        TuningSupport.define(PLAN_WEIGHT_LINE_PLANE, "-1",
                "weighted-only relative weight of the line/plane family (default -1 = use the"
                        + " plan.linePlane.oneIn id predicate; see plan.weight.noodle).");
        TuningSupport.define(PLAN_NOODLE_ONE_IN, "32",
                "denominator of the noodle id predicate, 0 disables the kind (default 32);"
                        + " denominator form = default keeps the pre-M39 ids identical.");
        TuningSupport.define(PLAN_LINE_PLANE_ONE_IN, "32",
                "denominator of the line/plane id predicate, 0 disables the kind (default 32);"
                        + " the noodle mutual-exclusion term is unchanged.");
        TuningSupport.define(PLAN_LUSH_SURFACE_ONE_IN, "6",
                "denominator of the lush coin of a SURFACE dimension (default 6 = pre-M39 1/6).");
        TuningSupport.define(PLAN_LUSH_FLOATING_ONE_IN, "4",
                "denominator of the lush coin of a FLOATING dimension (default 4 = pre-M39 1/4).");
        TuningSupport.define(PLAN_SKY_ISLANDS_ONE_IN, "4",
                "denominator of the sky-islands coin: one floating id in N keeps the vanilla End"
                        + " (default 4 = pre-M39 3/4 sky islands); values below 2 are clamped to 2.");
        TuningSupport.define(PLAN_PACKED_ONE_IN, "0",
                "M40: legacy-mode denominator of the packed-void id predicate (0 = disabled, the"
                        + " shipped default). A packed dimension is a void world whose single structure"
                        + " fills the full height (see the packed.* keys); 0 keeps every existing id's"
                        + " shape bit-identical. Example: 1000 = about 0.1% of the new ids.");
        TuningSupport.define(PLAN_WEIGHT_INVERTED, "0",
                "Relative weight of upside-down terrain. Zero leaves it available via /infinity test inverted.");
        TuningSupport.define(PLAN_WEIGHT_MEGASTRUCTURE, "0",
                "Relative weight of mountain ranges and giant buildings. Zero keeps /infinity test megastructure.");
        TuningSupport.define(PLAN_WEIGHT_PACKED, "0",
                "M40: weighted-only relative weight of the packed-void kind (0 = never, the shipped"
                        + " default). Non-zero moves it into the same normalised draw as the other kinds,"
                        + " appended AFTER the last bucket, so a zero weight leaves every existing id ->"
                        + " kind mapping unchanged. To turn the kind on in weighted mode set"
                        + " plan.mode=weighted and this to e.g. 2.");
        TuningSupport.define(PLAN_FORCE_REROLL, "false",
                "DANGEROUS: recompute the plan of already visited dimensions from the current"
                        + " config. This changes the terrain and dimension type of generated chunks;"
                        + " only use it in a throw-away test world.");

        // world: dimension type / noise box ----------------------------------------------
        TuningSupport.define(WORLD_MIN_Y, "-64",
                "base min_y of every random dimension's type and noise box (default -64); the"
                        + " world.minY.min/max pair overrides it when configured.");
        TuningSupport.define(WORLD_HEIGHT, "384",
                "base height of every random dimension (default 384); the world.height.min/max"
                        + " pair overrides it when configured.");
        TuningSupport.define(WORLD_MIN_Y_MIN, "-64",
                "lower bound of the per-dimension random min_y range (default -64 = constant);"
                        + " min=max means 'use the base value'.");
        TuningSupport.define(WORLD_MIN_Y_MAX, "-64",
                "upper bound of the per-dimension random min_y range (default -64).");
        TuningSupport.define(WORLD_HEIGHT_MIN, "384",
                "lower bound of the per-dimension random height range (default 384).");
        TuningSupport.define(WORLD_HEIGHT_MAX, "384",
                "upper bound of the per-dimension random height range (default 384).");
        TuningSupport.define(WORLD_CAVE_CEILING_MIN, "128",
                "lowest CAVES ceiling (default 128; the pre-M39 choices are 128/192/256).");
        TuningSupport.define(WORLD_CAVE_CEILING_MAX, "256",
                "highest CAVES ceiling (default 256); three equal steps span min..max.");
        TuningSupport.define(WORLD_SEA_LEVEL_MIN, "0",
                "lowest random sea level of a SURFACE dimension (default 0 = pre-M39"
                        + " nextInt(128) range).");
        TuningSupport.define(WORLD_SEA_LEVEL_MAX, "127",
                "highest random sea level of a SURFACE dimension (default 127).");
        TuningSupport.define(WORLD_FLOATING_DROP, "true",
                "M39 DEFAULT CHANGE: let floating island bodies generate below y=0 (down to"
                        + " minY+8 above the bedrock floor). false restores the pre-M39 'air below 0'"
                        + " islands; old dimensions keep their recorded value via the persisted plan.");

        // feature: counts and index weights ----------------------------------------------
        TuningSupport.define(FEATURE_COUNT_MIN, "32",
                "minimum number of 20w14 feature draws per generated biome (default 32 ="
                        + " pre-M39); min=max keeps the exact pre-M39 per-biome content.");
        TuningSupport.define(FEATURE_COUNT_MAX, "32",
                "maximum number of feature draws per generated biome (default 32).");
        TuningSupport.define(FEATURE_STEP_COUNT, "8",
                "how many of the 1.16 decoration steps a draw may pick (default 8 = all).");
        TuningSupport.define(FEATURE_MODERN_COUNT_MIN, "2",
                "minimum number of 26.3 modern features (default 2 = pre-M39 M65 value); values"
                        + " above the pickIds count cannot add entries (documented limitation).");
        TuningSupport.define(FEATURE_MODERN_COUNT_MAX, "4",
                "maximum number of 26.3 modern features (default 4).");
        TuningSupport.define(FEATURE_BALANCE, "true",
                "Share the old tree and fungus draws with shapes, letters and miscellaneous features."
                        + " Keep the original index weights instead by setting this to false.");
        TuningSupport.define(VARIABLE_SHAPES, "true",
                "Vary sizes of cubes and add rotated octahedra and ellipsoids in selected random biomes.");
        TuningSupport.define(WILD_FORMS, "true",
                "Enable the procedural floating and local natural forms in ordinary random dimensions.");
        TuningSupport.define(FLOATING_FIELD_PERCENT, "40",
                "Percentage of custom biomes with dense floating miniatures (0..100). Requires wildForms."
                        + " Set to 0 for the old large-only sky distribution.");
        TuningSupport.define(MEGA_NATURE, "true",
                "Allow extra giant natural formations and fractured columns in megastructure worlds.");
        TuningSupport.define(SKY_FORMS, "true",
                "Enable the large sky sculptures and small biome-specific ornaments in ordinary random terrain.");
        TuningSupport.define(FEATURE_WEIGHT_STRUCTURE, "1",
                "relative weight of the 17 1.16 structure-feature indices (0..16) in the post-draw"
                        + " index remap; 1 = uniform (pre-M39), all weights 1 = identity.");
        TuningSupport.define(FEATURE_WEIGHT_EMPTY, "1",
                "relative weight of the no-op index 17; lowering it reduces empty draws (default 1).");
        TuningSupport.define(FEATURE_WEIGHT_SHAPE, "1",
                "relative weight of the shape feature index 73; raising it makes shapes more common"
                        + " (default 1 = pre-M39).");
        TuningSupport.define(FEATURE_WEIGHT_OTHER, "1",
                "relative weight of the other 56 feature indices (default 1).");

        // structure: clamp ranges and named weights (keys are consumed by the structure side) --
        TuningSupport.define(STRUCTURE_COUNT_MIN, "0",
                "minimum number of legacy 1.16 structures per generated biome (default 0).");
        TuningSupport.define(STRUCTURE_COUNT_MAX, "4",
                "maximum number of legacy 1.16 structures (default 4 = pre-M39 nextInt(5)).");
        TuningSupport.define(STRUCTURE_ALL_COUNT_MIN, "0",
                "minimum number of structures when structurePool=all (default 0).");
        TuningSupport.define(STRUCTURE_ALL_COUNT_MAX, "6",
                "maximum number of structures when structurePool=all (default 6 = pre-M39).");
        TuningSupport.define(STRUCTURE_MODERN_COUNT_MIN, "0",
                "minimum number of modern-only structures (default 0).");
        TuningSupport.define(STRUCTURE_MODERN_COUNT_MAX, "2",
                "maximum number of modern-only structures (default 2 = pre-M39).");
        for (String name : STRUCTURE_WEIGHTS) {
            TuningSupport.define(STRUCTURE_WEIGHT_PREFIX + name, "1",
                    "relative weight of the " + name + " structure in the post-draw remap"
                            + " (default 1 = pre-M39 uniform selection).");
        }

        // shape: radius window and post-draw count clamp ---------------------------------
        TuningSupport.define(SHAPE_RADIUS_MIN, "1",
                "minimum shape radius in blocks (default 1 = pre-M39 window start).");
        TuningSupport.define(SHAPE_RADIUS_MAX, "15",
                "maximum shape radius in blocks (default 15 = pre-M39 window end).");
        TuningSupport.define(SHAPE_COUNT_MIN, "-1",
                "minimum number of root shape draws per biome; -1 = do not intervene (default).");
        TuningSupport.define(SHAPE_COUNT_MAX, "-1",
                "maximum number of root shape draws per biome; -1 = do not intervene (default)."
                        + " min<0 or max<0 keeps the pre-M39 density; only lowering is supported.");

        // biome: table size and climate scale --------------------------------------------
        TuningSupport.define(BIOME_COUNT_MIN, "0",
                "minimum number of 20w14 biome table entries; 0..12 is the spec's own range, so the"
                        + " default cannot trim (the key exists for symmetric documentation).");
        TuningSupport.define(BIOME_COUNT_MAX, "12",
                "maximum number of 20w14 biome table entries (default 12 = the spec's own range).");
        TuningSupport.define(BIOME_MODERN_COUNT_MIN, "1",
                "minimum number of 26.3-only modern biomes (default 1 = pre-M39).");
        TuningSupport.define(BIOME_MODERN_COUNT_MAX, "3",
                "maximum number of 26.3-only modern biomes (default 3 = pre-M39).");
        TuningSupport.define(BIOME_SIZE_MIN, "1024",
                "lower bound of the per-dimension climate cell size in blocks (default 1024 ="
                        + " pre-M39 octave -8 = 1024-block temperature cells).");
        TuningSupport.define(BIOME_SIZE_MAX, "1024",
                "upper bound of the per-dimension climate cell size in blocks (default 1024)."
                        + " Smaller cells (e.g. 256..512) make biomes smaller / more numerous.");
        TuningSupport.define(BIOME_SINGLE_SHARE, "30",
                "single-biome reduction share in 1/1000 (default 30 = pre-M39 3%).");

        // lineplane: assembly switches and (for lineplane-dev) the geometry parameters -----
        TuningSupport.define(LINE_PLANE_DECORATION, "true",
                "M39 DEFAULT CHANGE: keep the line/plane geometry feature AND merge the normal"
                        + " 20w14 decoration/ore/chorus passes per biome. false = pre-M39 'geometry"
                        + " only'; old dimensions keep their recorded value via the persisted plan."
                        + " Gravity/fluid guards are the global FallingBlockGuard/GenerationFluidFilter"
                        + " hooks; a conservative fallback is documented in the M39 report.");
        TuningSupport.define(LINE_PLANE_BIOME_MATERIALS, "true",
                "M39 DEFAULT CHANGE: let the line/plane geometry choose its material per biome"
                        + " (consumed by LinePlaneFeature/LinePlaneGeometry, owned by lineplane-dev);"
                        + " the geometry layer itself stays pure Java.");
        TuningSupport.define(LINE_PLANE_FAMILIES_MIN, "8",
                "minimum number of line/plane families (default 8 = pre-M39; consumed by"
                        + " LinePlaneGeometry).");
        TuningSupport.define(LINE_PLANE_FAMILIES_MAX, "24",
                "maximum number of line/plane families (default 24).");
        TuningSupport.define(LINE_PLANE_PLANE_FAMILIES_MIN, "3",
                "minimum number of plane families (M39 default 3 = denser than the pre-M39 2; <="
                        + " families.min).");
        TuningSupport.define(LINE_PLANE_PLANE_FAMILIES_MAX, "5",
                "maximum number of plane families (M39 default 5 = denser than the pre-M39 4).");
        TuningSupport.define(LINE_PLANE_FLOOR_SPACING_MIN, "128",
                "minimum horizontal floor spacing (default 128; unused while"
                        + " linePlane.horizontalPlanes=false).");
        TuningSupport.define(LINE_PLANE_FLOOR_SPACING_MAX, "256",
                "maximum horizontal floor spacing (default 256; unused while"
                        + " linePlane.horizontalPlanes=false).");
        TuningSupport.define(LINE_PLANE_PLANE_SPACING_MIN, "112",
                "minimum tilted plane spacing (M39 default 112 = denser than the pre-M39 192).");
        TuningSupport.define(LINE_PLANE_PLANE_SPACING_MAX, "224",
                "maximum tilted plane spacing (M39 default 224 = denser than the pre-M39 384).");
        TuningSupport.define(LINE_PLANE_LINE_SPACING_MIN, "48",
                "minimum line spacing (default 48).");
        TuningSupport.define(LINE_PLANE_LINE_SPACING_MAX, "128",
                "maximum line spacing (default 128).");
        TuningSupport.define(LINE_PLANE_MIN_PLANE_NY, "400",
                "minimum |normal.y| of a tilted plane in 1/1000 (default 400; 0 needs the vertical"
                        + " plane enumerator, not just a config value).");
        TuningSupport.define(LINE_PLANE_BLOCKS_PER_CHUNK, "4096",
                "hard block budget of the line/plane geometry per chunk (default 4096; raising it"
                        + " multiplies the dedup array cost, do not go above 16384).");
        TuningSupport.define(LINE_PLANE_VERTICAL_PLANES, "false",
                "add an axis-aligned (0,0,1) vertical plane family (needs the new enumerator).");
        TuningSupport.define(LINE_PLANE_Y0_LINE, "false",
                "add a line family pinned through y=0 (needs the new enumerator).");

        // noodle: definition only --------------------------------------------------------
        TuningSupport.define(NOODLE_SEA_LEVEL, "-55",
                "noodle dimension sea_level (default -55 = pre-M39; consumed by NoodleNoise).");
        TuningSupport.define(NOODLE_THRESHOLD, "20000",
                "noodle razor threshold in 1e6 (default 20000 = the pre-M39 0.02).");
        TuningSupport.define(NOODLE_RANDOM_SURFACE, "true",
                "M40 DEFAULT CHANGE: a noodle dimension paints the same per-biome random 20w14"
                        + " surface as every other random dimension (top/filler/underwater drawn from"
                        + " SAFE_BLOCKS by RandomBiomeFactory#surface) instead of the noodle pack's"
                        + " fixed overworld material rule (grass_block top / dirt filler / stone)."
                        + " false = the old look (A/B); old dimensions keep their recorded value via"
                        + " the persisted plan.");
    }

    /** One tuning key as {@code key=value}, for the diagnostics line. */
    public static String describe() {
        return "planMode=" + planMode()
                + " weights=[" + weightSurface() + "/" + weightCaves() + "/" + weightFloating()
                + " void=" + weightVoid() + " flat=" + weightFlat()
                + " ampl=" + weightAmplified() + " single=" + weightSingleBiome()
                + " noodle=" + weightNoodle() + " linePlane=" + weightLinePlane()
                + " packed=" + weightPacked() + " inverted=" + weightInverted()
                + " megastructure=" + weightMegastructure() + "]"
                + " dropToMinY=" + floatingDropToMinY()
                + " featureCount=" + featureCountRange()[0] + ".." + featureCountRange()[1]
                + " biomeSize=" + biomeSizeRange()[0] + ".." + biomeSizeRange()[1]
                + " linePlaneDecoration=" + linePlaneDecoration()
                + " linePlaneBiomeMaterials=" + linePlaneBiomeMaterials()
                + " noodleSurface=" + (noodleRandomSurface() ? "random" : "overworld");
    }

    // ---------------------------------------------------------------------------------------
    // plan.* getters
    // ---------------------------------------------------------------------------------------

    /** {@code legacy} (default) or {@code weighted}. */
    public static String planMode() {
        return TuningSupport.text(PLAN_MODE, "legacy");
    }

    /** True when {@code plan.mode=weighted}. */
    public static boolean weightedMode() {
        return "weighted".equalsIgnoreCase(planMode());
    }

    public static int weightSurface() {
        return TuningSupport.integer(PLAN_WEIGHT_SURFACE, 333, 0, 1000);
    }

    public static int weightCaves() {
        return TuningSupport.integer(PLAN_WEIGHT_CAVES, 333, 0, 1000);
    }

    public static int weightFloating() {
        return TuningSupport.integer(PLAN_WEIGHT_FLOATING, 334, 0, 1000);
    }

    public static int weightVoid() {
        return TuningSupport.integer(PLAN_WEIGHT_VOID, 30, 0, 1000);
    }

    public static int weightFlat() {
        return TuningSupport.integer(PLAN_WEIGHT_FLAT, 20, 0, 1000);
    }

    public static int weightAmplified() {
        return TuningSupport.integer(PLAN_WEIGHT_AMPLIFIED, 50, 0, 1000);
    }

    public static int weightSingleBiome() {
        return TuningSupport.integer(PLAN_WEIGHT_SINGLE_BIOME, 30, 0, 1000);
    }

    /**
     * M39b: weighted-only relative weight of the noodle family; {@code -1} = use the id predicate.
     *
     * <p>Only meaningful in weighted mode and only together with a configured
     * {@link #weightLinePlane()}; see {@link #weightedKindDraw()}.
     */
    public static int weightNoodle() {
        return TuningSupport.integer(PLAN_WEIGHT_NOODLE, -1, -1, 1000);
    }

    /** M39b: weighted-only relative weight of the line/plane family; {@code -1} = id predicate. */
    public static int weightLinePlane() {
        return TuningSupport.integer(PLAN_WEIGHT_LINE_PLANE, -1, -1, 1000);
    }

    /** M40: legacy-mode denominator of the packed-void id predicate ({@code 0} = disabled). */
    public static int packedOneIn() {
        return TuningSupport.integer(PLAN_PACKED_ONE_IN, 0, 0, 1_000_000);
    }

    /** M40: weighted-only relative weight of the packed-void kind ({@code 0} = never). */
    public static int weightPacked() {
        return TuningSupport.integer(PLAN_WEIGHT_PACKED, 0, 0, 1000);
    }

    public static int weightInverted() {
        return TuningSupport.integer(PLAN_WEIGHT_INVERTED, 0, 0, 1000);
    }

    public static int weightMegastructure() {
        return TuningSupport.integer(PLAN_WEIGHT_MEGASTRUCTURE, 0, 0, 1000);
    }

    /**
     * True when {@code plan.weight.noodle} and {@code plan.weight.linePlane} are both configured
     * ({@code >= 0}). The weighted resolver then moves the two kinds into the same normalised
     * seven-way draw as surface/caves/floating/void/flat, which is what lets a config express an
     * exact ratio such as {@code surface+amplified = caves = floating = 2*noodle = 3*void =
     * 3*lineplane}. With either side {@code -1} the pre-M39 predicate path is kept untouched.
     */
    public static boolean weightedKindDraw() {
        return weightNoodle() >= 0 && weightLinePlane() >= 0;
    }

    /** Single-biome share in {@code [0,1)} ({@code 30/1000 = 0.03}, the pre-M39 value). */
    public static double singleBiomeShare() {
        return weightSingleBiome() / 1000.0D;
    }

    /** Void share in {@code [0,1)} from the share key ({@code 30/1000 = 0.03}). */
    public static double voidShare() {
        return weightVoid() / 1000.0D;
    }

    /** Flat share in {@code [0,1)} ({@code 20/1000 = 0.02}). */
    public static double flatShare() {
        return weightFlat() / 1000.0D;
    }

    /** Amplified share of a surface draw in {@code [0,1)} ({@code 50/1000 = 0.05}). */
    public static double amplifiedShare() {
        return weightAmplified() / 1000.0D;
    }

    /** {@code 0} disables the noodle kind. */
    public static int noodleOneIn() {
        return TuningSupport.integer(PLAN_NOODLE_ONE_IN, 32, 0, 1_000_000);
    }

    /** {@code 0} disables the line/plane kind. */
    public static int linePlaneOneIn() {
        return TuningSupport.integer(PLAN_LINE_PLANE_ONE_IN, 32, 0, 1_000_000);
    }

    /** Denom of the lush coin of a SURFACE dimension ({@code 0} disables it). */
    public static int lushSurfaceOneIn() {
        return TuningSupport.integer(PLAN_LUSH_SURFACE_ONE_IN, 6, 0, 1_000_000);
    }

    /** Denom of the lush coin of a FLOATING dimension ({@code 0} disables it). */
    public static int lushFloatingOneIn() {
        return TuningSupport.integer(PLAN_LUSH_FLOATING_ONE_IN, 4, 0, 1_000_000);
    }

    /** Denom of the sky-islands coin; values below 2 clamp to 2 (a coin needs both sides). */
    public static int skyIslandsOneIn() {
        return TuningSupport.integer(PLAN_SKY_ISLANDS_ONE_IN, 4, 2, 1_000_000);
    }

    /** DANGEROUS: recompute visited dimensions' plans from the current config. */
    public static boolean forceRerollExisting() {
        return TuningSupport.flag(PLAN_FORCE_REROLL, false);
    }

    // ---------------------------------------------------------------------------------------
    // world.* getters
    // ---------------------------------------------------------------------------------------

    public static int worldMinY() {
        return TuningSupport.integer(WORLD_MIN_Y, -64, -512, 0);
    }

    public static int worldHeight() {
        return TuningSupport.integer(WORLD_HEIGHT, 384, 128, 2048);
    }

    /**
     * The per-dimension min_y range: {@code [min, max]}, repaired to min<=max. Default
     * {@code [-64,-64]}; a degenerate range uses the single value, otherwise the value is drawn
     * deterministically from the dimension's id.
     */
    public static int[] minYRange() {
        int base = worldMinY();
        return TuningSupport.integerRange(WORLD_MIN_Y_MIN, base, WORLD_MIN_Y_MAX, base, -512, 0);
    }

    /** The per-dimension height range; default {@code [384,384]}. */
    public static int[] heightRange() {
        int base = worldHeight();
        return TuningSupport.integerRange(WORLD_HEIGHT_MIN, base, WORLD_HEIGHT_MAX, base, 128, 2048);
    }

    /** CAVES ceiling range; default {@code [128,256]} (three steps, see the resolver). */
    public static int[] caveCeilingRange() {
        return TuningSupport.integerRange(WORLD_CAVE_CEILING_MIN, 128, WORLD_CAVE_CEILING_MAX, 256,
                64, 512);
    }

    /** SURFACE sea level range; default {@code [0,127]} = the pre-M39 {@code nextInt(128)}. */
    public static int[] seaLevelRange() {
        return TuningSupport.integerRange(WORLD_SEA_LEVEL_MIN, 0, WORLD_SEA_LEVEL_MAX, 127,
                -64, 319);
    }

    /** M39 DEFAULT CHANGE ({@code true}): floating island bodies may generate below y=0. */
    public static boolean floatingDropToMinY() {
        return TuningSupport.flag(WORLD_FLOATING_DROP, true);
    }

    // ---------------------------------------------------------------------------------------
    // feature.* getters
    // ---------------------------------------------------------------------------------------

    /** Per-biome 20w14 draw count range; default {@code [32,32]}. */
    public static int[] featureCountRange() {
        return TuningSupport.integerRange(FEATURE_COUNT_MIN, 32, FEATURE_COUNT_MAX, 32, 0, 128);
    }

    /** Decoration step count a draw may pick; default 8. */
    public static int featureStepCount() {
        return TuningSupport.integer(FEATURE_STEP_COUNT, 8, 1, 8);
    }

    /** 26.3 modern feature count range; default {@code [2,4]}. */
    public static int[] modernFeatureCountRange() {
        return TuningSupport.integerRange(FEATURE_MODERN_COUNT_MIN, 2, FEATURE_MODERN_COUNT_MAX, 4,
                0, 23);
    }

    public static boolean balanceFamilies() {
        return TuningSupport.flag(FEATURE_BALANCE, true);
    }

    public static boolean variableShapes() { return TuningSupport.flag(VARIABLE_SHAPES, true); }
    public static boolean wildForms() { return TuningSupport.flag(WILD_FORMS, true); }
    public static int floatingFieldPercent() {
        return TuningSupport.integer(FLOATING_FIELD_PERCENT, 40, 0, 100);
    }
    public static boolean megaNature() { return TuningSupport.flag(MEGA_NATURE, true); }

    public static boolean skyForms() {
        return TuningSupport.flag(SKY_FORMS, true);
    }

    public static int featureWeightStructure() {
        return TuningSupport.integer(FEATURE_WEIGHT_STRUCTURE, 1, 0, 1000);
    }

    public static int featureWeightEmpty() {
        return TuningSupport.integer(FEATURE_WEIGHT_EMPTY, 1, 0, 1000);
    }

    public static int featureWeightShape() {
        return TuningSupport.integer(FEATURE_WEIGHT_SHAPE, 1, 0, 1000);
    }

    public static int featureWeightOther() {
        return TuningSupport.integer(FEATURE_WEIGHT_OTHER, 1, 0, 1000);
    }

    /** True when at least one feature-index category weight differs from the uniform default 1. */
    public static boolean featureWeightsActive() {
        return featureWeightStructure() != 1 || featureWeightEmpty() != 1
                || featureWeightShape() != 1 || featureWeightOther() != 1;
    }

    // ---------------------------------------------------------------------------------------
    // feature index remap (M39: post-draw, deterministic, RNG order unchanged)
    // ---------------------------------------------------------------------------------------

    /** 20w14's {@code Registry.FEATURE} size (the draw bound; the 75 index semantics do not change). */
    public static final int FEATURE_POOL_SIZE = 75;

    /** Last index of the 17 structure-feature entries (0..16 are 1.16 Feature.StructureFeature). */
    public static final int STRUCTURE_FEATURE_LAST_INDEX = 16;

    /** The explicit no-op entry (1.16 index 17). */
    public static final int NO_OP_INDEX = 17;

    /** The {@code shape} entry: 1.16 index 73 (built by {@code MiscGroup}). */
    public static final int SHAPE_INDEX = 73;

    /** First regular (non structure/no-op/shape) index. */
    public static final int OTHER_FIRST_INDEX = 18;

    /** Number of "other" indices: 75 - 18 = 57, minus the shape index = 56. */
    public static final int OTHER_INDEX_COUNT = 56;

    /**
     * Deterministically remaps one already-drawn 1.16 feature index through the configured
     * category weights (M39 {@code feature.weight.*}).
     *
     * <p>Called <b>after</b> the {@code nextInt(75)} draw: the RNG stream is not touched, so the
     * decorator draw, the child draws and the per-biome determinism are exactly as before. When all
     * four weights are 1 (the default) the function is the identity, which is why the default config
     * reproduces the pre-M39 content bit for bit. The second draw justifies changing the mapping:
     * without weights the original index is kept, with weights the category is chosen by a separate
     * SplitMix64 stream and a representative index of that category replaces the original one.
     *
     * @param index the drawn 1.16 feature index ({@code 0..74})
     * @param salt  a per-draw deterministic 64-bit salt ({@code mix64(biome, draw, depth)})
     * @return the effective index ({@code 0..74})
     */
    public static int remapFeatureIndex(int index, long salt) {
        if (!featureWeightsActive()) {
            return index;
        }
        int structure = featureWeightStructure();
        int empty = featureWeightEmpty();
        int shape = featureWeightShape();
        int other = featureWeightOther();
        long total = 17L * structure + (long) empty + shape + OTHER_INDEX_COUNT * (long) other;
        if (total <= 0L) {
            return index;
        }
        double roll = ((Seeds.mix64(salt) >>> 11) * 0x1.0p-53) * total;
        long bucket = (long) roll;
        if (bucket < 17L * structure) {
            return (int) Math.floorMod(Seeds.mix64(salt ^ 0x5354_5255_4354L), 17L);
        }
        bucket -= 17L * structure;
        if (bucket < empty) {
            return NO_OP_INDEX;
        }
        bucket -= empty;
        if (bucket < shape) {
            return SHAPE_INDEX;
        }
        int k = (int) Math.floorMod(Seeds.mix64(salt ^ 0x4F54_4845_5249L), OTHER_INDEX_COUNT);
        // "other" indices are 18..72 and 74 (73 is the shape index).
        return k < SHAPE_INDEX - OTHER_FIRST_INDEX ? OTHER_FIRST_INDEX + k : SHAPE_INDEX + 1;
    }

    // ---------------------------------------------------------------------------------------
    // structure.* getters (consumption is the structure side; see the M39 report)
    // ---------------------------------------------------------------------------------------

    public static int[] structureCountRange() {
        return TuningSupport.integerRange(STRUCTURE_COUNT_MIN, 0, STRUCTURE_COUNT_MAX, 4, 0, 16);
    }

    public static int[] structureAllCountRange() {
        return TuningSupport.integerRange(STRUCTURE_ALL_COUNT_MIN, 0, STRUCTURE_ALL_COUNT_MAX, 6,
                0, 22);
    }

    public static int[] structureModernCountRange() {
        return TuningSupport.integerRange(STRUCTURE_MODERN_COUNT_MIN, 0, STRUCTURE_MODERN_COUNT_MAX,
                2, 0, 6);
    }

    /** The configured named structure weights, {@code name -> weight} (all default 1). */
    public static java.util.Map<String, Integer> structureWeights() {
        java.util.Map<String, Integer> weights = new java.util.LinkedHashMap<>();
        for (String name : STRUCTURE_WEIGHTS) {
            weights.put(name, TuningSupport.integer(STRUCTURE_WEIGHT_PREFIX + name, 1, 0, 1000));
        }
        return java.util.Collections.unmodifiableMap(weights);
    }

    /** True when any named structure weight differs from 1 (uniform). */
    public static boolean structureWeightsActive() {
        return structureWeights().values().stream().anyMatch(weight -> weight != 1);
    }

    // ---------------------------------------------------------------------------------------
    // shape.* getters
    // ---------------------------------------------------------------------------------------

    /** Shape radius window; default {@code [1,15]}. */
    public static int[] shapeRadiusRange() {
        return TuningSupport.integerRange(SHAPE_RADIUS_MIN, 1, SHAPE_RADIUS_MAX, 15, 1, 32);
    }

    /** Root shape draws per biome; default {@code [-1,-1]} = no intervention. */
    public static int[] shapeCountRange() {
        return TuningSupport.integerRange(SHAPE_COUNT_MIN, -1, SHAPE_COUNT_MAX, -1, -1, 256);
    }

    // ---------------------------------------------------------------------------------------
    // biome.* getters
    // ---------------------------------------------------------------------------------------

    public static int[] biomeCountRange() {
        return TuningSupport.integerRange(BIOME_COUNT_MIN, 0, BIOME_COUNT_MAX, 12, 0, 32);
    }

    public static int[] modernBiomeCountRange() {
        return TuningSupport.integerRange(BIOME_MODERN_COUNT_MIN, 1, BIOME_MODERN_COUNT_MAX, 3,
                0, 14);
    }

    /** Climate cell size in blocks; default {@code [1024,1024]}. */
    public static int[] biomeSizeRange() {
        return TuningSupport.integerRange(BIOME_SIZE_MIN, 1024, BIOME_SIZE_MAX, 1024, 64, 16384);
    }

    /**
     * The climate octave of a cell size in blocks: {@code -round(log2(size/4))}.
     *
     * <p>{@code 1024 -> -8}, which is exactly the pre-M39 {@code CLIMATE_FIRST_OCTAVE}; the altitude
     * field is one octave coarser ({@code -9}), mirroring the original's two ranges.
     */
    public static int climateFirstOctaveFor(int sizeBlocks) {
        int size = Math.max(64, sizeBlocks);
        int octave = (int) Math.round(Math.log(size / 4.0D) / Math.log(2.0D));
        return -Math.max(1, Math.min(16, octave));
    }

    // ---------------------------------------------------------------------------------------
    // linePlane.* getters
    // ---------------------------------------------------------------------------------------

    /** M39 DEFAULT CHANGE ({@code true}): line/plane dimensions get normal decoration. */
    public static boolean linePlaneDecoration() {
        return TuningSupport.flag(LINE_PLANE_DECORATION, true);
    }

    /** M39 DEFAULT CHANGE ({@code true}): geometry material chosen per biome. */
    public static boolean linePlaneBiomeMaterials() {
        return TuningSupport.flag(LINE_PLANE_BIOME_MATERIALS, true);
    }

    public static int[] linePlaneFamilies() {
        return TuningSupport.integerRange(LINE_PLANE_FAMILIES_MIN, 8, LINE_PLANE_FAMILIES_MAX, 24,
                1, 64);
    }

    public static int[] linePlanePlaneFamilies() {
        return TuningSupport.integerRange(LINE_PLANE_PLANE_FAMILIES_MIN, 2,
                LINE_PLANE_PLANE_FAMILIES_MAX, 4, 0, 16);
    }

    public static int[] linePlaneFloorSpacing() {
        return TuningSupport.integerRange(LINE_PLANE_FLOOR_SPACING_MIN, 128,
                LINE_PLANE_FLOOR_SPACING_MAX, 256, 16, 2048);
    }

    public static int[] linePlanePlaneSpacing() {
        return TuningSupport.integerRange(LINE_PLANE_PLANE_SPACING_MIN, 192,
                LINE_PLANE_PLANE_SPACING_MAX, 384, 16, 2048);
    }

    public static int[] linePlaneLineSpacing() {
        return TuningSupport.integerRange(LINE_PLANE_LINE_SPACING_MIN, 48,
                LINE_PLANE_LINE_SPACING_MAX, 128, 16, 1024);
    }

    /** Minimum |normal.y| of a tilted plane in 1/1000 (default 400 = 0.40). */
    public static int linePlaneMinPlaneNy() {
        return TuningSupport.integer(LINE_PLANE_MIN_PLANE_NY, 400, 0, 1000);
    }

    public static int linePlaneBlocksPerChunk() {
        return TuningSupport.integer(LINE_PLANE_BLOCKS_PER_CHUNK, 4096, 256, 16384);
    }

    public static boolean linePlaneVerticalPlanes() {
        return TuningSupport.flag(LINE_PLANE_VERTICAL_PLANES, false);
    }

    public static boolean linePlaneY0Line() {
        return TuningSupport.flag(LINE_PLANE_Y0_LINE, false);
    }

    // ---------------------------------------------------------------------------------------
    // noodle.* getters
    // ---------------------------------------------------------------------------------------

    public static int noodleSeaLevel() {
        return TuningSupport.integer(NOODLE_SEA_LEVEL, -55, -512, 319);
    }

    /** Noodle razor threshold in 1/1e6 (default 20000 = the pre-M39 0.02). */
    public static int noodleThreshold() {
        return TuningSupport.integer(NOODLE_THRESHOLD, 20_000, 0, 1_000_000);
    }

    /**
     * M40 DEFAULT CHANGE ({@code true}): a noodle dimension paints a per-biome random surface.
     *
     * <p>{@code false} restores the pack's fixed {@code minecraft:overworld} material rule
     * (grass/dirt/stone) for A/B testing. Old dimensions are not affected either way: their
     * {@link ResolvedPlan} records the value they were generated with.
     */
    public static boolean noodleRandomSurface() {
        return TuningSupport.flag(NOODLE_RANDOM_SURFACE, true);
    }

    // ---------------------------------------------------------------------------------------
    // deterministic range pick (shared by the resolver)
    // ---------------------------------------------------------------------------------------

    /** Salt of the per-dimension world-shape (min_y/height) draw. */
    public static final long WORLD_SHAPE_SALT = 0x574F_524C_4450_494EL; // "WORLDPIN"

    /** Salt of the per-dimension sea-level draw. */
    public static final long SEA_LEVEL_SALT = 0x5345_414C_4555_454EL; // "SEALEVEL"

    /** Salt of the per-dimension biome-size draw. */
    public static final long BIOME_SIZE_SALT = 0x4249_4F4D_4553_5A45L; // "BIOMESZE"

    /** Salt of the per-dimension feature-count draw. */
    public static final long FEATURE_COUNT_SALT = 0x4645_4154_5552_4543L; // "FEATURE"

    /**
     * One deterministic value of a {@code [min,max]} range for a dimension id / seed.
     *
     * <p>A degenerate range returns its single value, so {@code [1024,1024]}, {@code [-64,-64]} and
     * {@code [32,32]} are constants and the pre-M39 mapping is reproduced exactly.
     */
    public static int pick(int[] range, long seed, long salt) {
        int min = range[0];
        int max = range[1];
        if (min == max) {
            return min;
        }
        long span = (long) max - (long) min + 1L;
        return min + (int) Math.floorMod(Seeds.mix64(seed ^ salt), span);
    }
}
