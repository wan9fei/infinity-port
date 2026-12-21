package net.jhjack.infinity.worldgen.random;

import java.util.List;

/**
 * The immutable, serialisable <b>world plan</b> of one random dimension id (M39).
 *
 * <h2>Why this exists</h2>
 *
 * <p>Before M39 every kind/preset/height decision of a {@code infinity:dim_<id>} was a pure function
 * of the id (and of the config at build time). Configuring weights or world heights therefore
 * changed what an <b>already visited</b> dimension would look like: new chunks next to old chunks
 * would use a different preset, sea level or dimension type. 26.3's {@code DimensionType} is a
 * syncable registry entry, so a type that changes across sessions is a corrupted save.
 *
 * <p>The plan fixes that: it is computed once, when the dimension is first built, written into
 * {@code <world>/infinity/dimensions.json} ({@code InfinityStore} v3) and from then on it is the
 * authority for the dimension. Config changes only affect ids whose plan was never recorded
 * (unvisited dimensions), unless {@code plan.forceRerollExisting=true} is set deliberately.
 *
 * <p>The record is deliberately <b>registry-free</b>: it only stores choices (kind flags, height
 * numbers, curated feature/biome ids), never holders or block states, so it can be unit tested and
 * serialised by the hand-rolled JSON of {@code InfinityStore}.
 *
 * <h2>Identity contract</h2>
 *
 * <p>Under the default configuration {@link ResolvedPlanResolver#legacy(net.jhjack.infinity.core.DimensionSpec)}
 * fills every field exactly like the pre-M39 code did: the same kind coins, the same
 * {@code -64}/{@code 384} box, the same 32 features and the same modern biome suffix. The M39
 * identity tests compare the plan field by field against the still-public predicate functions.
 */
public record ResolvedPlan(
        /** Rule version; bumped when a resolver rule changes (diagnostics only). */
        int planVersion,
        /** Kind family: 0 = surface, 1 = caves (nether preset), 2 = floating (M39 weighted may override). */
        int generatorType,
        /** Noodle kind ({@code NoodleDimensions}). */
        boolean noodle,
        /** Line/plane kind ({@code LinePlaneDimensions}). */
        boolean linePlane,
        /** Void router coin. */
        boolean voidPreset,
        /** Flat router coin. */
        boolean flatPreset,
        /** Amplified overworld preset coin (surface only). */
        boolean amplified,
        /** Lush surface/decoration coin. */
        boolean lush,
        /** Single-biome reduction coin. */
        boolean singleBiome,
        /** Sky-islands style (floating only): true = floating_islands, false = end. */
        boolean skyIslands,
        /** Overworld-shaped dimension type box (noodle/lineplane/not floating). */
        boolean overworldShape,
        /** Caves ceiling (128/192/256 by default). */
        int caveCeiling,
        /** Dimension type / noise min_y. */
        int minY,
        /** Dimension type / noise height. */
        int height,
        /** Dimension type logical height. */
        int logicalHeight,
        /** Surface sea level; {@code -1} means "use the preset's own sea level". */
        int surfaceSeaLevel,
        /** M39: allow floating island bodies below y=0 (default true, see {@link PlanTuning}). */
        boolean dropToMinY,
        /** Climate scale in blocks; 1024 = the pre-M39 octave range. */
        int biomeSizeBlocks,
        /** Effective per-biome 20w14 feature draw count (32 = 20w14). */
        int featureCount,
        /** Line/plane decoration switch (M39 opt-in; default true, see {@link PlanTuning}). */
        boolean linePlaneDecoration,
        /** Line/plane per-biome material switch (consumed by the lineplane geometry side). */
        boolean linePlaneBiomeMaterials,
        /** Curated 26.3 placed-feature ids of this dimension (bare ids like {@code amethyst_geode}). */
        List<String> modernFeatures,
        /** 26.3-only biome keys appended to the climate table ({@code minecraft:cherry_grove}). */
        List<String> modernBiomes,
        /**
         * M40: whether a noodle dimension paints a per-biome random 20w14 surface ({@code true}) or
         * keeps the noodle pack's fixed overworld material rule ({@code false}, the pre-M40 look).
         *
         * <p>Only meaningful for {@link #noodle()} plans. A plan written before M40 has no such
         * field and loads as {@code false} ({@code InfinityStore}), so an already generated noodle
         * dimension keeps its grass/stone surface and gets no seam against its old chunks.
         */
        boolean noodleRandomSurface,
        /**
         * M40: whether this dimension is the packed-void sample kind: the terrain is the void router
         * (air) and the dimension's <b>only</b> structure is one type repeated vertically from
         * {@code minY + packed.heightMargin} to {@code maxY - packed.heightMargin}.
         *
         * <p>A packed dimension also records {@code voidPreset=true} (the terrain is the existing
         * void branch), so the flag only adds "register exactly this one structure and skip every
         * per-biome wrapper". A plan written before M40 has no such field and loads as {@code false}.
         */
        boolean packedVoid,
        /**
         * M40: the one structure type of a packed dimension ({@code ""} = none selected / not
         * packed). It is the only piece of packed state that <b>must</b> be persisted: the chunk NBT
         * references the structure key {@code infinity:packed_<dimId>_<path>}, and the path is
         * derived from this id, so a config change of the pool must not rename an old dimension's
         * structure. The stacking knobs (copies/overlap/margin) are deliberately configuration and
         * not persisted (they only affect newly generated chunks, like every other worldgen knob).
         */
        String packedStructureId,
        /** Optional named terrain, blank in pre-0.1.5 saves and for all original templates. */
        String terrainVariant,
        /** Persist the layout so old cities keep meeting their foundations at chunk borders. */
        boolean randomizedDistricts) {

    public ResolvedPlan {
        modernFeatures = List.copyOf(modernFeatures);
        modernBiomes = List.copyOf(modernBiomes);
        packedStructureId = packedStructureId == null ? "" : packedStructureId;
        if (!SampleDimensions.hasRandomPalette(terrainVariant)) terrainVariant = "";
        randomizedDistricts &= SampleDimensions.MEGASTRUCTURE.equals(terrainVariant);
    }

    public ResolvedPlan(int planVersion, int generatorType, boolean noodle, boolean linePlane,
                        boolean voidPreset, boolean flatPreset, boolean amplified, boolean lush,
                        boolean singleBiome, boolean skyIslands, boolean overworldShape, int caveCeiling,
                        int minY, int height, int logicalHeight, int surfaceSeaLevel, boolean dropToMinY,
                        int biomeSizeBlocks, int featureCount, boolean linePlaneDecoration,
                        boolean linePlaneBiomeMaterials, List<String> modernFeatures, List<String> modernBiomes,
                        boolean noodleRandomSurface, boolean packedVoid, String packedStructureId) {
        this(planVersion, generatorType, noodle, linePlane, voidPreset, flatPreset, amplified, lush,
                singleBiome, skyIslands, overworldShape, caveCeiling, minY, height, logicalHeight,
                surfaceSeaLevel, dropToMinY, biomeSizeBlocks, featureCount, linePlaneDecoration,
                linePlaneBiomeMaterials, modernFeatures, modernBiomes, noodleRandomSurface, packedVoid,
                packedStructureId, "", false);
    }

    public boolean inverted() { return SampleDimensions.INVERTED.equals(terrainVariant); }
    public boolean megastructure() { return SampleDimensions.MEGASTRUCTURE.equals(terrainVariant); }

    /** Both variants use surface biomes, features and climate. The type bounds and density router must agree. */
    public ResolvedPlan withTerrain(String variant, int bottom, int size) {
        // A tour may be built from an ID whose ordinary weighted plan is itself a random city.
        return withTerrain(variant, bottom, size, false);
    }

    ResolvedPlan withTerrain(String variant, int bottom, int size, boolean randomize) {
        if (!SampleDimensions.hasRandomPalette(variant)) throw new IllegalArgumentException(variant);
        int sea = SampleDimensions.MEGASTRUCTURE.equals(variant)
                ? bottom + (size == CityDistrict.HEIGHT ? size * 3 / 16 : size * 7 / 25)
                : Math.clamp(63, bottom + 1, bottom + size - 1);
        return new ResolvedPlan(planVersion, net.jhjack.infinity.core.DimensionSpec.GENERATOR_SURFACE,
                false, false, false, false, false, false, singleBiome, false, true, 128,
                bottom, size, size, sea, false, biomeSizeBlocks, featureCount, linePlaneDecoration,
                linePlaneBiomeMaterials, modernFeatures, modernBiomes, false, false, "", variant, randomize);
    }

    /**
     * The pre-M40 23-argument form, kept so the many existing call sites do not have to change.
     *
     * <p>{@link #noodleRandomSurface} defaults to {@code false}, which is exactly the historical
     * (overworld material rule) value a plan written before M40 parses to.
     */
    public ResolvedPlan(int planVersion, int generatorType, boolean noodle, boolean linePlane,
                        boolean voidPreset, boolean flatPreset, boolean amplified, boolean lush,
                        boolean singleBiome, boolean skyIslands, boolean overworldShape, int caveCeiling,
                        int minY, int height, int logicalHeight, int surfaceSeaLevel, boolean dropToMinY,
                        int biomeSizeBlocks, int featureCount, boolean linePlaneDecoration,
                        boolean linePlaneBiomeMaterials, List<String> modernFeatures,
                        List<String> modernBiomes) {
        this(planVersion, generatorType, noodle, linePlane, voidPreset, flatPreset, amplified, lush,
                singleBiome, skyIslands, overworldShape, caveCeiling, minY, height, logicalHeight,
                surfaceSeaLevel, dropToMinY, biomeSizeBlocks, featureCount, linePlaneDecoration,
                linePlaneBiomeMaterials, modernFeatures, modernBiomes, false, false, "");
    }

    /**
     * The M40 noodle-surface 24-argument form: the M39 field set plus {@code noodleRandomSurface}.
     *
     * <p>Kept so a plan of the noodle-surface wave (and the M40 tests written against it) compiles
     * unchanged; {@code packedVoid}/{@code packedStructureId} default to {@code false}/{@code ""},
     * which is exactly what a pre-packed plan parses to.
     */
    public ResolvedPlan(int planVersion, int generatorType, boolean noodle, boolean linePlane,
                        boolean voidPreset, boolean flatPreset, boolean amplified, boolean lush,
                        boolean singleBiome, boolean skyIslands, boolean overworldShape, int caveCeiling,
                        int minY, int height, int logicalHeight, int surfaceSeaLevel, boolean dropToMinY,
                        int biomeSizeBlocks, int featureCount, boolean linePlaneDecoration,
                        boolean linePlaneBiomeMaterials, List<String> modernFeatures,
                        List<String> modernBiomes, boolean noodleRandomSurface) {
        this(planVersion, generatorType, noodle, linePlane, voidPreset, flatPreset, amplified, lush,
                singleBiome, skyIslands, overworldShape, caveCeiling, minY, height, logicalHeight,
                surfaceSeaLevel, dropToMinY, biomeSizeBlocks, featureCount, linePlaneDecoration,
                linePlaneBiomeMaterials, modernFeatures, modernBiomes, noodleRandomSurface, false, "");
    }

    /**
     * Rule version of the M39 resolver.
     *
     * <p>Deliberately kept at {@code 1} in M40: the resolver gained a new kind rule (the packed
     * bucket), but under the default configuration (<b>every</b> existing id maps exactly like
     * before) and {@code planVersion} is a diagnostics-only field. Bumping it would churn every
     * persisted plan's {@code "v"} byte and every dump/golden tool asserting the constant, without
     * any behavioural gain. The M40 fields are additive and their absence parses to "not packed".
     */
    public static final int VERSION = 1;

    /** True when the dimension is the noodle kind (terrain graph replaced by the noodle pack). */
    public boolean isNoodle() {
        return noodle;
    }

    /** True when the dimension is the line/plane kind. */
    public boolean isLinePlane() {
        return linePlane;
    }

    /**
     * M40: true when this dimension is the packed-void sample kind: air terrain whose single
     * structure type repeats vertically over the whole build height.
     */
    public boolean isPacked() {
        return packedVoid;
    }

    /**
     * The effective preset family of the plan: noodle/lineplane report their own names, void/flat
     * override the preset style, amplified is the overworld amplified preset. M40: {@code packed}
     * wins over {@code void} (a packed dimension's terrain *is* void, but its style is its own).
     */
    public String styleName() {
        if (!terrainVariant.isEmpty()) return terrainVariant;
        if (packedVoid) {
            return "packed";
        }
        if (noodle) {
            return NoodleDimensions.PRESET_NAME;
        }
        if (linePlane) {
            return LinePlaneDimensions.PRESET_NAME;
        }
        if (voidPreset) {
            return "void";
        }
        if (flatPreset) {
            return "flat";
        }
        if (amplified) {
            return "amplified";
        }
        return presetName();
    }

    /** The underlying noise preset name (void/flat keep their base preset, like the old code). */
    public String presetName() {
        if (amplified) {
            return "amplified";
        }
        return switch (generatorType) {
            case 1 -> "nether";
            case 2 -> skyIslands ? "floating_islands" : "end";
            default -> "overworld";
        };
    }

    /** The plan with a different floating `dropToMinY` decision (used by the legacy migration path). */
    public ResolvedPlan withDropToMinY(boolean value) {
        if (value == this.dropToMinY) {
            return this;
        }
        return new ResolvedPlan(planVersion, generatorType, noodle, linePlane, voidPreset, flatPreset,
                amplified, lush, singleBiome, skyIslands, overworldShape, caveCeiling, minY, height,
                logicalHeight, surfaceSeaLevel, value, biomeSizeBlocks, featureCount,
                linePlaneDecoration, linePlaneBiomeMaterials, modernFeatures, modernBiomes,
                noodleRandomSurface, packedVoid, packedStructureId, terrainVariant, randomizedDistricts);
    }

    /**
     * The same plan with different content switches; used when M39 changes the default of a content
     * knob (the old dimensions keep the old default).
     */
    public ResolvedPlan withContentSwitches(boolean linePlaneDecor, boolean linePlaneMaterials) {
        if (linePlaneDecor == this.linePlaneDecoration
                && linePlaneMaterials == this.linePlaneBiomeMaterials) {
            return this;
        }
        return new ResolvedPlan(planVersion, generatorType, noodle, linePlane, voidPreset, flatPreset,
                amplified, lush, singleBiome, skyIslands, overworldShape, caveCeiling, minY, height,
                logicalHeight, surfaceSeaLevel, dropToMinY, biomeSizeBlocks, featureCount,
                linePlaneDecor, linePlaneMaterials, modernFeatures, modernBiomes,
                noodleRandomSurface, packedVoid, packedStructureId, terrainVariant, randomizedDistricts);
    }

    /** A stable multi-line description for {@code /infinity info} and the {@code [plans]} log. */
    public String describe() {
        return "kind=" + styleName()
                + " preset=" + presetName()
                + " type=" + generatorType
                + " planVersion=" + planVersion
                + " minY=" + minY
                + " height=" + height
                + " logicalHeight=" + logicalHeight
                + " ceiling=" + caveCeiling
                + " seaLevel=" + surfaceSeaLevel
                + " dropToMinY=" + dropToMinY
                + " biomeSize=" + biomeSizeBlocks
                + " featureCount=" + featureCount
                + " modern=[" + String.join(",", modernFeatures) + "]"
                + " modernBiomes=[" + String.join(",", modernBiomes) + "]"
                + " linePlaneDecoration=" + linePlaneDecoration
                + " linePlaneBiomeMaterials=" + linePlaneBiomeMaterials
                + " noodle=" + noodle
                + " noodleRandomSurface=" + noodleRandomSurface
                + " linePlane=" + linePlane
                + " void=" + voidPreset
                + " packed=" + packedVoid
                + " packedStructure=" + (packedStructureId.isEmpty() ? "-" : packedStructureId)
                + " flat=" + flatPreset
                + " amplified=" + amplified
                + " lush=" + lush
                + " singleBiome=" + singleBiome
                + " skyIslands=" + skyIslands;
    }
}
