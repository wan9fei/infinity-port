package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.worldgen.structure.PackedMath;
import net.jhjack.infinity.worldgen.structure.PackedTuning;

/**
 * Turns a {@link DimensionSpec} into the persisted {@link ResolvedPlan} of one dimension (M39).
 *
 * <h2>Three sources, one priority</h2>
 *
 * <ol>
 *   <li><b>PERSISTED</b>: the id has a plan in {@code InfinityStore} v3. That plan is used
 *       <b>unconditionally</b> (unless {@code plan.forceRerollExisting=true}), so a config change
 *       never re-shapes an already visited dimension.</li>
 *   <li><b>LEGACY</b>: an id of a pre-M39 save ({@code dimensions.json} v1/v2, no plan). It is
 *       resolved with the <b>pre-M39 defaults</b> ({@link #legacyHistorical}), not with the current
 *       config: an old visited dimension must keep the shape it was generated with (this is the
 *       only reason the "historical" resolver is separate from {@link #legacy}).</li>
 *   <li><b>current config</b>: an id that was never visited is resolved with {@link #legacy} (the
 *       default, bit-identical to the pre-M39 predicates) or {@link #weighted} when
 *       {@code plan.mode=weighted}.</li>
 * </ol>
 *
 * <h2>Why {@link #legacy} is bit-identical</h2>
 *
 * <p>It calls the same still-public predicate functions of {@code RandomWorldPlan}
 * ({@code voidDimension}/{@code flatDimension}/{@code amplifiedFor}/{@code singleBiome}/{@code lush}
 * /{@code skyIslands}) and replicates the noodle/line-plane id votes with the same salts and the
 * same {@code mix64} arithmetic. Default config -> same ids -> same kind, same height, same tables.
 * The M39 identity test asserts this field by field for 0..4096 and for the visited ids of the
 * development world.
 *
 * <h2>wtf: new hash for weighted mode</h2>
 *
 * <p>{@code DimensionSpec} only exposes {@code generatorType} (0/1/2), not the original
 * {@code nextInt(3)} 31-bit value, so a true three-way weight cannot reuse the original draw.
 * Weighted mode therefore uses {@link #PLAN_WEIGHT_SALT} and is deliberately <b>not</b> default:
 * switching to it changes the id -> kind mapping for unvisited ids only.
 */
public final class ResolvedPlanResolver {

    private ResolvedPlanResolver() {}

    /** Salt of the weighted mutual draw (ASCII {@code "PLANWEIG"}). */
    public static final long PLAN_WEIGHT_SALT = 0x504C_414E_5745_4947L;

    /** Salt of the weighted amplified second draw. */
    public static final long PLAN_AMPLIFIED_SALT = 0x504C_414E_414D_504CL;

    /** M40: salt of the legacy-mode packed-void id predicate (ASCII {@code "PACKED"}). */
    public static final long PACKED_SALT = 0x5041_434B_4544L;

    /** Where a plan came from; the label is what {@code /infinity info} prints. */
    public enum PlanSource {
        PERSISTED("persisted"),
        LEGACY("legacy"),
        LEGACY_HISTORICAL("legacy"),
        WEIGHTED("weighted");

        private final String label;

        PlanSource(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** True for the two pre-M39-compatible modes. */
        public boolean legacyFamily() {
            return this == LEGACY || this == LEGACY_HISTORICAL;
        }
    }

    /** One resolved plan and where it came from. */
    public record Resolution(ResolvedPlan plan, PlanSource source) {}

    // ---------------------------------------------------------------------------------------
    // Entry points
    // ---------------------------------------------------------------------------------------

    /**
     * The default resolver: the pre-M39 id predicates, but with the <b>current</b> config applied
     * (share/one-in/clamp keys keep the same mapping when they hold their defaults).
     */
    public static ResolvedPlan legacy(DimensionSpec spec) {
        GeneratorSpec generator = GeneratorSpec.from(spec);
        int generatorType = spec.generatorType();
        boolean noodle = noodleKind(spec.id(), PlanTuning.noodleOneIn(),
                InfinityConfig.noodleDimensions());
        // The line-plane predicate always excludes the *raw* noodle vote (NoodleDimensions.vote,
        // denominator 32), not the configured one; see LinePlaneDimensions#vote.
        boolean linePlane = linePlaneKind(spec.id(), PlanTuning.linePlaneOneIn(), true,
                InfinityConfig.linePlaneDimensions());
        boolean voidPreset = RandomWorldPlan.voidDimension(spec);
        boolean flatPreset = !voidPreset && RandomWorldPlan.flatDimension(spec);
        boolean amplified = !voidPreset && !flatPreset && RandomWorldPlan.amplifiedFor(spec);
        // M40: the packed void kind. With the default plan.packed.oneIn=0 the predicate is false and
        // *nothing* below changes, so every existing id keeps its exact pre-M40 plan.
        boolean packedVoid = packedKind(spec.id());
        if (packedVoid) {
            // Packed implies air terrain: reuse the void branch instead of growing a second terrain
            // code path (aquifers off, sea level 0, bedrock/arrival handling all keep working).
            // It is a single kind, so the other kind coins are cleared: a packed id that also
            // matched the noodle/line-plane predicate must not take their `create` path.
            voidPreset = true;
            flatPreset = false;
            amplified = false;
            noodle = false;
            linePlane = false;
        }
        String packedStructureId = packedVoid
                ? PackedMath.structureFor(spec.id(), PackedTuning.structurePool())
                : "";
        boolean singleBiome = RandomWorldPlan.singleBiome(spec);
        boolean lush = RandomWorldPlan.lush(spec);
        boolean skyIslands = generatorType == DimensionSpec.GENERATOR_FLOATING
                && RandomWorldPlan.skyIslands(spec);
        int caveCeiling = generatorType == DimensionSpec.GENERATOR_CAVES
                ? RandomWorldPlan.caveCeiling(spec)
                : 128;
        int[] minYRange = PlanTuning.minYRange();
        int[] heightRange = PlanTuning.heightRange();
        int minY = PlanTuning.pick(minYRange, spec.id(), PlanTuning.WORLD_SHAPE_SALT);
        int height = PlanTuning.pick(heightRange, spec.id(), PlanTuning.WORLD_SHAPE_SALT ^ 0x4845_4947_4854L);
        boolean overworldShape = noodle || linePlane || generatorType != DimensionSpec.GENERATOR_FLOATING;
        int surfaceSeaLevel = generatorType == DimensionSpec.GENERATOR_SURFACE
                ? (lush ? RandomWorldPlan.LUSH_SEA_LEVEL : resolveSeaLevel(spec, generator))
                : -1;
        int biomeSize = PlanTuning.pick(PlanTuning.biomeSizeRange(), spec.biomeSettingsSeed(),
                PlanTuning.BIOME_SIZE_SALT);
        int featureCount = PlanTuning.pick(PlanTuning.featureCountRange(), spec.id(),
                PlanTuning.FEATURE_COUNT_SALT);
        List<String> modern = modernFeatures(spec);
        List<String> modernBiomes = modernBiomes(spec);
        return new ResolvedPlan(ResolvedPlan.VERSION, generatorType, noodle, linePlane, voidPreset,
                flatPreset, amplified, lush, singleBiome, skyIslands, overworldShape, caveCeiling,
                minY, height, height, surfaceSeaLevel, PlanTuning.floatingDropToMinY(), biomeSize,
                featureCount, PlanTuning.linePlaneDecoration(), PlanTuning.linePlaneBiomeMaterials(),
                modern, modernBiomes, PlanTuning.noodleRandomSurface(), packedVoid, packedStructureId);
    }

    /**
     * The pre-M39 defaults, used for the dimensions of a v1/v2 save that have no persisted plan.
     *
     * <p>Identical kind/height/tables to {@link #legacy} under the default config, except the two
     * M39 default changes are kept at their <b>old</b> values: {@code dropToMinY=false} (floating
     * islands stayed above y=0) and {@code linePlane.decoration/biomeMaterials=false} (line/plane
     * dimensions were geometry-only). Fixed constants are used instead of config readers on purpose:
     * a later config file must never re-shape an old world.
     */
    public static ResolvedPlan legacyHistorical(DimensionSpec spec) {
        GeneratorSpec generator = GeneratorSpec.from(spec);
        int generatorType = spec.generatorType();
        boolean noodle = noodleKind(spec.id(), 32, true);
        boolean linePlane = linePlaneKind(spec.id(), 32, true, true);
        boolean voidPreset = !SpecialDimensionIds.isSpecial(spec.id())
                && TerrainTuning.uniform(spec.id(), HistoricalSalts.VOID) < HistoricalSalts.VOID_SHARE;
        boolean flatPreset = !voidPreset && !SpecialDimensionIds.isSpecial(spec.id())
                && TerrainTuning.uniform(spec.id(), HistoricalSalts.FLAT) < HistoricalSalts.FLAT_SHARE;
        boolean amplified = !voidPreset && !flatPreset
                && generatorType == DimensionSpec.GENERATOR_SURFACE
                && TerrainTuning.uniform(spec.id(), HistoricalSalts.AMPLIFIED)
                        < HistoricalSalts.AMPLIFIED_SHARE;
        boolean singleBiome = !SpecialDimensionIds.isSpecial(spec.id())
                && TerrainTuning.uniform(spec.id(), HistoricalSalts.SINGLE_BIOME)
                        < HistoricalSalts.SINGLE_BIOME_SHARE;
        boolean lush = historicalLush(generatorType, spec.generatorSeed());
        boolean skyIslands = generatorType == DimensionSpec.GENERATOR_FLOATING
                && historicalSkyIslands(spec.generatorSeed());
        int caveCeiling = generatorType == DimensionSpec.GENERATOR_CAVES
                ? historicalCaveCeiling(spec.generatorSeed()) : 128;
        boolean overworldShape = noodle || linePlane || generatorType != DimensionSpec.GENERATOR_FLOATING;
        int surfaceSeaLevel = generatorType == DimensionSpec.GENERATOR_SURFACE
                ? (lush ? RandomWorldPlan.LUSH_SEA_LEVEL
                        : RandomWorldPlan.clampSeaLevel(generator.seaLevel()))
                : -1;
        return new ResolvedPlan(ResolvedPlan.VERSION, generatorType, noodle, linePlane, voidPreset,
                flatPreset, amplified, lush, singleBiome, skyIslands, overworldShape, caveCeiling,
                -64, 384, 384, surfaceSeaLevel, false, 1024, 32,
                false, false, RandomWorldPlan.modernFeatureIdsLegacy(spec.generatorSeed()),
                modernBiomeIds(RandomWorldPlan.modernBiomeKeysLegacy(spec.generatorSeed())),
                // M40: a pre-M40 world always generated the noodle kind with the pack's fixed
                // overworld material rule, so the historical plan keeps that (no surface seam).
                // It also never generated a packed dimension: the kind did not exist, and a later
                // config must never turn an old visited id into one.
                false, false, "");
    }

    /**
     * The opt-in weighted resolver ({@code plan.mode=weighted}).
     *
     * <p>Two shapes:
     *
     * <ul>
     *   <li><b>five-way</b> (default, while {@code plan.weight.noodle/linePlane} are {@code -1}):
     *       one normalised draw from {@code {surface, caves, floating, void, flat}} (new hash, so
     *       the id -&gt; kind mapping differs from legacy), then — only after a SURFACE draw — the
     *       amplified second coin; noodle and line/plane keep their pre-M39 id predicates;</li>
     *   <li><b>seven-way</b> (M39b, used when BOTH {@code plan.weight.noodle} and
     *       {@code plan.weight.linePlane} are configured {@code 0..1000}): the two kinds join the
     *       same normalised draw, so a config can express an exact ratio such as
     *       {@code surface(+amplified) : caves : floating : noodle : void : linePlane} =
     *       {@code wSurface : wCaves : wFloating : wNoodle : wVoid : wLinePlane}. The id predicates
     *       are not applied in this mode.</li>
     * </ul>
     *
     * <p>Lush/single-biome stay independent data coins (they never enter the mutual draw), exactly
     * like the report's §4.3 design; the sky-islands coin, cave ceiling and box come from the same
     * config-based helpers as the legacy resolver.
     */
    public static ResolvedPlan weighted(DimensionSpec spec) {
        GeneratorSpec generator = GeneratorSpec.from(spec);
        boolean sevenWay = PlanTuning.weightedKindDraw();
        boolean noodle;
        boolean linePlane;
        boolean packedVoid = false;
        int generatorType = spec.generatorType();
        boolean voidPreset = false;
        boolean flatPreset = false;
        boolean amplified = false;
        if (sevenWay) {
            // M39b: seven-way normalised draw. Order: surface, caves, floating, void, flat,
            // noodle, line/plane — the last two are what a config with exact ratios wants to see.
            // M40: the packed bucket is appended AFTER the last one (see packedStart below), so a
            // zero packed weight leaves every threshold and therefore every id mapping unchanged.
            noodle = false;
            linePlane = false;
            int[] weights = {PlanTuning.weightSurface(), PlanTuning.weightCaves(),
                    PlanTuning.weightFloating(), PlanTuning.weightVoid(), PlanTuning.weightFlat(),
                    PlanTuning.weightNoodle(), PlanTuning.weightLinePlane(), PlanTuning.weightPacked()};
            int total = 0;
            for (int weight : weights) {
                total += weight;
            }
            int packedStart = total - weights[weights.length - 1];
            if (total > 0) {
                long bucket = (long) (TerrainTuning.uniform(spec.id(), PLAN_WEIGHT_SALT) * total);
                // The packed bucket is always checked FIRST (it is the last one, so ">= start" is
                // exact); the legacy thresholds below stay byte-identical to the pre-M40 chain.
                if (bucket >= packedStart) {
                    packedVoid = true;
                    voidPreset = true;
                    flatPreset = false;
                    amplified = false;
                } else if (bucket < weights[0]) {
                    generatorType = DimensionSpec.GENERATOR_SURFACE;
                } else if (bucket < weights[0] + weights[1]) {
                    generatorType = DimensionSpec.GENERATOR_CAVES;
                } else if (bucket < weights[0] + weights[1] + weights[2]) {
                    generatorType = DimensionSpec.GENERATOR_FLOATING;
                } else if (bucket < weights[0] + weights[1] + weights[2] + weights[3]) {
                    voidPreset = true;
                } else if (bucket < weights[0] + weights[1] + weights[2] + weights[3]
                        + weights[4]) {
                    flatPreset = true;
                } else if (bucket < weights[0] + weights[1] + weights[2] + weights[3]
                        + weights[4] + weights[5]) {
                    noodle = true;
                } else {
                    linePlane = true;
                }
            }
        } else {
            // Pre-M39 predicate path, unchanged. M40: the packed bucket is appended after flat.
            noodle = noodleKind(spec.id(), PlanTuning.noodleOneIn(),
                    InfinityConfig.noodleDimensions());
            linePlane = linePlaneKind(spec.id(), PlanTuning.linePlaneOneIn(), true,
                    InfinityConfig.linePlaneDimensions());
            int[] weights = {PlanTuning.weightSurface(), PlanTuning.weightCaves(),
                    PlanTuning.weightFloating(), PlanTuning.weightVoid(), PlanTuning.weightFlat(),
                    PlanTuning.weightPacked()};
            int total = 0;
            for (int weight : weights) {
                total += weight;
            }
            int packedStart = total - weights[weights.length - 1];
            if (total > 0) {
                long bucket = (long) (TerrainTuning.uniform(spec.id(), PLAN_WEIGHT_SALT) * total);
                if (bucket >= packedStart) {
                    packedVoid = true;
                    voidPreset = true;
                    flatPreset = false;
                    amplified = false;
                    noodle = false;
                    linePlane = false;
                } else if (bucket < weights[0]) {
                    generatorType = DimensionSpec.GENERATOR_SURFACE;
                } else if (bucket < weights[0] + weights[1]) {
                    generatorType = DimensionSpec.GENERATOR_CAVES;
                } else if (bucket < weights[0] + weights[1] + weights[2]) {
                    generatorType = DimensionSpec.GENERATOR_FLOATING;
                } else if (bucket < weights[0] + weights[1] + weights[2] + weights[3]) {
                    voidPreset = true;
                } else {
                    flatPreset = true;
                }
            }
        }
        if (generatorType == DimensionSpec.GENERATOR_SURFACE && !voidPreset && !flatPreset
                && !noodle && !linePlane && !packedVoid) {
            amplified = TerrainTuning.uniform(spec.id(), PLAN_AMPLIFIED_SALT) < PlanTuning.amplifiedShare();
        }
        String packedStructureId = packedVoid
                ? PackedMath.structureFor(spec.id(), PackedTuning.structurePool())
                : "";
        boolean singleBiome = RandomWorldPlan.singleBiome(spec);
        boolean lush = generatorType == DimensionSpec.GENERATOR_SURFACE
                ? lushCoin(spec.generatorSeed(), PlanTuning.lushSurfaceOneIn())
                : generatorType == DimensionSpec.GENERATOR_FLOATING
                        ? lushCoin(spec.generatorSeed(), PlanTuning.lushFloatingOneIn())
                        : false;
        boolean skyIslands = generatorType == DimensionSpec.GENERATOR_FLOATING
                && planSkyIslands(spec.generatorSeed());
        int caveCeiling = generatorType == DimensionSpec.GENERATOR_CAVES
                ? caveCeiling(spec.generatorSeed()) : 128;
        int[] minYRange = PlanTuning.minYRange();
        int[] heightRange = PlanTuning.heightRange();
        int minY = PlanTuning.pick(minYRange, spec.id(), PlanTuning.WORLD_SHAPE_SALT);
        int height = PlanTuning.pick(heightRange, spec.id(), PlanTuning.WORLD_SHAPE_SALT ^ 0x4845_4947_4854L);
        boolean overworldShape = noodle || linePlane || generatorType != DimensionSpec.GENERATOR_FLOATING;
        int surfaceSeaLevel = generatorType == DimensionSpec.GENERATOR_SURFACE
                ? (lush ? RandomWorldPlan.LUSH_SEA_LEVEL : resolveSeaLevel(spec, generator))
                : -1;
        int biomeSize = PlanTuning.pick(PlanTuning.biomeSizeRange(), spec.biomeSettingsSeed(),
                PlanTuning.BIOME_SIZE_SALT);
        return new ResolvedPlan(ResolvedPlan.VERSION, generatorType, noodle, linePlane, voidPreset,
                flatPreset, amplified, lush, singleBiome, skyIslands, overworldShape, caveCeiling,
                minY, height, height, surfaceSeaLevel, PlanTuning.floatingDropToMinY(), biomeSize,
                PlanTuning.pick(PlanTuning.featureCountRange(), spec.id(), PlanTuning.FEATURE_COUNT_SALT),
                PlanTuning.linePlaneDecoration(), PlanTuning.linePlaneBiomeMaterials(),
                modernFeatures(spec), modernBiomes(spec), PlanTuning.noodleRandomSurface(),
                packedVoid, packedStructureId);
    }

    /** The current-config resolver: legacy mode (default) or weighted mode. */
    public static Resolution resolveCurrent(DimensionSpec spec) {
        if (PlanTuning.weightedMode()) {
            return new Resolution(weighted(spec), PlanSource.WEIGHTED);
        }
        return new Resolution(legacy(spec), PlanSource.LEGACY);
    }

    /**
     * The full M39 priority: persisted plan first, pre-M39 migration second, current config last.
     *
     * <p>Pure, so the "plan source priority" is unit-testable without a store:
     *
     * @param spec        the id's spec
     * @param stored      the persisted plan, or {@code null}
     * @param visited     whether the id is in the store's {@code visited} set
     * @param legacyFile  whether the world file was a v1/v2 file when loaded ({@code InfinityStore})
     * @param forceReroll {@code plan.forceRerollExisting}
     */
    public static Resolution resolve(DimensionSpec spec, ResolvedPlan stored, boolean visited,
                                     boolean legacyFile, boolean forceReroll) {
        if (stored != null && !forceReroll) {
            return new Resolution(stored, PlanSource.PERSISTED);
        }
        // forceRerollExisting means "recompute from the current config": it bypasses both the
        // persisted plan and the pre-M39 migration.
        if (!forceReroll && visited && legacyFile) {
            return new Resolution(legacyHistorical(spec), PlanSource.LEGACY_HISTORICAL);
        }
        return resolveCurrent(spec);
    }

    // ---------------------------------------------------------------------------------------
    // Helpers shared by the resolvers (pure, deterministic)
    // ---------------------------------------------------------------------------------------

    private static int resolveSeaLevel(DimensionSpec spec, GeneratorSpec generator) {
        int[] range = PlanTuning.seaLevelRange();
        if (range[0] == 0 && range[1] == 127) {
            // The pre-M39 mapping: the golden generator draw, only clamped into the build box.
            return RandomWorldPlan.clampSeaLevel(generator.seaLevel());
        }
        return PlanTuning.pick(range, spec.generatorSeed(), PlanTuning.SEA_LEVEL_SALT);
    }

    /** CAVES ceiling: three equal steps over {@code [min,max]} (128/192/256 by default). */
    static int caveCeiling(int generatorSeed) {
        int[] range = PlanTuning.caveCeilingRange();
        return caveCeiling(generatorSeed, range[0], range[1]);
    }

    static int caveCeiling(int generatorSeed, int min, int max) {
        if (min == max) {
            return min;
        }
        int step = Math.floorMod(generatorSeed, 3);
        return min + (int) Math.round(step * (max - min) / 2.0D);
    }

    private static int historicalCaveCeiling(int generatorSeed) {
        return RandomWorldPlan.CAVE_CEILING_STEPS[Math.floorMod(generatorSeed,
                RandomWorldPlan.CAVE_CEILING_STEPS.length)];
    }

    /** Lush coin with a configurable denominator; 0 disables. */
    static boolean lushCoin(int generatorSeed, int oneIn) {
        return oneIn > 0 && Math.floorMod(Seeds.mix64(generatorSeed ^ RandomWorldPlan.LUSH_SALT), oneIn) == 0;
    }

    private static boolean historicalLush(int generatorType, int generatorSeed) {
        int oneIn = generatorType == DimensionSpec.GENERATOR_SURFACE ? 6
                : generatorType == DimensionSpec.GENERATOR_FLOATING ? 4 : 0;
        return lushCoin(generatorSeed, oneIn);
    }

    /** Sky-islands coin with a configurable denominator (3-of-4 by default). */
    static boolean planSkyIslands(int generatorSeed) {
        long mixed = generatorSeed ^ 0x9E3779B97F4A7C15L;
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        mixed ^= mixed >>> 31;
        return Math.floorMod(mixed, PlanTuning.skyIslandsOneIn()) != 0;
    }

    private static boolean historicalSkyIslands(int generatorSeed) {
        return RandomWorldPlan.skyIslands(generatorSeed);
    }

    /**
     * Noodle vote with a configurable denominator, excluding the 43 hard-coded G ids (the same
     * exclusion {@code NoodleDimensions.isNoodle} applies).
     */
    static boolean noodleKind(int id, int oneIn, boolean enabled) {
        if (!enabled || SpecialDimensionIds.isSpecial(id) || oneIn <= 0) {
            return false;
        }
        return Math.floorMod(Seeds.mix64((long) id ^ NoodleDimensions.SALT), oneIn) == 0;
    }

    /**
     * M40 legacy-mode packed-void vote: {@code plan.packed.oneIn} (default 0 = never).
     *
     * <p>Deliberately pure and config-read only when the denominator is enabled: with the default
     * {@code 0} the method returns {@code false} before touching {@code packed.*}, so the default
     * configuration cannot even load the packed tuning class through the plan path.
     */
    static boolean packedKind(int id) {
        int oneIn = PlanTuning.packedOneIn();
        if (oneIn <= 0 || SpecialDimensionIds.isSpecial(id)) {
            return false;
        }
        return Math.floorMod(Seeds.mix64((long) id ^ PACKED_SALT), oneIn) == 0;
    }

    /**
     * Line/plane vote with a configurable denominator; the second term excludes the <b>raw</b>
     * noodle vote with the hard-coded denominator 32, exactly like {@code LinePlaneDimensions.vote}.
     */
    static boolean linePlaneKind(int id, int oneIn, boolean excludeNoodle, boolean enabled) {
        if (!enabled || SpecialDimensionIds.isSpecial(id) || oneIn <= 0) {
            return false;
        }
        if (Math.floorMod(Seeds.mix64((long) id ^ LinePlaneDimensions.SALT), oneIn) != 0) {
            return false;
        }
        if (!excludeNoodle) {
            return true;
        }
        return Math.floorMod(Seeds.mix64((long) id ^ NoodleDimensions.SALT),
                NoodleDimensions.ONE_IN) != 0;
    }

    /** The 26.3 modern-feature ids of a dimension, clamped to {@code feature.modern.count.*}. */
    static List<String> modernFeatures(DimensionSpec spec) {
        List<String> picked = ModernFeatures.pickIds(spec.generatorSeed());
        int[] range = PlanTuning.modernFeatureCountRange();
        List<String> result = new ArrayList<>(picked.size());
        for (int i = 0; i < picked.size(); i++) {
            if (i >= range[1]) {
                break;
            }
            result.add(picked.get(i));
        }
        if (result.size() < range[0]) {
            // pickIds' minimum is 2 by design; the public API has no "more picks" mode, so a
            // configured min above 2 cannot add entries. The report documents this limitation and
            // the interface ModernFeatures would need to support it.
            return List.copyOf(picked);
        }
        return List.copyOf(result);
    }

    /** The 26.3-only biome keys of a dimension (config-driven count, pre-M39 1..3 by default). */
    static List<String> modernBiomes(DimensionSpec spec) {
        return modernBiomeIds(RandomWorldPlan.activeModernBiomeKeys(spec.generatorSeed()));
    }

    /** {@code minecraft:cherry_grove} ids of the supplied keys (the plan's JSON representation). */
    static List<String> modernBiomeIds(
            List<net.minecraft.resources.ResourceKey<net.minecraft.world.level.biome.Biome>> keys) {
        List<String> ids = new ArrayList<>(keys.size());
        for (var key : keys) {
            ids.add(key.identifier().toString());
        }
        return ids;
    }

    /** The pre-M39 constants, kept out of the config layer so a later config cannot change them. */
    private static final class HistoricalSalts {
        static final long VOID = 0x564F4944L;
        static final long FLAT = 0x464C4154L;
        static final long AMPLIFIED = 0x414D504CL;
        static final long SINGLE_BIOME = 0x53494E47L;
        static final double VOID_SHARE = 0.03D;
        static final double FLAT_SHARE = 0.02D;
        static final double AMPLIFIED_SHARE = 0.05D;
        static final double SINGLE_BIOME_SHARE = 0.03D;
    }
}
