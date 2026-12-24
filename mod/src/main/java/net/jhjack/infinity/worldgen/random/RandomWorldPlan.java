package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.jhjack.infinity.worldgen.BlendedTuning;
import net.jhjack.infinity.worldgen.ReliefParams;
import net.jhjack.infinity.worldgen.ReliefTuning;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.jhjack.infinity.worldgen.DeepLavaSeas;
import net.jhjack.infinity.worldgen.feature.LinePlaneFeature;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.OverworldBiomeBuilder;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.jspecify.annotations.Nullable;

/**
 * Everything one random 20w14dimension needs on the worldgen side: the climate biome source, the
 * vanilla noise settings with 20w14's random block/fluid/sea level, the per-biome surface rules and
 * the generator that ties them together.
 *
 * <h2>What 20w14 did</h2>
 * <pre>
 * // DimensionGenerator.GeneratedDimension#createGeneratorProvider
 * int i = random.nextInt();                     // generatorSeed
 * switch (random.nextInt(3)) {                  // generatorType
 *   case 0 -&gt; new OverworldGeneratorSettings(new WorldgenRandom(i));  // seaLevel = nextInt(128)
 *   case 1 -&gt; new NetherGeneratorSettings(new WorldgenRandom(i));
 *   default -&gt; new TheEndGeneratorSettings(new WorldgenRandom(i));
 * }
 * </pre>
 * The settings <i>are</i> the vanilla generator settings of 1.16 (same noise generator), with only
 * three fields randomised: {@code defaultBlock}, {@code defaultFluid} and — for the overworld type —
 * {@code seaLevel}. The M9 port therefore copies the 26.3 preset of the same family and replaces
 * exactly those fields, which is why a random dimension now looks like a real world whose stone
 * happens to be magenta terracotta and whose sea is lava.
 *
 * <h2>The floating family has two styles (M10)</h2>
 * 1.16's {@code TheEndGeneratorSettings} produces the End: one central island plus the outer
 * islands, i.e. a lot of empty void around the middle. 26.3 ships a second end-shaped preset,
 * {@code minecraft:floating_islands}, that has no central island at all — everything is outer-island
 * style floaters. A {@code FLOATING} dimension therefore picks between the two with a deterministic
 * three-in-four coin on its {@code generatorSeed} ({@link #floatingPreset(DimensionSpec)}), so the
 * sky-realm style is the common case and the vanilla End stays as the rarer one. The dimension type
 * has one shape for both styles ({@link #FLOATING_MIN_Y}/{@link #FLOATING_HEIGHT}), so the choice
 * cannot desync from the height the noise generator fills.
 *
 * <h2>The four pieces</h2>
 * <ol>
 *   <li><b>biome table</b> — {@link BiomeClimatePlan} (steps 18/19 of the dimension RNG) mapped onto
 *       26.3 keys; merged with the dimension's own biome plan so a generated biome keeps its id;</li>
 *   <li><b>biome source</b> — {@link ClimateBiomeSource}, 20w14's four-perlin multi-noise selection;</li>
 *   <li><b>settings</b> — preset + random default block/fluid (+ sea level for the surface type);</li>
 *   <li><b>surface rules</b> — {@link RandomSurfaceRules}, the per-biome top/filler/underwater triple.</li>
 * </ol>
 *
 * <h2>Lush dimensions (M12)</h2>
 * 20w14 never generated a grass world: every generated biome got three random blocks from the
 * {@code SAFE_BLOCKS} pool, so a random dimension whose top happened to be {@code grass_block} was a
 * 1-in-N accident. Players asked for a somewhat higher rate of "grass on top" worlds, so every
 * dimension now tosses a second deterministic coin ({@link #lush(DimensionSpec)}) that is
 * independent of the sky-islands coin:
 *
 * <pre>
 * SURFACE  1 in {@value #LUSH_SURFACE_IN}   (16.6%)
 * FLOATING 1 in {@value #LUSH_FLOATING_IN}   (25%)
 * CAVES    never                              (nether style, no grass)
 * </pre>
 *
 * A lush dimension keeps its 26.3 noise preset (still weird terrain, still its random ground block
 * underground) but:
 * <ul>
 *   <li>the generated biomes paint {@code grass_block} on top and {@code dirt} below (and
 *       {@code dirt} underwater) inside the same surface band; the noise fill underneath is
 *       untouched, i.e. the <b>subsurface is still the dimension's random block</b>;</li>
 *   <li>the fluid is water (never 20w14's random lava) and a SURFACE dimension uses the vanilla
 *       overworld sea level, so lakes and seas really appear;</li>
 *   <li>the vanilla {@code minecraft:plains} generation settings are merged in front of the 32 random
 *       features, so trees/grass/flowers/water springs/ores behave like the overworld.</li>
 * </ul>
 *
 * Vanilla biomes of the climate table are never touched: they keep their own surface and their own
 * decoration exactly as before.
 *
 * <h2>Noodle dimensions (M28)</h2>
 * A deterministic id predicate ({@link NoodleDimensions#isNoodle(DimensionSpec)}, 1 in 32) turns a
 * random dimension into a <b>noodle world</b>: the 26.3 noodle data pack's density graph (two
 * squared ore-vein noises in a {@code range_choice} → stone ribbons in air, see {@link NoodleNoise})
 * replaces the whole terrain router. The build height stays the overworld's
 * {@code -64..319} (the pack's 512-block box is clamped in code), and every non-terrain piece of a
 * random dimension is kept: same climate biome source, same random biomes, same 20w14 random
 * decoration, same structures, same generator wrapper. The branch is entered <b>before</b>
 * {@link TerrainTuning}/{@link ReliefTuning}/{@link BlendedTuning}, because biasing a graph that is
 * only {@code 0/1} would just move the bands' threshold around. See {@link #createNoodle} for the
 * details. Since M40 (user item 2) the top/filler/underwater blocks are also randomised per biome
 * (same {@link RandomSurfaceRules} rule as the normal random dimensions) instead of always being the
 * noodle pack's grass/dirt/stone overworld surface.
 *
 * <h2>Modern 26.3 features (M13)</h2>
 * A random dimension is still 20w14's random dimension — random blocks, 32 random features per
 * biome — but it now also grows <b>1–3 vanilla 26.3 placed features</b> (amethyst geodes, dripstone,
 * sulfur pools, sculk veins, moss patches): see {@link ModernFeatures}. The choice is a pure
 * function of {@code generatorSeed} ({@link ModernFeatures#pickIds(int)}) and is independent of
 * {@code InfinityConfig}; the ids are resolved against the server's {@code PLACED_FEATURE} registry
 * in {@link #create}, so a data pack that dropped one of them only loses that feature (a warning is
 * logged once). The list is passed to {@link RandomNoiseChunkGenerator} and applied by
 * {@code RandomFeatureFactory} to <b>synthetic</b> biomes only, after the lush decoration and before
 * the 32 random features. Nothing is added to the level stem codec: like the lush decoration, the
 * list is runtime-only and re-derived on every build.
 *
 * <h2>Modern substrate bands (M13.1)</h2>
 * A placed feature can only replace what the terrain offers: the dripstone family replaces
 * {@code #minecraft:dripstone_replaceable_blocks} (= stone-like blocks) and the sulfur family needs
 * {@code minecraft:sulfur}, neither of which a random ground block usually provides. The same
 * {@code generatorSeed} therefore also decides two <b>substrate flags</b>
 * ({@link RandomSurfaceRules.Substrate#of} over the resolved ids, so no extra coin is tossed):
 *
 * <pre>
 * sulfur_id.contains("sulfur")      → a deep minecraft:sulfur band in every generated biome branch
 * dripstone_id.contains("dripstone") → a deep minecraft:stone band in every generated biome branch
 * </pre>
 *
 * The bands live inside the generated biome branches of the material rule (vanilla-keyed biomes keep
 * the preset's rule untouched), 16/8..48 blocks above the world bottom, i.e. well below the surface:
 * see {@link RandomSurfaceRules}. A dimension that drew neither family keeps a rule that is identical
 * to the pre-M13.1 one. Both flags are logged on the {@code [worldplan] modern=[…]} line as
 * {@code sulfurBand=… stoneBand=…}.
 *
 * <h2>Nether-forest surface (M14)</h2>
 * The same derivation also recognises the two vanilla nether-vegetation placed features: a dimension
 * whose modern list contains {@code crimson_forest_vegetation} and/or
 * {@code warped_forest_vegetation} gets {@link RandomSurfaceRules.NetherForest} set, and every
 * generated biome then paints {@code crimson_nylium}/{@code warped_nylium} on top with
 * {@code netherrack} below (see {@link RandomSurfaceRules}). That is the substrate their vanilla
 * placement predicates require ({@code #minecraft:nylium} under the position) and it gives the
 * 20w14 huge-fungus feature a nether-like floor. The flag rides on the same
 * {@code [worldplan] modern=[…]} line as {@code netherForest=crimson|warped|both|none}; a dimension
 * that drew neither vegetation feature keeps a material rule byte-identical to the pre-M14 one. The
 * two vanilla basalt features ({@code basalt_pillar}, {@code large_basalt_columns}) add no band and
 * no surface change — they grow from air and ordinary ground.
 *
 * <h2>Modern 26.3 biomes (M36)</h2>
 * A random dimension's climate table is still 20w14's own table (its {@code biomeIds} and the extra
 * vanilla biomes of step 19), but up to three <b>26.3-only biomes</b> are appended after it:
 * {@code cherry_grove}, {@code mangrove_swamp}, {@code deep_dark}, {@code lush_caves},
 * {@code dripstone_caves}, {@code meadow}, {@code grove}, {@code snowy_slopes}, {@code jagged_peaks},
 * {@code frozen_peaks}, {@code stony_peaks}, {@code pale_garden}, {@code sulfur_caves},
 * {@code dappled_forest}. See {@link #modernBiomeKeys(long)}:
 *
 * <pre>
 * pool   = the 14 ids above (verified to exist in 26.3's data/minecraft/worldgen/biome)
 * state  = Seeds.mix64(MODERN_BIOME_SALT ^ generatorSeed)          // "MODERNBI" domain separation
 * count  = 1 + floorMod(state &gt;&gt;&gt; 33, 3)                            // 1..3, uniform-ish
 * shuffle the 14 pool indices with SplitMix64(state + slot)        // Fisher-Yates
 * pick the first `count`, sort by pool order
 * </pre>
 *
 * <p>The choice is a pure function of {@code generatorSeed} and consumes <b>no</b> draw of the
 * dimension RNG, so {@link DimensionSpec#biomeIds()}, {@code extraBiomes} and every golden value stay
 * exactly as they were. The appended entries use a reserved 1.16 id
 * {@code MODERN_OLD_ID_BASE + poolIndex} ({@value #MODERN_OLD_ID_BASE}+) that can never collide with
 * the 0..175 ids of the 20w14 biome registry, and their climate points come from
 * {@link BiomeClimatePlan#derivedPoints(int)} — a stable point derived from that reserved id
 * ({@link BiomeClimatePlan} itself is untouched). Because the keys are vanilla
 * {@code minecraft:&lt;biome&gt;} keys, {@code RandomNoiseChunkGenerator#settingsFor} hands them their
 * <b>own vanilla generation settings</b> (features, carvers, spawns); they never take the
 * {@code _generated:<id>} decoration path. Vanilla keyed biomes also keep the preset's material rule
 * inside the surface band (see {@link RandomSurfaceRules#build}), which is the same treatment the
 * 20w14 extra vanilla biomes already get.
 *
 * <p>The whole feature is switchable at runtime with
 * {@code -Dinfinity.randomBiomes.modern=false} (default {@code true}); the switch is read with
 * {@link System#getProperty(String, String)} on every table build and never goes through
 * {@code InfinityConfig}. A disabled switch makes the table byte-identical to the pre-M36 one.
 */
public final class RandomWorldPlan {

    /** {@code -Dinfinity.generator.legacy=true} keeps the pre-M9 {@code InfinityChunkGenerator}. */
    public static final String LEGACY_PROPERTY = "infinity.generator.legacy";

    private final DimensionSpec spec;
    private final GeneratorSpec generatorSpec;
    private final ClimateBiomeSource biomeSource;
    private final RandomNoiseChunkGenerator generator;
    private final NoiseGeneratorSettings settings;
    private final List<RandomSurfaceRules.BiomeSurface> surfaces;
    private final String presetName;
    private final ResourceKey<NoiseGeneratorSettings> presetKey;
    private final int tableSize;
    private final boolean lush;
    private final List<ModernFeatures.Pick> modernFeatures;
    private final RandomSurfaceRules.Substrate substrate;
    private final boolean noodle;
    private final boolean linePlane;
    private final ResolvedPlan plan;

    private RandomWorldPlan(DimensionSpec spec, GeneratorSpec generatorSpec,
                            ClimateBiomeSource biomeSource, RandomNoiseChunkGenerator generator,
                            NoiseGeneratorSettings settings,
                            List<RandomSurfaceRules.BiomeSurface> surfaces, String presetName,
                            ResourceKey<NoiseGeneratorSettings> presetKey, int tableSize,
                            boolean lush, List<ModernFeatures.Pick> modernFeatures,
                            RandomSurfaceRules.Substrate substrate, boolean noodle,
                            boolean linePlane, ResolvedPlan plan) {
        this.spec = spec;
        this.generatorSpec = generatorSpec;
        this.biomeSource = biomeSource;
        this.generator = generator;
        this.settings = settings;
        this.surfaces = surfaces;
        this.presetName = presetName;
        this.presetKey = presetKey;
        this.tableSize = tableSize;
        this.lush = lush;
        this.modernFeatures = modernFeatures;
        this.substrate = substrate;
        this.noodle = noodle;
        this.linePlane = linePlane;
        this.plan = plan;
        if (!linePlane && !plan.voidPreset() && !plan.packedVoid()) {
            var materials = new LinkedHashSet<BlockState>();
            materials.add(settings.defaultBlock());
            materials.add(settings.defaultFluid());
            for (var surface : surfaces) {
                materials.add(surface.top());
                materials.add(surface.underwater());
                materials.add(surface.filler());
            }
            if (substrate.stoneBand()) materials.add(Blocks.STONE.defaultBlockState());
            if (substrate.sulfurBand()) materials.add(Blocks.SULFUR.defaultBlockState());
            materials.removeIf(BlockState::isAir);
            generator.terrainMaterials(List.copyOf(materials));
        }
    }

    /** True when the legacy {@code InfinityChunkGenerator} path is requested. */
    public static boolean legacyEnabled() {
        return "true".equalsIgnoreCase(System.getProperty(LEGACY_PROPERTY, "false"));
    }

    // ---------------------------------------------------------------------------------------
    // The lush coin (M12)
    // ---------------------------------------------------------------------------------------

    /**
     * Salt of the lush coin.
     *
     * <p>Deliberately different from the sky-islands salt ({@code 0x9E3779B97F4A7C15L}) so the two
     * coins of one dimension are not correlated: a lush floating dimension can still be either
     * {@code floating_islands} or {@code end}.
     */
    public static final long LUSH_SALT = 0x4C555348L;

    /**
     * Denominator of the lush coin of a {@code SURFACE} dimension: <b>one in six</b>.
     *
     * <p>20w14's own grass worlds were an accident of the {@code SAFE_BLOCKS} draw, and play-testing
     * 35 dimensions produced exactly one grass-topped one. 1/6 is high enough to make grass a normal
     * sight without drowning the weird worlds the mod is about.
     */
    public static final int LUSH_SURFACE_IN = 6;

    /**
     * Denominator of the lush coin of a {@code FLOATING} dimension: <b>one in four</b>.
     *
     * <p>Grass-topped floating islands are a very 20w14∞-looking contrast against the default stone
     * islands, and the floating family has no sea level to fight with, so it gets the higher chance.
     */
    public static final int LUSH_FLOATING_IN = 4;

    /**
     * Sea level of a lush {@code SURFACE} dimension: the vanilla overworld's 63.
     *
     * <p>20w14 draws {@code seaLevel = nextInt(128)} for a surface dimension; for a lush one that
     * random sea (together with a random liquid) is what would turn the "grass + lakes" look into
     * "grass + a lava sea at y=4". Lush dimensions therefore keep the vanilla sea level and water;
     * every non-lush dimension keeps the 20w14 random sea level and random fluid.
     */
    public static final int LUSH_SEA_LEVEL = 63;

    /** Vanilla biomes whose decoration a lush dimension borrows, in fallback order. */
    private static final List<ResourceKey<Biome>> LUSH_DECORATION_BIOMES =
            List.of(Biomes.PLAINS, Biomes.FOREST);

    /**
     * {@code true} when {@code spec} is a lush dimension: grass surface, water sea, vanilla
     * decoration on top of its random blocks.
     *
     * <p>See {@link #lush(int, int)} for the coin itself.
     */
    public static boolean lush(DimensionSpec spec) {
        return lush(spec.generatorType(), spec.generatorSeed());
    }

    /**
     * The lush coin.
     *
     * <pre>
     * SURFACE  → 1 in 6   (16.6%)
     * FLOATING → 1 in 4   (25%)
     * CAVES    → never    (nether style: grass would be wrong there)
     * </pre>
     *
     * <p>Pure function of the dimension's {@code generatorType} and {@code generatorSeed}: the
     * dimension RNG hands out a bare {@code nextInt()} as the seed, so {@code seed & 3} would be
     * correlated with the other fields drawn from the same stream. SplitMix64 finalises
     * {@code seed ^ LUSH_SALT} first (the same reasoning as {@link #skyIslands(int)}); all arithmetic
     * is 64-bit, i.e. stable across JVMs and platforms.
     */
    public static boolean lush(int generatorType, int generatorSeed) {
        int oneIn = switch (generatorType) {
            case DimensionSpec.GENERATOR_SURFACE -> PlanTuning.lushSurfaceOneIn();
            case DimensionSpec.GENERATOR_FLOATING -> PlanTuning.lushFloatingOneIn();
            default -> 0;
        };
        return oneIn > 0
                && Math.floorMod(Seeds.mix64(generatorSeed ^ LUSH_SALT), oneIn) == 0;
    }

    /** One vanilla biome's settings, with the key it was resolved from, for logs. */
    private record LushDecoration(ResourceKey<Biome> key, BiomeGenerationSettings settings) {}

    /**
     * The vanilla decoration a lush dimension borrows: {@code plains}, or {@code forest} when a data
     * pack dropped plains.
     *
     * <p>The settings are passed through as-is (their {@code PlacedFeature}/{@code WorldCarver}
     * holders belong to the running server's registries, which is exactly what
     * {@link net.jhjack.infinity.worldgen.RandomFeatureFactory#settingsFor} expects). Returns
     * {@code null} when neither biome is registered, in which case a lush dimension still gets its
     * grass surface, just with the 32 random features only.
     */
    private static @Nullable LushDecoration lushDecoration(Registry<Biome> biomes) {
        for (ResourceKey<Biome> key : LUSH_DECORATION_BIOMES) {
            Optional<Holder.Reference<Biome>> holder = biomes.get(key);
            if (holder.isPresent()) {
                return new LushDecoration(key, holder.get().value().getGenerationSettings());
            }
        }
        InfinityMod.LOGGER.warn("[worldplan] lush dimension but neither {} nor {} is registered;"
                + " falling back to random decoration", LUSH_DECORATION_BIOMES.get(0),
                LUSH_DECORATION_BIOMES.get(1));
        return null;
    }

    /**
     * Builds the plan for one dimension.
     *
     * @param registries  {@code server.registryAccess()}
     * @param spec        the dimension spec
     * @param generatorSpec the golden sea level / ground / liquid
     * @param climate     the replayed step 18/19 climate table
     * @param planKeys    the dimension's biome keys (from {@code DimensionManager#biomePlan})
     * @param planOldIds  the 1.16 ids aligned with {@code planKeys}
     */
    public static RandomWorldPlan create(RegistryAccess registries, DimensionSpec spec,
                                         GeneratorSpec generatorSpec, BiomeClimatePlan climate,
                                         List<ResourceKey<Biome>> planKeys, List<Integer> planOldIds) {
        return create(registries, spec, generatorSpec, climate, planKeys, planOldIds,
                ResolvedPlanResolver.legacy(spec));
    }

    /**
     * Builds the plan for one dimension from its persisted/live {@link ResolvedPlan} (M39).
     *
     * <p>All kind/preset/height/content decisions are read from {@code plan}; nothing here re-tosses
     * a coin. The default path is {@link ResolvedPlanResolver#legacy} (bit-identical to the pre-M39
     * predicates), so the existing six-argument overload behaves exactly as before; a persisted
     * plan keeps an old dimension stable across config changes.
     *
     * @param plan the resolved plan, see {@link ResolvedPlanResolver}
     */
    public static RandomWorldPlan create(RegistryAccess registries, DimensionSpec spec,
                                         GeneratorSpec generatorSpec, BiomeClimatePlan climate,
                                         List<ResourceKey<Biome>> planKeys, List<Integer> planOldIds,
                                         ResolvedPlan plan) {
        Registry<Biome> biomes = registries.lookupOrThrow(Registries.BIOME);
        // M39: the 26.3-only biome suffix comes from the plan (persisted for old dimensions), so
        // a config change to biome.modern.count.* cannot re-shape a visited dimension.
        List<ResourceKey<Biome>> modernBiomes = modernBiomeKeysFromPlan(plan.modernBiomes());
        List<ClimateBiomeSource.KeyedClimate> table =
                biomeTable(climate, planKeys, planOldIds, modernBiomes);
        // M17.8: a rare single-biome dimension keeps the climate table's machinery but reduces it to
        // one entry, so every position resolves to the same biome (and its decorations).
        boolean singleBiome = plan.singleBiome() && table.size() > 1;
        if (singleBiome) {
            table = List.of(table.get(Math.floorMod(spec.id(), table.size())));
        }
        ClimateBiomeSource source = new ClimateBiomeSource(table, spec.biomeSettingsSeed(),
                plan.biomeSizeBlocks()).bind(biomes);

        // M28: the noodle kind. Fully decided by the plan, before any of the terrain tuning below
        // runs: a noodle dimension overrides the preset router completely, so TerrainTuning,
        // relief and BlendedTuning are all bypassed (they would meaningfully rewrite a graph that is
        // a single range_choice). The biome source, its random biomes, the random decoration and the
        // RandomNoiseChunkGenerator wrapper stay exactly as for every other random dimension.
        if (plan.noodle()) {
            return createNoodle(registries, spec, generatorSpec, source, table, plan);
        }
        // M37: the line/plane kind. Also fully decided by the plan before any terrain tuning, and
        // likewise independent of the lush/modern/ore coins: an air world whose content is the
        // deterministic geometry feature (plus, M39, optionally the normal per-biome decoration).
        if (plan.linePlane()) {
            return createLinePlane(registries, spec, generatorSpec, source, table, plan);
        }

        int generatorType = plan.generatorType();
        ResourceKey<NoiseGeneratorSettings> presetKey = presetKeyFor(plan);
        String presetName = plan.presetName();
        NoiseGeneratorSettings preset = registries.lookupOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(presetKey).value();
        // M17: perturb the underlying density field so dimensions differ in terrain character
        // (smooth / normal / steep / extreme), not only in blocks and biomes. Only finalDensity is
        // touched, so the climate router and therefore the biome table stay identical.
        TerrainTuning.Tuning tuning = TerrainTuning.forSpec(spec);
        ReliefParams reliefParams = RandomRelief.params(tuning);
        boolean voidDim = plan.voidPreset();
        boolean flatDim = !voidDim && plan.flatPreset();
        // M39: the amplified coin is part of the plan; the preset key already follows it above.
        boolean amplified = plan.amplified();
        boolean floatingFamily = presetKey.equals(NoiseGeneratorSettings.END)
                || presetKey.equals(NoiseGeneratorSettings.FLOATING_ISLANDS);
        // M39 (user item 4): a dropping floating dimension samples the full plan box AND skips the
        // -64..-60 surface-rule bedrock floor, so an island body can really exist at minY=-64.
        boolean floatingDrop = floatingFamily && plan.dropToMinY();
        boolean overworldFamily = presetKey.equals(NoiseGeneratorSettings.OVERWORLD)
                || presetKey.equals(NoiseGeneratorSettings.AMPLIFIED);
        int caveCeiling = generatorType == DimensionSpec.GENERATOR_CAVES
                ? plan.caveCeiling()
                : 128;
        ReliefTuning.Result relief = null;
        NoiseRouter router;
        if (plan.megastructure()) {
            router = MountainHeight.router(registries, preset.noiseRouter(), spec.generatorSeed(), plan);
        } else if (voidDim) {
            router = voidRouter();
        } else if (flatDim) {
            router = flatRouter();
        } else if (!reliefParams.isIdentity() && overworldFamily) {
            // M19: the validated reverse-amplified rebuild, now deterministic per dimension id.
            // Amplified baselines are normalised to the default shaper first (see ReliefTuning).
            relief = ReliefTuning.apply(registries, preset.noiseRouter(),
                    presetKey.equals(NoiseGeneratorSettings.AMPLIFIED), reliefParams);
            router = relief.router();
        } else if (generatorType == DimensionSpec.GENERATOR_CAVES) {
            // Nether-like dimensions: always rebuild, even for the "normal" band, because the
            // random ceiling needs the slide/gate wiring (otherwise 128..319 is either solid or
            // never sampled). M39: the box and the ceiling come from the plan.
            router = BlendedTuning.apply(registries, preset.noiseRouter(),
                    BlendedTuning.Family.NETHER, reliefParams, plan.minY(), plan.height(),
                    caveCeiling).router();
        } else if (floatingDrop) {
            // M39 (user item 4): the sky/end slide anchors are re-based onto the plan's -64..320
            // box, with the bottom air ramp below the world bottom, so island bodies can generate
            // all the way down to minY instead of the preset's hard-coded "air below y=4". The
            // island TOP keeps its pre-M39 absolute y (see BlendedTuning#floatingAnchors).
            BlendedTuning.Family family = familyForPreset(presetKey);
            router = BlendedTuning.applyFloating(registries, preset.noiseRouter(), family, reliefParams,
                    plan.minY(), plan.height()).router();
        } else if (!reliefParams.isIdentity() && floatingFamily) {
            BlendedTuning.Family family = familyForPreset(presetKey);
            router = BlendedTuning.apply(registries, preset.noiseRouter(), family, reliefParams)
                    .router();
        } else {
            router = preset.noiseRouter();
        }

        boolean lush = plan.lush();
        // M27.2: the 1.16 GROUND pool contains 31 non-occluding blocks (glass, stained glass,
        // leaves, packed ice, slime, sponge, honeycomb, barrier, ...). A dimension whose ground draw
        // is one of them turns the WHOLE terrain into a model that the chunk mesher cannot cull
        // (measured: dim_894689265, ground=acacia_leaves, 28.8M leaf blocks). Map it through the same
        // deterministic opaque fallback the feature paths use; the spec string (and every golden
        // vector) keeps the drawn name, only the runtime NoiseGeneratorSettings/defaultBlock and the
        // surface-rule fallback see the substituted state.
        BlockState ground = ShapeMaterial.terrainOrGlassFallback(BlockMapper.resolve(generatorSpec.groundBlock()));
        // A lush dimension is always flooded with water. 20w14's random liquid can be lava, and a
        // lava sea under a grass surface is not the overworld-like world the lush coin exists for;
        // every non-lush dimension keeps the random liquid untouched.
        BlockState liquid = BlockMapper.resolve(generatorSpec.liquidBlock());
        // M27.2: 1/5 of 20w14's "liquids" are solid blocks, and that solid can be model-heavy
        // (stairs/pots/panes). A solid sea-level volume of such a block is the same mesh bomb as a
        // model-heavy ground, so the solid-liquid draw goes through the fallback too. Real fluids
        // (water/lava) are returned unchanged by `terrainOrGlassFallback` (full glass cubes kept).
        liquid = ShapeMaterial.terrainOrGlassFallback(liquid);
        if (!lush && !generatorSpec.liquidIsFluid() && (spec.generatorSeed() & 1L) == 0L) {
            // 1/5 of 20w14's "liquids" are solid blocks. Using them as defaultFluid makes the whole
            // sea-level volume a solid slab (especially noticeable in the new -64..0 caves box), so
            // half of those dimensions get air instead; the other half keeps the random solid block
            // as the original did.
            liquid = Blocks.AIR.defaultBlockState();
        }
        BlockState fluid = lush ? Blocks.WATER.defaultBlockState() : liquid;
        if (plan.megastructure() && fluid.getFluidState().isEmpty()) fluid = Blocks.WATER.defaultBlockState();
        // M40 (lead decision 5): a packed dimension is air from the world bottom to the top. The void
        // branch already disables the aquifers; defaultFluid=AIR removes the random lava/water sea of
        // the y in (-54, 0) band. The band below -54 is hard-coded lava in 26.3's global fluid picker
        // (NoiseBasedChunkGenerator#createFluidPicker: `y < Math.min(-54, seaLevel)` -> lava), and a
        // noise-setting sea level of 0 would keep it, so a packed dimension moves its noise sea level
        // to the plan's minY: then min(-54, seaLevel) == minY and nothing below the world bottom can
        // be fluid (every y >= minY resolves to defaultFluid == AIR). Not doing this would leave a
        // ten-layer lava floor underneath the structures, i.e. the opposite of "void from bottom to
        // top"; the numeric sea level is otherwise irrelevant for an air world.
        if (plan.packedVoid()) {
            fluid = Blocks.AIR.defaultBlockState();
        }
        int seaLevel = generatorType == DimensionSpec.GENERATOR_SURFACE
                ? (lush ? LUSH_SEA_LEVEL
                        : (plan.surfaceSeaLevel() >= 0 ? plan.surfaceSeaLevel()
                                : clampSeaLevel(generatorSpec.seaLevel())))
                : preset.seaLevel();

        List<ResourceKey<Biome>> tableKeys = new ArrayList<>(table.size());
        List<Integer> tableIds = new ArrayList<>(table.size());
        for (ClimateBiomeSource.KeyedClimate entry : table) {
            tableKeys.add(entry.key());
            tableIds.add(entry.oldId());
        }
        // 26.3 "modern" content: 1-3 vanilla placed features (amethyst geode, dripstone, sulfur,
        // sculk, moss) chosen from the dimension's generator seed and resolved against the running
        // server's registry. Missing ids are skipped by ModernFeatures.resolve, never fatal.
        // Resolved before the surface rules because the substrate flags (and therefore the two deep
        // material bands) are derived from the resolved list: a feature that is not registered must
        // not leave a band behind for it.
        // M36.4: featurePool=legacy drops the whole 26.3 modern decoration, including the surface
        // bands it implies (sulfur/stone substrate and the nether-forest nylium). Resolving nothing is
        // cheaper and keeps the [worldplan] modern=[] line honest.
        List<ModernFeatures.Pick> modern = InfinityConfig.featurePoolAll()
                ? ModernFeatures.resolve(registries.lookupOrThrow(Registries.PLACED_FEATURE),
                        plan.modernFeatures(), spec.generatorSeed())
                : List.of();
        RandomSurfaceRules.Substrate substrate =
                RandomSurfaceRules.Substrate.of(ModernFeatures.ids(modern));
        List<RandomSurfaceRules.BiomeSurface> surfaces =
                RandomSurfaceRules.surfaces(tableKeys, tableIds, ground, lush, substrate);
        List<ResourceKey<Biome>> vanillaKeys = new ArrayList<>();
        for (ResourceKey<Biome> key : tableKeys) {
            if (!net.jhjack.infinity.worldgen.RandomBiomeRegistry.isGeneratedKey(key)) {
                vanillaKeys.add(key);
            }
        }
        Holder<MaterialRule> rule = RandomSurfaceRules.forTerrain(surfaces, vanillaKeys, biomes, ground,
                preset.materialRule().value(), shouldPaintBedrockFloor(plan, floatingFamily));

        java.util.Optional<net.minecraft.world.level.levelgen.Aquifer.Config> aquifers =
                (voidDim || flatDim) ? java.util.Optional.empty() : preset.aquifers();
        if (plan.megastructure() && aquifers.isPresent()) {
            var cfg = aquifers.get();
            aquifers = java.util.Optional.of(new net.minecraft.world.level.levelgen.Aquifer.Config(
                    cfg.barrierNoise(), cfg.fluidLevelFloodednessNoise(), cfg.fluidLevelSpreadNoise(),
                    cfg.lavaNoise(), OverworldBiomeBuilder.deepDarkRegion(router.erosion(), router.depth()),
                    router.chunkSurfaceLevel()));
        }
        if (!voidDim && !flatDim && relief != null && relief.changed() && aquifers.isPresent()) {
            // Same five-outlet rule as the test dimensions: the aquifer surface level and its
            // deep-dark exclusion must follow the rebuilt terrain.
            net.minecraft.world.level.levelgen.Aquifer.Config cfg = aquifers.get();
            DensityFunction exclusion = OverworldBiomeBuilder.deepDarkRegion(router.erosion(),
                    relief.depth());
            aquifers = java.util.Optional.of(new net.minecraft.world.level.levelgen.Aquifer.Config(
                    cfg.barrierNoise(), cfg.fluidLevelFloodednessNoise(),
                    cfg.fluidLevelSpreadNoise(), cfg.lavaNoise(), exclusion,
                    relief.preliminarySurface()));
        }

        NoiseSettings noiseSettings = preset.noiseSettings();
        boolean boxOverride = generatorType == DimensionSpec.GENERATOR_CAVES
                // M39: a floating dimension with dropToMinY samples the whole plan box; without the
                // override the noise only covers the preset's 0/256 (sky) or 0/128 (end) box.
                || floatingDrop
                // M39: any configured box that differs from the preset's own must be sampled, else
                // the extra layers are never generated (solid slab / missing terrain).
                || plan.minY() != noiseSettings.minY() || plan.height() != noiseSettings.height();
        if (boxOverride) {
            noiseSettings = new NoiseSettings(plan.minY(), plan.height());
        }

        NoiseGeneratorSettings settings = new NoiseGeneratorSettings(
                noiseSettings,
                ground,
                fluid,
                router,
                rule,
                preset.spawnTarget(),
                // M40: a packed dimension's noise sea level is its own bottom (see the fluid decision
                // above); every other dimension keeps the pre-M40 value (0 for void/flat).
                plan.packedVoid() ? plan.minY() : (voidDim || flatDim) ? 0 : seaLevel,
                preset.disableMobGeneration(),
                aquifers,
                preset.useLegacyRandomSource(),
                preset.debugFunctions());
        // M42-B: the 26.3 global fluid picker hard-codes a lava sea below y=-54 for every noise
        // dimension (NoiseBasedChunkGenerator#createFluidPicker). That becomes a dimension-wide
        // water-over-lava plane whenever this dimension's default fluid is water and its sea level
        // is above -54 (the fourth-playtest watchdog crash was exactly that plane, seen at y=-54/-55
        // in dim #712829172). Registering the settings rebinds the deep layer to this dimension's own
        // default fluid (20w14 semantics); see DeepLavaSeas / docs/research/115-m42b-fluid-seam.md.
        DeepLavaSeas.registerRandomDimension(settings);

        Holder<NoiseGeneratorSettings> settingsHolder = Holder.direct(settings);
        // 20w14 gives every generated biome 0-3 random carvers. 26.3 needs them as holders on the
        // biome settings, and the port's biomes are synthetic, so the registry is handed to the
        // settings factory here (once per dimension build; repeat calls are harmless).
        net.jhjack.infinity.worldgen.RandomFeatureFactory.configureCarvers(
                registries.lookupOrThrow(Registries.CARVER));
        InfinityMod.LOGGER.info("[worldplan] modern=[{}] {} seed={} type={} planSource={} "
                        + "deepNoise={} relief={} ceiling={} void={} flat={} amplified={} "
                        + "singleBiome={} modernBiomes={} box=({},{}) dropToMinY={} packed={}"
                        + " packedStructure={}",
                ModernFeatures.describe(modern), substrate.describe(), spec.generatorSeed(),
                generatorTypeName(generatorType), "resolved", tuning, RandomRelief.describe(tuning),
                caveCeiling, voidDim, flatDim, amplified, singleBiome,
                describeModernBiomes(modernBiomes), plan.minY(), plan.height(), plan.dropToMinY(),
                plan.packedVoid(), plan.packedStructureId().isEmpty() ? "-" : plan.packedStructureId());
        LushDecoration lushDecoration = lush ? lushDecoration(biomes) : null;
        RandomNoiseChunkGenerator generator = new RandomNoiseChunkGenerator(source, settingsHolder,
                spec.generatorSeed(), generatorType,
                lushDecoration == null ? null : lushDecoration.settings(),
                modern.stream().map(ModernFeatures.Pick::feature).toList());
        generator.terrain(plan.terrainVariant(), plan.randomizedDistricts());
        if (generatorType == DimensionSpec.GENERATOR_CAVES && !voidDim && !flatDim) {
            generator.limitFloatingFieldsBelow(caveCeiling);
        }
        if (plan.packedVoid()) {
            // M40: bind the generator to the packed dimension. This is the runtime-only field the
            // PackedStructure dimension gate compares against (see RandomNoiseChunkGenerator).
            generator.packed(spec.id());
        }
        // M41-B4: install the dimension-context spawn supplement. The context is derived from the
        // built settings, so the persisted plan (weighted kind / lush water / void / flat / packed)
        // is honoured; see docs/research/113-m41b-dimension-spawns.md.
        installDimensionContext(generator, spec.id(), plan.generatorType(), settings);
        if (lush) {
            InfinityMod.LOGGER.info("[worldplan] lush=true surface=grass preset={} seed={}"
                            + " seaLevel={} decoration={}",
                    presetName, spec.generatorSeed(), seaLevel,
                    lushDecoration == null ? "random" : lushDecoration.key().identifier());
        }
        return new RandomWorldPlan(spec, generatorSpec, source, generator, settings, surfaces,
                presetName, presetKey, table.size(), lush, modern, substrate, false, false, plan);
    }

    /** {@code SURFACE}/{@code CAVES}/{@code FLOATING}, for logs; null-safe. */
    public static String generatorTypeName(int generatorType) {
        return switch (generatorType) {
            case DimensionSpec.GENERATOR_SURFACE -> "SURFACE";
            case DimensionSpec.GENERATOR_CAVES -> "CAVES";
            case DimensionSpec.GENERATOR_FLOATING -> "FLOATING";
            default -> "UNKNOWN(" + generatorType + ")";
        };
    }

    /**
     * M41-B4: derives and installs the dimension-context spawn supplement of this generator.
     *
     * <p>Pure derivation <b>from the built settings</b> (default fluid / sea level / noise min Y)
     * plus the plan's generator family, so a persisted plan's weighted kind, void/flat/packed
     * terrain and lush water override all decide the context, exactly like the terrain does. The
     * generator uses it in {@code getMobsAt} to append the context-matching entries (water body →
     * fish/drowned, lava sea → strider); see {@code DimensionSpawnFactory} and
     * {@code docs/research/113-m41b-dimension-spawns.md}.
     *
     * <p>Called from all three kind branches (normal / noodle / line-plane); the noodle and
     * line-plane presets have a technical bottom sea (9 / 0 layers) that the min-depth rule skips.
     */
    private static void installDimensionContext(RandomNoiseChunkGenerator generator, int dimensionId,
                                                int generatorType, NoiseGeneratorSettings settings) {
        net.jhjack.infinity.worldgen.spawn.DimensionSpawnContext context =
                net.jhjack.infinity.worldgen.spawn.DimensionSpawnFactory.context(
                        dimensionId, generatorType, settings);
        generator.dimensionContext(context);
        InfinityMod.LOGGER.info("[spawnctx] id={} {}", dimensionId, context.describe());
    }

    /** The blended-noise family of a floating preset key. */
    private static BlendedTuning.Family familyForPreset(ResourceKey<NoiseGeneratorSettings> presetKey) {
        return presetKey.equals(NoiseGeneratorSettings.END)
                ? BlendedTuning.Family.END
                : BlendedTuning.Family.SKY;
    }

    /**
     * M39: whether the surface rule paints the pre-M39 {@code -64..-60} bedrock floor.
     *
     * <p>A dropping floating dimension skips it: the user asked for island bodies that can generate
     * at {@code minY=-64}, and a bedrock floor would replace exactly those five layers. Every other
     * dimension (and every persisted pre-M39 floating plan, {@code dropToMinY=false}) keeps the floor
     * bit for bit.
     *
     * <p>Pure, so the "no bedrock floor covers the -64 island body" acceptance test can assert it.
     */
    public static boolean shouldPaintBedrockFloor(ResolvedPlan plan, boolean floatingFamily) {
        return !(floatingFamily && plan.dropToMinY());
    }

    /** The preset key of a resolved plan (M39: kind/amplified/floating style come from the plan). */
    public static ResourceKey<NoiseGeneratorSettings> presetKeyFor(ResolvedPlan plan) {
        if (plan.amplified()) {
            return NoiseGeneratorSettings.AMPLIFIED;
        }
        return switch (plan.generatorType()) {
            case DimensionSpec.GENERATOR_CAVES -> NoiseGeneratorSettings.NETHER;
            case DimensionSpec.GENERATOR_FLOATING -> plan.skyIslands()
                    ? NoiseGeneratorSettings.FLOATING_ISLANDS
                    : NoiseGeneratorSettings.END;
            default -> NoiseGeneratorSettings.OVERWORLD;
        };
    }

    /**
     * M40 (user item 2): which material rule a noodle dimension uses.
     *
     * <p>{@code random} = the per-biome 20w14 surface of {@link RandomSurfaceRules} every other
     * random dimension gets, i.e. the top/filler/underwater blocks are drawn from 20w14's
     * {@code SAFE_BLOCKS} pool per biome (see {@link #createNoodle}); {@code overworld} = the noodle
     * pack's fixed {@code minecraft:overworld} rule, which is what the pre-M40 build always used
     * (grass_block on top, dirt underneath) and what a persisted pre-M40 plan keeps.
     *
     * <p>Pure: this is the whole A/B decision of {@code noodle.randomSurface} and the value
     * {@code /infinity info} prints, so it is unit-testable without a live worldgen registry.
     */
    public static String noodleSurfaceMode(ResolvedPlan plan) {
        return plan.noodleRandomSurface() ? "random" : "overworld";
    }

    /**
     * Resolves the modern-biome keys recorded in a plan back to the canonical pool keys.
     *
     * <p>The plan stores plain ids so the JSON stays readable; a key that a future data pack dropped
     * from the pool (or a foreign vanilla biome) is skipped, exactly like the pre-M39 unknown-id
     * handling. Unknown entries never fail a build.
     */
    static List<ResourceKey<Biome>> modernBiomeKeysFromPlan(List<String> ids) {
        List<ResourceKey<Biome>> keys = new ArrayList<>(ids.size());
        for (String id : ids) {
            Identifier identifier;
            try {
                identifier = Identifier.parse(id);
            } catch (RuntimeException e) {
                InfinityMod.LOGGER.warn("[worldplan] plan lists an unparsable modern biome '{}'; "
                        + "ignoring it", id);
                continue;
            }
            for (ResourceKey<Biome> key : MODERN_BIOME_KEYS) {
                if (key.identifier().equals(identifier)) {
                    keys.add(key);
                    break;
                }
            }
        }
        return List.copyOf(keys);
    }

    /**
     * Builds the plan of the noodle kind (M28).
     *
     * <p>Everything that makes a random dimension a <i>random dimension</i> is reused: the same
     * {@link ClimateBiomeSource} (so the id's random biomes and climate points are intact), the same
     * {@link RandomNoiseChunkGenerator} wrapper (so the 20w14 random 32 features per {@code
     * _generated} biome, the wrapper structures and the vanilla noise-based structures keep working)
     * and the same generated-biome registry setup. Only the {@link NoiseGeneratorSettings} differ:
     * they are {@link NoodleNoise#settings}'s hollow-noodle graph, clamped to the overworld's
     * {@code -64..319} box.
     *
     * <p>The lush coin and the 26.3 modern-feature list do not apply to a noodle dimension: the
     * island body is stone/void and a grass/feature overlay would be a different world. They are
     * logged as {@code lush=false}/{@code modern=[]} and the plan reports {@code preset=noodle}.
     *
     * <h2>Surface (M40, user item 2)</h2>
     *
     * <p>Before M40 the noodles always used the noodle pack's fixed {@code minecraft:overworld}
     * material rule, i.e. the top of every noodle ribbon was {@code grass_block} over
     * {@code dirt}/{@code stone} — the same surface in every noodle dimension and on every biome.
     * A random noodle dimension now builds the exact same per-biome rule as every other random
     * dimension instead ({@link #noodleRandomSurfaceRule}): the generated biomes paint the
     * {@link RandomBiomeFactory#surface} top/filler/underwater triple, the vanilla-keyed biomes
     * keep the overworld preset rule, and the unconditional fallback is the noodle settings' own
     * {@code stone} (so the stone/void body of the pack is untouched). A plan recorded before M40,
     * and {@code noodle.randomSurface=false}, keeps the old fixed rule through
     * {@link ResolvedPlan#noodleRandomSurface()} — no surface seam against already generated
     * chunks.
     *
     * <p><b>M40 H2 (audit 106 §3.2)</b>: the 20w14 {@code SAFE_BLOCKS} pool contains {@code air}
     * and {@code water}/{@code lava}, and a noodle ribbon floats in air, so a raw air/fluid surface
     * would be a hole or a spreading fluid source. {@link #noodleSurfaces} therefore maps all three
     * drawn states through {@link #noodleSolidSurface} (air/fluid → {@code minecraft:stone},
     * everything else unchanged) <b>after</b> the RNG draw; ordinary random dimensions keep their
     * historical behavior exactly.
     */
    private static RandomWorldPlan createNoodle(RegistryAccess registries, DimensionSpec spec,
                                                GeneratorSpec generatorSpec, ClimateBiomeSource source,
                                                List<ClimateBiomeSource.KeyedClimate> table,
                                                ResolvedPlan plan) {
        BlockState ground = ShapeMaterial.terrainOrGlassFallback(
                net.jhjack.infinity.worldgen.BlockMapper.resolve(generatorSpec.groundBlock()));
        // M40: the material rule follows the persisted plan (old dimensions keep the pack's
        // overworld rule; a fresh noodle dimension gets the per-biome random surface and uses the
        // dimension's resolved ground block for the noodle body by default).
        List<RandomSurfaceRules.BiomeSurface> surfaces = plan.noodleRandomSurface()
                ? noodleSurfaces(table, ground)
                : List.of();
        Holder<MaterialRule> materialRule = plan.noodleRandomSurface()
                ? noodleRandomSurfaceRule(registries, table, surfaces, ground)
                : null;
        NoiseGeneratorSettings settings = plan.noodleRandomSurface()
                ? NoodleNoise.settings(registries, ground, materialRule)
                : NoodleNoise.settings(registries, materialRule);
        // M42-B: same deep-lava-sea removal as every other random dimension. This is what restores
        // the noodle pack's own intent: with sea_level=-55 and default_fluid=water the pack's bottom
        // 9 layers are water, not the hard-coded y<=-55 lava the 26.3 picker injected.
        DeepLavaSeas.registerRandomDimension(settings);
        Holder<NoiseGeneratorSettings> settingsHolder = Holder.direct(settings);
        // The generated biomes of a random dimension get their random carvers attached here; a noodle
        // dimension has the same synthetic biomes, so its decoration must be set up the same way.
        net.jhjack.infinity.worldgen.RandomFeatureFactory.configureCarvers(
                registries.lookupOrThrow(Registries.CARVER));
        RandomNoiseChunkGenerator generator = new RandomNoiseChunkGenerator(
                source, settingsHolder, spec.generatorSeed(), plan.generatorType(),
                null, List.of(), true);
        installDimensionContext(generator, spec.id(), plan.generatorType(), settings);
        String surfaceMode = noodleSurfaceMode(plan);
        InfinityMod.LOGGER.info("[worldplan] noodle=true id={} seed={} type={} preset={} "
                        + "noise=({},{}) maxY={} seaLevel={} aquifers=off surface={} material={} "
                        + "surfaceUpperBound={} boat=razor(ore_vein_a,ore_vein_b) biomes={} "
                        + "climatePoints={} biomeSurfaces=[{}]",
                spec.id(), spec.generatorSeed(), generatorTypeName(plan.generatorType()),
                NoodleDimensions.PRESET_NAME,
                NoodleDimensions.MIN_Y, NoodleDimensions.HEIGHT, NoodleDimensions.MAX_Y,
                NoodleDimensions.SEA_LEVEL, surfaceMode,
                plan.noodleRandomSurface() ? "perBiome(SAFE_BLOCKS)" : "overworld(grass/dirt/stone)",
                (int) NoodleDimensions.SURFACE_UPPER_BOUND,
                table.size(), source.pointCount(),
                plan.noodleRandomSurface() ? RandomSurfaceRules.describe(surfaces) : "-");
        return new RandomWorldPlan(spec, generatorSpec, source, generator, settings,
                List.of(), NoodleDimensions.PRESET_NAME, NoiseGeneratorSettings.OVERWORLD,
                table.size(), false, List.of(), RandomSurfaceRules.Substrate.NONE, true, false, plan);
    }

    /**
     * The per-biome 20w14 surfaces of a noodle dimension (M40) — the same list every other random
     * dimension builds, with the noodle settings' {@code stone} as the id-less/fallback ground and
     * no lush overlay and no substrate bands (a noodle dimension has no modern features).
     *
     * <p><b>M40 H2 (audit 106 §3.2)</b>: every drawn state goes through {@link #noodleSolidSurface}
     * before it reaches the noodle material rule. The 20w14 {@code SAFE_BLOCKS} pool contains
     * {@code air} (index 0) and {@code water}/{@code lava}; {@link RandomSurfaceRules#modelHeavySafe}
     * deliberately keeps air and fluids, which is fine for an ordinary random dimension but would
     * put holes / water / lava sources on the <b>floating</b> noodle ribbons (fluid sources can then
     * spread from a ribbon edge). The mapping is a post-draw, RNG-free substitution, so every other
     * random dimension keeps the historical draw unchanged.
     */
    static List<RandomSurfaceRules.BiomeSurface> noodleSurfaces(
            List<ResourceKey<Biome>> keys, List<Integer> oldIds) {
        return noodleSurfaces(keys, oldIds, Blocks.STONE.defaultBlockState());
    }

    /**
     * Noodle per-biome surfaces using {@code ground} for id-less fallback entries and air/fluid
     * substitutions.
     */
    static List<RandomSurfaceRules.BiomeSurface> noodleSurfaces(
            List<ResourceKey<Biome>> keys, List<Integer> oldIds, BlockState ground) {
        BlockState fallbackGround = ground != null ? ground : Blocks.STONE.defaultBlockState();
        List<RandomSurfaceRules.BiomeSurface> drawn = RandomSurfaceRules.surfaces(keys, oldIds,
                fallbackGround, false, RandomSurfaceRules.Substrate.NONE);
        List<RandomSurfaceRules.BiomeSurface> surfaces = new ArrayList<>(drawn.size());
        for (RandomSurfaceRules.BiomeSurface surface : drawn) {
            // The drawn 1.16 names are kept for logs/biomeSurfaces; only the runtime states are
            // degraded. A name such as "air"/"water"/"lava" therefore still appears in the
            // [worldplan] biomeSurfaces list, but the rule paints fallbackGround for it.
            surfaces.add(new RandomSurfaceRules.BiomeSurface(surface.key(), surface.topName(),
                    surface.fillerName(), surface.underwaterName(),
                    noodleSolidSurface(surface.top(), fallbackGround),
                    noodleSolidSurface(surface.filler(), fallbackGround),
                    noodleSolidSurface(surface.underwater(), fallbackGround),
                    surface.substrate()));
        }
        return List.copyOf(surfaces);
    }

    /**
     * M40 H2: maps one drawn noodle surface state to a solid, non-fluid block.
     *
     * <p>{@code air} (including cave/void air) and any block carrying a fluid state ({@code water},
     * {@code lava}) become {@code minecraft:stone}; every other state is returned unchanged.
     *
     * @param state the drawn state (never {@code null} for a well-formed surface)
     * @return the same state, or {@code minecraft:stone} for air/fluids
     */
    public static BlockState noodleSolidSurface(BlockState state) {
        return noodleSolidSurface(state, Blocks.STONE.defaultBlockState());
    }

    /**
     * Replaces {@code air} or fluid states with {@code fallback}; returns all solid states as-is.
     */
    public static BlockState noodleSolidSurface(BlockState state, BlockState fallback) {
        if (state.isAir() || !state.getFluidState().isEmpty()) {
            return fallback != null ? fallback : Blocks.STONE.defaultBlockState();
        }
        return state;
    }

    /**
     * The per-biome surfaces of a noodle dimension's biome table (see the M40 H2 variant above).
     */
    private static List<RandomSurfaceRules.BiomeSurface> noodleSurfaces(
            List<ClimateBiomeSource.KeyedClimate> table, BlockState ground) {
        List<ResourceKey<Biome>> keys = new ArrayList<>(table.size());
        List<Integer> oldIds = new ArrayList<>(table.size());
        for (ClimateBiomeSource.KeyedClimate entry : table) {
            keys.add(entry.key());
            oldIds.add(entry.oldId());
        }
        return noodleSurfaces(keys, oldIds, ground);
    }

    /**
     * The material rule of a M40 noodle dimension: per-biome random surfaces for the generated
     * biomes ({@link RandomSurfaceRules}), the {@code minecraft:overworld} preset rule for the
     * vanilla-keyed biomes, and the dimension's resolved ground block as the unconditional
     * fallback.
     *
     * <p>{@code bedrockFloor=true} keeps the {@code -64..-60} bedrock layer the overworld rule the
     * port replaced had, so the bottom of the world looks the same as before M40.
     */
    private static Holder<MaterialRule> noodleRandomSurfaceRule(
            RegistryAccess registries, List<ClimateBiomeSource.KeyedClimate> table,
            List<RandomSurfaceRules.BiomeSurface> surfaces, BlockState ground) {
        Registry<Biome> biomes = registries.lookupOrThrow(Registries.BIOME);
        List<ResourceKey<Biome>> vanillaKeys = new ArrayList<>();
        for (ClimateBiomeSource.KeyedClimate entry : table) {
            if (!net.jhjack.infinity.worldgen.RandomBiomeRegistry.isGeneratedKey(entry.key())) {
                vanillaKeys.add(entry.key());
            }
        }
        return RandomSurfaceRules.forTerrain(surfaces, vanillaKeys, biomes,
                ground,
                NoodleNoise.overworldMaterialRule(registries).value(), true);
    }

    /**
     * Builds the plan of the line/plane kind (M37).
     *
     * <p>The world is an <b>air box</b> plus one deterministic placed feature: an unbounded family of
     * straight lines and planes with different slopes, normals and thicknesses, written by
     * {@link net.jhjack.infinity.worldgen.feature.LinePlaneFeature} from
     * {@link LinePlaneGeometry}. The chosen route (air terrain + feature) instead of a custom
     * {@code DensityFunction} is documented in {@code docs/research/76-line-plane-dimension.md}.
     *
     * <h2>What is reused, what is dropped</h2>
     * The {@link ClimateBiomeSource} is reused, so the dimension still has its 20w14 random biomes,
     * climate points, sky colour and everything the level stem needs. The decoration is <b>not</b> the
     * 20w14 random one: 32 random features on top of an air world would scatter trees, lakes and
     * springs through the geometry and, worse, some of them (a random-block "ore", a sand column)
     * would rain falling blocks and item entities into it. So the plan passes
     * {@code lush=false}, an empty modern list and a {@link RandomSurfaceRules.Substrate#NONE} — the
     * special-dimension treatment 20w14 gave its own gimmick worlds.
     *
     * <p>The material is the dimension's drawn ground block mapped through
     * {@link net.jhjack.infinity.worldgen.shape.ShapeMaterial#solidFallback}, i.e. always an
     * occluding, block-entity-free full block: the geometry must be readable at a glance and must not
     * carry a block entity per written block (the M36.10 lesson).
     */
    private static RandomWorldPlan createLinePlane(RegistryAccess registries, DimensionSpec spec,
                                                   GeneratorSpec generatorSpec,
                                                   ClimateBiomeSource source,
                                                   List<ClimateBiomeSource.KeyedClimate> table,
                                                   ResolvedPlan plan) {
        BlockState material = net.jhjack.infinity.worldgen.shape.ShapeMaterial.solidFallback(
                net.jhjack.infinity.worldgen.BlockMapper.resolve(generatorSpec.groundBlock()));
        NoiseGeneratorSettings settings = LinePlaneNoise.settings(registries, material);
        // M42-B: registered like every random dimension; the line/plane sea level is minY, so the
        // replacement is a no-op there (no y is below the sea level) - the registration keeps the
        // rule "a random dimension never gets the hard-coded deep lava sea".
        DeepLavaSeas.registerRandomDimension(settings);
        Holder<NoiseGeneratorSettings> settingsHolder = Holder.direct(settings);
        net.jhjack.infinity.worldgen.RandomFeatureFactory.configureCarvers(
                registries.lookupOrThrow(Registries.CARVER));
        // M39: the materials come from the dimension's own random pool (per family / per region /
        // dyed), see LinePlaneFeature#materials and docs/research/91-lineplane-fixes.md. The single
        // material below is still the fallback used by LinePlaneNoise's settings.
        LinePlaneFeature feature = LinePlaneFeature.materials(spec.id(), generatorSpec,
                plan.linePlaneBiomeMaterials());
        Holder<PlacedFeature> placed = Holder.direct(new PlacedFeature(
                Holder.direct(feature), LinePlanePlacement.placement()));
        // M39 (user item 2): by default the line/plane dimension keeps the normal per-biome
        // decoration on top of the geometry (the user wants shapes/features/biome variation there).
        // The geometry stays in LOCAL_MODIFICATIONS; the rest is the ordinary FeatureIntegration
        // merge. Old (persisted) dimensions keep decoration=false and stay geometry-only.
        boolean decoration = plan.linePlaneDecoration();
        List<ModernFeatures.Pick> modern = decoration && InfinityConfig.featurePoolAll()
                ? ModernFeatures.resolve(registries.lookupOrThrow(Registries.PLACED_FEATURE),
                        plan.modernFeatures(), spec.generatorSeed())
                : List.of();
        RandomNoiseChunkGenerator generator = new RandomNoiseChunkGenerator(
                source, settingsHolder, spec.generatorSeed(), plan.generatorType(),
                null, modern.stream().map(ModernFeatures.Pick::feature).toList(), false, placed,
                decoration);
        generator.terrainMaterials(feature.materialMode() == LinePlaneMaterials.Mode.SINGLE
                ? List.of(feature.fallbackMaterial()) : feature.paletteStates());
        installDimensionContext(generator, spec.id(), plan.generatorType(), settings);
        InfinityMod.LOGGER.info("[worldplan] linePlane=true id={} seed={} type={} preset={} "
                        + "box=({},{}) maxY={} material={} families={} budget={}/chunk biomes={} "
                        + "climatePoints={} decoration={} biomeMaterials={} modern={}",
                spec.id(), spec.generatorSeed(), generatorTypeName(plan.generatorType()),
                LinePlaneDimensions.PRESET_NAME, LinePlaneDimensions.MIN_Y,
                LinePlaneDimensions.HEIGHT, LinePlaneDimensions.MAX_Y,
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(material.getBlock()),
                LinePlaneGeometry.families(spec.id()).size(),
                LinePlaneGeometry.MAX_BLOCKS_PER_CHUNK, table.size(), source.pointCount(),
                decoration, plan.linePlaneBiomeMaterials(),
                decoration ? ModernFeatures.describe(modern) : "[]");
        return new RandomWorldPlan(spec, generatorSpec, source, generator, settings,
                List.of(), LinePlaneDimensions.PRESET_NAME, NoiseGeneratorSettings.OVERWORLD,
                table.size(), false, List.of(), RandomSurfaceRules.Substrate.NONE, false, true, plan);
    }

    // ---------------------------------------------------------------------------------------
    // Modern 26.3 biomes (M36)
    // ---------------------------------------------------------------------------------------

    /** {@code -Dinfinity.randomBiomes.modern=false} disables the 26.3-only biome pool (default on). */
    public static final String MODERN_BIOMES_PROPERTY = "infinity.randomBiomes.modern";

    /**
     * Salt of the modern-biome coin: ASCII {@code "MODERNBI"} (first eight bytes of
     * {@code MODERNBIOME}).
     *
     * <p>Deliberately independent of the other deterministic coins of a dimension
     * ({@link #LUSH_SALT} {@code "LUSH"}, the sky-islands constant, {@code ModernFeatures.MODERN_SALT}
     * {@code "MODERNL1"}), so the biome list is not correlated with them.
     */
    public static final long MODERN_BIOME_SALT = 0x4D4F4445524E4249L;

    /** Minimum number of 26.3-only biomes appended to a random dimension. */
    public static final int MODERN_BIOME_MIN_PICKS = 1;

    /** Maximum number of 26.3-only biomes appended to a random dimension. */
    public static final int MODERN_BIOME_MAX_PICKS = 3;

    /**
     * First reserved 1.16-style id of the modern biome entries: {@value #MODERN_OLD_ID_BASE}.
     *
     * <p>20w14's biome registry maps ids {@code 0..175} (81 registered biomes; see
     * {@link BiomeMap}), so 100000 is far outside every id a dimension can draw. The reserved id is
     * the only thing the climate table uses it for: {@code ClimateBiomeSource.keyFor(100000)} would
     * map to {@code _generated:100000}, which is exactly why {@link #biomeTable} builds the modern
     * entries directly from their vanilla keys instead of going through that resolver.
     */
    public static final int MODERN_OLD_ID_BASE = 100_000;

    /**
     * The candidate pool, in canonical order: 26.3-only overworld biomes.
     *
     * <p>All fourteen were checked against 26.3's {@code data/minecraft/worldgen/biome/*.json}
     * (67 vanilla biomes). Nether and End biomes and {@code the_void} are deliberately absent: a
     * random dimension's climate field is a surface/overworld climate field, and its noise preset may
     * already be the nether or the end.
     *
     * <p>This order defines both the reserved id of each entry
     * ({@code MODERN_OLD_ID_BASE + index}) and the shuffle of {@link #modernBiomeKeys(long)}, so it
     * must never be reordered casually (a reorder changes which dimension gets which biome and the
     * climate points of the entries, though not the 1-3 distribution).
     */
    public static final List<String> MODERN_BIOME_IDS = List.of(
            "cherry_grove",
            "mangrove_swamp",
            "deep_dark",
            "lush_caves",
            "dripstone_caves",
            "meadow",
            "grove",
            "snowy_slopes",
            "jagged_peaks",
            "frozen_peaks",
            "stony_peaks",
            "pale_garden",
            "sulfur_caves",
            "dappled_forest");

    /** The pool as {@code minecraft:} keys, in the canonical order of {@link #MODERN_BIOME_IDS}. */
    private static final List<ResourceKey<Biome>> MODERN_BIOME_KEYS = modernBiomeKeyPool();

    private static List<ResourceKey<Biome>> modernBiomeKeyPool() {
        List<ResourceKey<Biome>> keys = new ArrayList<>(MODERN_BIOME_IDS.size());
        for (String id : MODERN_BIOME_IDS) {
            keys.add(ResourceKey.create(Registries.BIOME,
                    Identifier.fromNamespaceAndPath("minecraft", id)));
        }
        return List.copyOf(keys);
    }

    /**
     * {@code true} while the modern biome pool is enabled (the default).
     *
     * <p>Read dynamically with {@link System#getProperty(String, String)} — not cached in a static
     * final — so a test (and a launcher passing {@code -Dinfinity.randomBiomes.modern=false}) can flip
     * it independently of when this class was first loaded. {@code InfinityConfig} is deliberately
     * not involved: this is a pure worldgen derivation, like the void/flat/amplified coins.
     */
    public static boolean modernBiomesEnabled() {
        return !"false".equalsIgnoreCase(System.getProperty(MODERN_BIOMES_PROPERTY, "true"));
    }

    /** The 14 candidate keys, in canonical order (diagnostics and tests). */
    public static List<ResourceKey<Biome>> modernBiomeCandidates() {
        return MODERN_BIOME_KEYS;
    }

    /**
     * The 1–3 distinct 26.3-only biomes of one dimension.
     *
     * <p>Pure function of {@code generatorSeed}: SplitMix64 finalisation over
     * {@link #MODERN_BIOME_SALT} gives the count, a second stream of the same finaliser shuffles the
     * canonical pool indices (Fisher-Yates), the first {@code count} are taken and sorted back into
     * canonical order, so a log line reads the same for the same dimension every time. No
     * {@code java.util.Random} state, no dimension RNG draw, no registry, no cache.
     *
     * <p>The switch {@link #MODERN_BIOMES_PROPERTY} is <b>not</b> applied here; use
     * {@link #activeModernBiomeKeys(long)} for the value a dimension really gets.
     *
     * @param generatorSeed {@code DimensionSpec#generatorSeed()}
     * @return 1–3 distinct keys from {@link #modernBiomeCandidates()}, in canonical pool order
     */
    public static List<ResourceKey<Biome>> modernBiomeKeys(long generatorSeed) {
        int[] range = PlanTuning.modernBiomeCountRange();
        return modernBiomeKeys(generatorSeed, range[0], range[1]);
    }

    /**
     * The pre-M39 1..3 picks, independent of the {@code biome.modern.count.*} config; used by the
     * historical resolver so an old visited dimension keeps the biome suffix it was generated with.
     */
    public static List<ResourceKey<Biome>> modernBiomeKeysLegacy(long generatorSeed) {
        return modernBiomeKeys(generatorSeed, MODERN_BIOME_MIN_PICKS, MODERN_BIOME_MAX_PICKS);
    }

    /** The pre-M39 2..4 modern-feature ids, independent of the {@code feature.modern.count.*} config. */
    public static List<String> modernFeatureIdsLegacy(long generatorSeed) {
        return ModernFeatures.pickIds((int) generatorSeed);
    }

    private static List<ResourceKey<Biome>> modernBiomeKeys(long generatorSeed, int minPicks,
                                                             int maxPicks) {
        List<ResourceKey<Biome>> pool = MODERN_BIOME_KEYS;
        long state = Seeds.mix64(MODERN_BIOME_SALT ^ generatorSeed);
        int count = minPicks + Math.floorMod((int) (state >>> 33),
                Math.max(1, maxPicks - minPicks + 1));
        count = Math.min(count, pool.size());

        int[] order = new int[pool.size()];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        for (int i = order.length - 1; i > 0; i--) {
            // One independent SplitMix64 draw per slot; the slot index is part of the salt so the
            // shuffle cannot degenerate into a fixed rotation for some seeds.
            state = Seeds.mix64(state ^ 0x9E3779B97F4A7C15L * (i + 1L));
            int j = Math.floorMod((int) (state >>> 32), i + 1);
            int swapped = order[i];
            order[i] = order[j];
            order[j] = swapped;
        }
        int[] chosen = Arrays.copyOf(order, count);
        Arrays.sort(chosen);

        List<ResourceKey<Biome>> picked = new ArrayList<>(count);
        for (int index : chosen) {
            picked.add(pool.get(index));
        }
        return List.copyOf(picked);
    }

    /** The modern keys the dimension really appends: empty while the feature is switched off. */
    public static List<ResourceKey<Biome>> activeModernBiomeKeys(long generatorSeed) {
        return modernBiomesEnabled() ? modernBiomeKeys(generatorSeed) : List.of();
    }

    /**
     * The reserved id of a modern key: {@code MODERN_OLD_ID_BASE + canonicalPoolIndex}, or {@code -1}
     * for a key outside the pool.
     */
    public static int modernOldId(ResourceKey<Biome> key) {
        int index = MODERN_BIOME_KEYS.indexOf(key);
        return index < 0 ? -1 : MODERN_OLD_ID_BASE + index;
    }

    /** {@code [minecraft:cherry_grove, minecraft:deep_dark]} — payload of the log/info lines. */
    public static String describeModernBiomes(List<ResourceKey<Biome>> keys) {
        List<String> ids = new ArrayList<>(keys.size());
        for (ResourceKey<Biome> key : keys) {
            ids.add(key.identifier().toString());
        }
        return "[" + String.join(", ", ids) + "]";
    }

    // ---------------------------------------------------------------------------------------
    // Biome table
    // ---------------------------------------------------------------------------------------

    /**
     * The 20w14-only biome table of a dimension: its own plan biomes first, then the extra vanilla
     * biomes of step 19. This overload does <b>not</b> append the 26.3-only biomes; it is the table
     * {@link #biomeTable(BiomeClimatePlan, List, List, long)} extends and is kept for callers/tests
     * that need the unmodified 20w14 table.
     */
    public static List<ClimateBiomeSource.KeyedClimate> biomeTable(
            BiomeClimatePlan climate, List<ResourceKey<Biome>> planKeys, List<Integer> planOldIds) {
        return biomeTable(climate, planKeys, planOldIds, List.of());
    }

    /**
     * The biome table of a dimension, including the 26.3-only biomes (M36).
     *
     * <p>Identical to {@link #biomeTable(BiomeClimatePlan, List, List)} followed by one
     * {@link ClimateBiomeSource.KeyedClimate} per {@link #activeModernBiomeKeys(long) entry}: the
     * reserved id {@code MODERN_OLD_ID_BASE + poolIndex} and the stable
     * {@link BiomeClimatePlan#derivedPoints(int)} of that id. The 20w14 entries keep their order,
     * ids and climate points — the appended list is a strict suffix, so the existing selection
     * behaviour of a dimension without modern biomes is unchanged.
     *
     * @param generatorSeed {@code DimensionSpec#generatorSeed()}; only the modern suffix depends on
     *                      it, the 20w14 part does not
     */
    public static List<ClimateBiomeSource.KeyedClimate> biomeTable(
            BiomeClimatePlan climate, List<ResourceKey<Biome>> planKeys, List<Integer> planOldIds,
            long generatorSeed) {
        return biomeTable(climate, planKeys, planOldIds, activeModernBiomeKeys(generatorSeed));
    }

    private static List<ClimateBiomeSource.KeyedClimate> biomeTable(
            BiomeClimatePlan climate, List<ResourceKey<Biome>> planKeys, List<Integer> planOldIds,
            List<ResourceKey<Biome>> modernKeys) {
        Map<Integer, List<BiomeClimatePlan.ClimatePoint>> byId = climate.climateByBiomeId();
        Map<ResourceKey<Biome>, ClimateBiomeSource.KeyedClimate> entries = new LinkedHashMap<>();
        for (int i = 0; i < planKeys.size(); i++) {
            ResourceKey<Biome> key = planKeys.get(i);
            int oldId = i < planOldIds.size() ? planOldIds.get(i) : -1;
            List<BiomeClimatePlan.ClimatePoint> points = oldId >= 0 && byId.containsKey(oldId)
                    ? byId.get(oldId)
                    : BiomeClimatePlan.derivedPoints(oldId >= 0 ? oldId : key.hashCode());
            entries.putIfAbsent(key, new ClimateBiomeSource.KeyedClimate(key, oldId, points));
        }
        // Step 19 appends registered vanilla biomes on top of the map; their ids are not part of the
        // dimension's own biome plan, so add them here (in draw order, duplicates collapse).
        Set<Integer> extras = new LinkedHashSet<>();
        for (BiomeClimatePlan.BiomeClimate extra : climate.extraBiomes()) {
            extras.add(extra.oldId());
        }
        for (int oldId : extras) {
            ResourceKey<Biome> key = ClimateBiomeSource.keyFor(oldId);
            List<BiomeClimatePlan.ClimatePoint> points = byId.containsKey(oldId)
                    ? byId.get(oldId)
                    : BiomeClimatePlan.derivedPoints(oldId);
            entries.putIfAbsent(key, new ClimateBiomeSource.KeyedClimate(key, oldId, points));
        }
        // M36: append the 26.3-only biomes after the complete 20w14 table. Their keys are vanilla
        // keys, so the late surface-rule/decoration paths treat them like the step-19 vanilla biomes
        // (own vanilla generation settings, preset material rule inside the surface band) and never
        // as _generated:<id>. The reserved id only feeds derivedPoints; it never goes through
        // ClimateBiomeSource.keyFor, which would turn it into _generated:100000.
        for (ResourceKey<Biome> key : modernKeys) {
            int oldId = modernOldId(key);
            if (oldId < 0) {
                continue;
            }
            entries.putIfAbsent(key, new ClimateBiomeSource.KeyedClimate(
                    key, oldId, BiomeClimatePlan.derivedPoints(oldId)));
        }
        return List.copyOf(entries.values());
    }

    /**
     * The vanilla 26.3 preset a 20w14 generator type corresponds to.
     *
     * <p>This is the <i>family</i> mapping and is kept for the callers that only have an int
     * (diagnostics). A floating dimension has two styles; use {@link #presetFor(DimensionSpec)} to get
     * the one the dimension actually generates with.
     */
    /** System property that disables the rare void dimensions (default on). */
    public static final String VOID_PROPERTY = "infinity.voidDimensions";

    private static final boolean VOID_ENABLED =
            !"false".equalsIgnoreCase(System.getProperty(VOID_PROPERTY, "true"));

    /** Independent SplitMix salt for the void-preset coin. */
    private static final long VOID_SALT = 0x564F4944L;

    /** Share of random dimensions that use the void preset (pre-M39 value; now a config key). */
    public static final double VOID_SHARE = 0.03D;

    /** System property that disables the rare flat dimensions (default on). */
    public static final String FLAT_PROPERTY = "infinity.flatDimensions";

    private static final boolean FLAT_ENABLED =
            !"false".equalsIgnoreCase(System.getProperty(FLAT_PROPERTY, "true"));

    private static final long FLAT_SALT = 0x464C4154L; // "FLAT"

    /** Share of random dimensions that use the flat preset. */
    public static final double FLAT_SHARE = 0.02D;

    /** System property that disables the rare amplified surface dimensions (default on). */
    public static final String AMPLIFIED_PROPERTY = "infinity.amplifiedDimensions";

    private static final boolean AMPLIFIED_ENABLED =
            !"false".equalsIgnoreCase(System.getProperty(AMPLIFIED_PROPERTY, "true"));

    private static final long AMPLIFIED_SALT = 0x414D504CL; // "AMPL"

    /** Share of *surface* random dimensions that use 26.3's {@code amplified} preset. */
    public static final double AMPLIFIED_SHARE = 0.05D;

    /**
     * Whether this dimension uses the void preset.
     *
     * <p>26.3's {@code NoiseGeneratorSettings} presets are all terrain-shaped; a void world is a
     * router whose {@code finalDensity} is a negative constant (air) and whose climate functions are
     * constants, i.e. the "empty" end of the density graph. It is a separate coin from the terrain
     * tuning (independent salt), so a void dimension is rare (~3 %) and the rest of the spec - biomes,
     * features, structures, sky - is unchanged.
     *
     * <p>Only random dimensions call this; the hand-coded G dimensions build their own generators.
     */
    public static boolean voidDimension(DimensionSpec spec) {
        return VOID_ENABLED
                && TerrainTuning.uniform(spec.id(), VOID_SALT) < PlanTuning.voidShare();
    }

    /** The air-only router used by {@link #voidDimension(DimensionSpec)}; public for test dimensions. */
    public static NoiseRouter voidRouter() {
        DensityFunction zero = DensityFunctions.constant(0.0F);
        return new NoiseRouter(zero, zero, zero, zero, zero, zero, zero,
                DensityFunctions.constant(-1.0F));
    }

    /**
     * Whether this dimension uses the flat preset (a horizontal ground plane at y≈64).
     *
     * <p>The void rule wins if both coins hit (the builder checks void first); this method only
     * answers the flat coin, so diagnostics can show both independent votes.
     */
    public static boolean flatDimension(DimensionSpec spec) {
        return FLAT_ENABLED
                && TerrainTuning.uniform(spec.id(), FLAT_SALT) < PlanTuning.flatShare();
    }

    /**
     * The flat router: a linear {@code y} gradient from solid at y=-64 to air at y=192, which crosses
     * zero at y=64. Every climate member stays constant, so a flat world still gets the spec's
     * random biomes/features/sky; the surface rule paints the top layer of the plane.
     */
    /** The flat router; public so the test dimensions can reuse the exact same plane. */
    public static NoiseRouter flatRouter() {
        DensityFunction zero = DensityFunctions.constant(0.0F);
        DensityFunction ground = new net.minecraft.world.level.levelgen.densityfunction.generator
                .GradientFunction(
                        net.minecraft.core.Direction.Axis.Y,
                        net.minecraft.world.level.levelgen.densityfunction.TilingMode.CLAMP_TO_EDGE,
                        -64, 192, 1.0F, -1.0F);
        return new NoiseRouter(zero, zero, zero, zero, zero, zero, zero, ground);
    }

    /**
     * Whether this dimension uses the amplified preset.
     *
     * <p>{@code NoiseGeneratorSettings.AMPLIFIED} is 26.3's own extreme-terrain preset; picking it
     * for ~5 % of surface dimensions is the closest built-in equivalent of the old "amplified / far
     * lands" world type. The void/flat coins take precedence (the builder replaces the router in
     * those cases anyway, but a log line should not claim two presets at once).
     */
    public static boolean amplifiedFor(DimensionSpec spec) {
        return AMPLIFIED_ENABLED
                && spec.generatorType() == DimensionSpec.GENERATOR_SURFACE
                && !voidDimension(spec)
                && !flatDimension(spec)
                && TerrainTuning.uniform(spec.id(), AMPLIFIED_SALT) < PlanTuning.amplifiedShare();
    }

    /** System property that disables the rare single-biome dimensions (default on). */
    public static final String SINGLE_BIOME_PROPERTY = "infinity.singleBiomeDimensions";

    private static final boolean SINGLE_BIOME_ENABLED =
            !"false".equalsIgnoreCase(System.getProperty(SINGLE_BIOME_PROPERTY, "true"));

    private static final long SINGLE_BIOME_SALT = 0x53494E47L; // "SING"

    /** Share of random dimensions reduced to one biome. */
    public static final double SINGLE_BIOME_SHARE = 0.03D;

    /** Whether this dimension is reduced to a single biome. */
    public static boolean singleBiome(DimensionSpec spec) {
        return SINGLE_BIOME_ENABLED
                && TerrainTuning.uniform(spec.id(), SINGLE_BIOME_SALT) < PlanTuning.singleBiomeShare();
    }

    public static ResourceKey<NoiseGeneratorSettings> presetFor(int generatorType) {
        return switch (generatorType) {
            case DimensionSpec.GENERATOR_CAVES -> NoiseGeneratorSettings.NETHER;
            case DimensionSpec.GENERATOR_FLOATING -> NoiseGeneratorSettings.END;
            default -> NoiseGeneratorSettings.OVERWORLD;
        };
    }

    /**
     * {@code overworld} / {@code nether} / {@code end}, for logs.
     *
     * <p>An int cannot tell the two floating styles apart, so this returns the family name
     * {@code end}; {@link #presetName(DimensionSpec)} returns the real one.
     */
    public static String presetName(int generatorType) {
        return switch (generatorType) {
            case DimensionSpec.GENERATOR_CAVES -> "nether";
            case DimensionSpec.GENERATOR_FLOATING -> "end";
            default -> "overworld";
        };
    }

    // ---------------------------------------------------------------------------------------
    // The two floating styles
    // ---------------------------------------------------------------------------------------

    /**
     * Denominator of the sky-islands / End coin: <b>3 of every 4 floating dimensions</b> are sky
     * islands, the fourth keeps the vanilla End.
     */
    public static final int SKY_ISLANDS_IN = 4;

    /**
     * {@code min_y} of every {@code FLOATING} dimension (M36.4: aligned with the other presets).
     *
     * <p>Historically {@code 0}, because both 26.3 floating presets ({@code floating_islands} and
     * {@code end}) declare {@code min_y: 0}. M36.4 aligns every preset on the overworld shape
     * ({@code -64} / {@code 384}), so a floating dimension has the same vertical space as a surface,
     * caves or noodle one. Consequences:
     * <ul>
     *   <li>y&lt;0 structures (trial chambers -40..-20, ancient city -27) can now be placed in a
     *       floating dimension instead of silently failing;</li>
     *   <li>the density functions of both presets are absolute-Y, so the islands stay in their
     *       designed band and the extra layers below/above are air (the world is simply taller).</li>
     * </ul>
     */
    public static final int FLOATING_MIN_Y = -64;

    /**
     * Height of every {@code FLOATING} dimension (M36.4: {@code 384}, the overworld height).
     *
     * <p>One shape for both floating styles means the dimension type can never desync from the
     * preset {@link #floatingPreset(DimensionSpec)} picks. See {@link #FLOATING_MIN_Y}.
     */
    public static final int FLOATING_HEIGHT = 384;

    /**
     * The random top height of a {@code CAVES} (nether-like) dimension.
     *
     * <p>Vanilla's nether stops at y=128; random dimensions use 128/192/256 (a deterministic choice
     * from the generator seed) so the roof/bedrock layer and the amount of vertical space differ
     * between dimensions. {@code DimensionTypeFactory} and {@link #create} must both use
     * {@link #caveCeiling(DimensionSpec)}.
     */
    private static final int[] CAVE_CEILINGS_LOCAL = {128, 192, 256};

    /** The pre-M39 three-step ceiling table, kept public for the historical plan resolver. */
    public static final int[] CAVE_CEILING_STEPS = CAVE_CEILINGS_LOCAL;

    /** Deterministic top height of a caves dimension: three steps over the configured range. */
    public static int caveCeiling(DimensionSpec spec) {
        int[] range = PlanTuning.caveCeilingRange();
        if (range[0] == range[1]) {
            return range[0];
        }
        int step = Math.floorMod(spec.generatorSeed(), CAVE_CEILING_STEPS.length);
        return range[0] + (int) Math.round(step * (range[1] - range[0]) / 2.0D);
    }

    /** {@code logical_height} of every {@code FLOATING} dimension (M36.4: the full 384). */
    public static final int FLOATING_LOGICAL_HEIGHT = 384;

    /**
     * The 26.3 preset of a {@code FLOATING} ({@code generatorType == 2}) dimension.
     *
     * <p>20w14's {@code TheEndGeneratorSettings} is the End of 1.16: a central island surrounded by
     * mostly empty void. 26.3 has a second end-shaped preset, {@code minecraft:floating_islands},
     * whose density function has no central island at all — every landmass is an End-outer-island
     * style floater. That is the "sky realm" style, and it is what three quarters of the floating
     * dimensions get:
     *
     * <pre>
     * floatingPreset(spec) = skyIslands(spec) ? minecraft:floating_islands : minecraft:end
     * </pre>
     *
     * <p>The choice is a pure function of {@link DimensionSpec#generatorSeed()} (see
     * {@link #skyIslands(DimensionSpec)}), so the same dimension id always gets the same style, in
     * every session and on every machine, without storing anything.
     */
    public static ResourceKey<NoiseGeneratorSettings> floatingPreset(DimensionSpec spec) {
        return skyIslands(spec) ? NoiseGeneratorSettings.FLOATING_ISLANDS : NoiseGeneratorSettings.END;
    }

    /**
     * {@code true} for the sky-islands style, {@code false} for the vanilla End style.
     *
     * <p>A deterministic three-in-four draw on the dimension's {@code generatorSeed}.
     */
    public static boolean skyIslands(DimensionSpec spec) {
        return skyIslands(spec.generatorSeed());
    }

    /**
     * The coin itself, split out so it can be tested and reasoned about without a
     * {@link DimensionSpec}.
     *
     * <p>The seed comes out of the dimension RNG as a bare {@code nextInt()}, so {@code seed & 3}
     * would be correlated with the other fields drawn from the same stream; a SplitMix64 finalizer
     * mixes it first. Everything is 64-bit arithmetic on the seed, i.e. stable across JVMs and
     * platforms (the golden tests of this project rely on the same property).
     */
    public static boolean skyIslands(int generatorSeed) {
        long mixed = generatorSeed ^ 0x9E3779B97F4A7C15L;
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        mixed ^= mixed >>> 31;
        return Math.floorMod(mixed, PlanTuning.skyIslandsOneIn()) != 0;
    }

    /** {@code floating_islands} / {@code end} of a floating dimension, for logs. */
    public static String floatingPresetName(DimensionSpec spec) {
        return skyIslands(spec) ? "floating_islands" : "end";
    }

    /**
     * The preset of {@code spec}: the floating family is split by style, every other type keeps its
     * single preset.
     */
    public static ResourceKey<NoiseGeneratorSettings> presetFor(DimensionSpec spec) {
        if (amplifiedFor(spec)) {
            return NoiseGeneratorSettings.AMPLIFIED;
        }
        return spec.generatorType() == DimensionSpec.GENERATOR_FLOATING
                ? floatingPreset(spec)
                : presetFor(spec.generatorType());
    }

    /** {@code overworld} / {@code nether} / {@code floating_islands} / {@code end}, for logs. */
    public static String presetName(DimensionSpec spec) {
        if (amplifiedFor(spec)) {
            return "amplified";
        }
        return spec.generatorType() == DimensionSpec.GENERATOR_FLOATING
                ? floatingPresetName(spec)
                : presetName(spec.generatorType());
    }

    /**
     * The effective terrain style: the router-overriding styles ({@code void}, {@code flat}) take
     * precedence over the base preset name.
     *
     * <p>{@link #presetName(DimensionSpec)} deliberately keeps reporting the underlying
     * {@code NoiseGeneratorSettings} preset (a void dimension still uses, say, the nether preset's
     * settings before its router is replaced); {@code styleName} is what a player-facing line should
     * show.
     */
    public static String styleName(DimensionSpec spec) {
        if (voidDimension(spec)) {
            return "void";
        }
        if (flatDimension(spec)) {
            return "flat";
        }
        return presetName(spec);
    }

    /**
     * 20w14's {@code seaLevel = nextInt(128)} can produce 0, which 26.3 accepts but which would put
     * the sea below the noise floor of the overworld preset. The value is kept as drawn (the task's
     * contract is "the golden value"), only clamped into the world's buildable range.
     */
    static int clampSeaLevel(int seaLevel) {
        return Math.max(0, Math.min(127, seaLevel));
    }

    // ---------------------------------------------------------------------------------------
    // Accessors
    // ---------------------------------------------------------------------------------------

    public RandomNoiseChunkGenerator generator() {
        return generator;
    }

    public ClimateBiomeSource biomeSource() {
        return biomeSource;
    }

    public NoiseGeneratorSettings settings() {
        return settings;
    }

    public GeneratorSpec generatorSpec() {
        return generatorSpec;
    }

    /** M39: the resolved plan this world plan was built from. */
    public ResolvedPlan plan() {
        return plan;
    }

    public String presetName() {
        return presetName;
    }

    public ResourceKey<NoiseGeneratorSettings> presetKey() {
        return presetKey;
    }

    public List<RandomSurfaceRules.BiomeSurface> surfaces() {
        return surfaces;
    }

    /**
     * True when this dimension is lush: generated biomes get a grass surface, the fluid is water,
     * a SURFACE dimension uses the vanilla overworld sea level and the vanilla plains decoration is
     * merged into the generated biomes.
     *
     * <p>Exposed for {@code /infinity info} style diagnostics; the exact rules live in
     * {@link #lush(int, int)}, {@link RandomSurfaceRules#surfaces(List, List, BlockState, boolean)}
     * and {@link net.jhjack.infinity.worldgen.RandomFeatureFactory#settingsFor}.
     */
    public boolean lush() {
        return lush;
    }

    /**
     * True when this dimension is the M28 noodle kind: a hollow 3D noodle world built from the 26.3
     * noodle data pack's density graph, with the overworld's {@code -64..319} shape, stone/water at
     * {@code sea_level = -55} and no aquifers.
     *
     * <p>The id predicate is {@link NoodleDimensions#isNoodle(DimensionSpec)}; the graph is
     * {@link NoodleNoise#settings}. A noodle plan reports {@code preset=noodle} and bypasses all
     * terrain tuning, the lush coin and the 26.3 modern-feature list.
     */
    public boolean noodle() {
        return noodle;
    }

    /**
     * The 26.3 placed features this dimension adds to its generated biomes, in resolution order.
     *
     * <p>1–3 entries chosen by {@link ModernFeatures#pickIds(int)} from the dimension's
     * {@code generatorSeed} and resolved against the server's {@code PLACED_FEATURE} registry by
     * {@link ModernFeatures#resolve}. Always non-null; a data pack that dropped one of the features
     * simply yields fewer entries (a warning is logged once per missing id). The list is
     * <b>runtime-only</b>: it is not serialised and is re-derived from the same seed on every build.
     */
    public List<ModernFeatures.Pick> modernFeatures() {
        return modernFeatures;
    }

    /**
     * The deep substrate bands this dimension's generated biome branches paint, derived from
     * {@link #modernFeatures()} by {@link RandomSurfaceRules.Substrate#of}.
     *
     * <p>{@code sulfurBand} means every generated biome has a {@code minecraft:sulfur} layer 16..48
     * blocks above the world bottom (for {@code sulfur_pool}, {@code sulfur_spike_cluster} and
     * {@code rooted_sulfur_spring}); {@code stoneBand} means a {@code minecraft:stone} layer 8..48
     * blocks above the bottom (for the dripstone family). Both are {@code false} for a dimension
     * whose modern features need neither, in which case its material rule is identical to the
     * pre-M13.1 one. Runtime-only, like the feature list itself.
     */
    public RandomSurfaceRules.Substrate substrate() {
        return substrate;
    }

    public int seaLevel() {
        return settings.seaLevel();
    }

    public BlockState ground() {
        return settings.defaultBlock();
    }

    public BlockState fluid() {
        return settings.defaultFluid();
    }

    /** Number of biomes in the climate table (dimension biomes + extra vanilla ones). */
    public int tableSize() {
        return tableSize;
    }

    /**
     * The {@code [create]} log payload for the new path.
     *
     * <p>Kept as one line so an acceptance run can grep for `generator=NoiseBasedChunkGenerator`.
     * A noodle dimension appends {@code noodle=true} right after the generator name and reports its
     * actual preset ({@code noodle}); its ground/fluid are the noodle settings (stone/water), not the
     * spec's random block/fluid.
     */
    public String describe() {
        return "generator=NoiseBasedChunkGenerator"
                + (noodle ? " noodle=true" : "")
                + (plan.packedVoid()
                        ? " packed=true packedStructure="
                                + (plan.packedStructureId().isEmpty() ? "-" : plan.packedStructureId())
                        : "")
                + " type=" + spec.generatorTypeName()
                + " preset=" + presetName
                + " seed=" + spec.generatorSeed()
                + " seaLevel=" + seaLevel()
                + " ground=" + (noodle
                        ? blockId(settings.defaultBlock())
                        : generatorSpec.groundBlock() + " -> " + blockId(settings.defaultBlock()))
                + " fluid=" + (plan.packedVoid()
                        ? "minecraft:air"
                        : noodle
                                ? blockId(settings.defaultFluid())
                                : lush ? "minecraft:water"
                                        : BlockMapper.display(generatorSpec.liquidBlock()))
                + (noodle ? " (noodle)"
                        : plan.packedVoid() ? " (packed void)"
                                : lush ? " (lush)"
                                        : generatorSpec.liquidIsFluid() ? " (fluid)" : " (solid liquid)")
                + " lush=" + lush
                + " biomes=" + tableSize
                + " climatePoints=" + biomeSource.pointCount()
                + " noises=[" + biomeSource.describeNoises() + "]"
                + " surfaceRules=" + surfaces.size();
    }

    /** {@code minecraft:stone} style id of a state, for logs; never throws. */
    public static String blockId(BlockState state) {
        var key = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return key == null ? state.toString() : key.toString();
    }

    @Override
    public String toString() {
        return "RandomWorldPlan[" + presetName + ", " + tableSize + " biomes, seed "
                + spec.generatorSeed() + "]";
    }

    /** Unused import guard: {@link InfinityMod} is the mod logger used by the callers. */
    static void logCreated(int id, String description) {
        InfinityMod.LOGGER.debug("[create] random world plan {}: {}", id, description);
    }
}
