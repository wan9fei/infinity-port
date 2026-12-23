package net.jhjack.infinity.worldgen;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.feature.glyph.CharFeature;
import net.jhjack.infinity.worldgen.random.DrawContext;
import net.jhjack.infinity.worldgen.random.ModernFeatures;
import net.jhjack.infinity.worldgen.random.Seeds;
import net.jhjack.infinity.worldgen.shape.ShapeFeature;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.jhjack.infinity.worldgen.shape.ShapeMetric;
import net.jhjack.infinity.worldgen.shape.ShapeRadii;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.carver.WorldCarver;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.jspecify.annotations.Nullable;

/**
 * The random decoration of one 20w14inf biome, rebuilt for 26.3.
 *
 * <h2>What the original does</h2>
 * {@code BiomeGenerator.GeneratedBiome(Random)} seeds one {@link java.util.Random} with the
 * <b>biome id</b> and then appends, in this order:
 *
 * <pre>
 * 4  carvers   (random type, random config)
 * 32 spawners  (random entity, weight/min/max)
 * 5  structures(random type, random config)
 * 32 features  (random generation step, random feature type + random config, random decorator)
 * </pre>
 *
 * <p>So the decoration of a 20w14 biome is a property of its numeric id, not of the dimension: two
 * dimensions that share a biome id decorate identically.
 *
 * <h2>What this port does</h2>
 * The 32 features are rebuilt as a deterministic list of {@link PlacedFeature}s spread over the
 * eight 1.16 decoration steps. Each draw gets its own stream ({@link Seeds}) and mirrors the
 * original order inside the draw — step, feature index, feature configuration, decorator index,
 * decorator configuration — so the <b>joint distribution</b> of (step, feature, decorator) is the
 * original one, while the port is free to build the configuration with 26.3 classes.
 *
 * <p>The palette itself lives in {@link net.jhjack.infinity.worldgen.random.FeaturePalette} (75
 * indices) and the decorators in
 * {@link net.jhjack.infinity.worldgen.random.DecoratorPalette} (38 indices).
 *
 * <p>The four carvers, 32 spawners and five structures are not replayed here: carvers and spawners
 * are part of the M4a biome object (they need the random biome itself), and structures are M4c's
 * per-biome {@code StructureSet}. The 32 features, however, do not need a new biome registry entry
 * at all: {@code ChunkGenerator} takes a
 * {@code Function<Holder<Biome>, BiomeGenerationSettings>}, so the port attaches this list to the
 * already-resolved vanilla biome holders and lets 26.3's own {@code FeatureSorter} schedule it.
 *
 * <h2>Determinism</h2>
 * Everything derives from the biome id and the draw index; the list for an id never changes between
 * sessions or machines. Results are cached per id.
 *
 * <h2>Modern features (26.3 content)</h2>
 * Since the M13 batch the factory can also attach <b>2–4 vanilla 26.3 placed features</b> per
 * generated biome (M65 raised the old 1–3, see {@link ModernFeatures}) — amethyst geodes, dripstone,
 * sulfur pools, sculk veins, moss patches, cherry/mangrove/azalea/pale-garden vegetation, copper ore,
 * cave vines, spore blossoms, glow lichen — via
 * {@link #settingsFor(int, BiomeGenerationSettings, BiomeGenerationSettings, List)} and
 * {@link ModernFeatures}. They are additive: the 32 random 20w14 features are still last and the
 * biome's own blocks/ids are untouched. Only <i>synthetic</i> biomes (no vanilla carvers and no
 * vanilla features, i.e. exactly the {@code _generated:<id>} biomes) get them; vanilla biomes keep
 * their own decoration.
 */
public final class RandomFeatureFactory {

    /** {@code GeneratedBiome} draws 32 features per biome. */
    public static final int FEATURE_COUNT = DrawContext.DRAW_COUNT;

    /** 20w14's {@code GenerationStep.Decoration} has eight values. */
    private static final int OLD_DECORATION_COUNT = 8;

    /**
     * 1.16 {@code GenerationStep.Decoration} ordinal → the 26.3 step of the same name.
     *
     * <p>26.3 added {@code LAKES}, {@code STRONGHOLDS} and {@code FLUID_SPRINGS}; 20w14 has none of
     * them, so the map is a plain name-preserving lookup. Keeping the order is what makes the
     * per-step fan-out of a random dimension look the same as in the original.
     */
    private static final GenerationStep.Decoration[] STEP_MAP = {
            GenerationStep.Decoration.RAW_GENERATION,
            GenerationStep.Decoration.LOCAL_MODIFICATIONS,
            GenerationStep.Decoration.UNDERGROUND_STRUCTURES,
            GenerationStep.Decoration.SURFACE_STRUCTURES,
            GenerationStep.Decoration.UNDERGROUND_ORES,
            GenerationStep.Decoration.UNDERGROUND_DECORATION,
            GenerationStep.Decoration.VEGETAL_DECORATION,
            GenerationStep.Decoration.TOP_LAYER_MODIFICATION,
    };

    /** One draw: the step it belongs to, the two 20w14 indices and the feature that goes there. */
    public record Prepared(GenerationStep.Decoration step, int featureIndex, int decoratorIndex,
                           PlacedFeature feature) {}

    /** Cache: 1.16 biome id → the draw list. */
    private static final Map<Integer, List<Prepared>> CACHE = new ConcurrentHashMap<>();

    /**
     * The server's configured-carver registry, or {@code null} before any level is built (unit tests
     * and the client keep it null, in which case no carvers are attached).
     *
     * <p>20w14's {@code GeneratedBiome} draws 0–3 random carvers per biome from the same stream as
     * the features. 26.3 needs the carvers as {@code Holder<WorldCarver>} on the biome's generation
     * settings, and the port's generated biomes are synthetic objects with no registry entry, so the
     * carvers are attached here, at the point where the settings are assembled for the generator.
     * Without them a random dimension has no caves at all (this is what made the floating presets
     * look "carved out"); with them the vanilla {@code NoiseBasedChunkGenerator#applyCarvers} carves
     * every preset, including {@code floating_islands} and {@code end}.
     */
    private static volatile Registry<WorldCarver> carverRegistry;

    /** Biome ids whose carver draw has already been logged (one line per id). */
    private static final Set<Integer> CARVER_LOGGED = ConcurrentHashMap.newKeySet();

    /**
     * {@code oldBiomeId + ":" + feature id} keys whose duplicate-placed-feature drop has already been
     * logged, so the feature-order-cycle guard reports each real collision once per JVM.
     */
    private static final Set<String> DEDUP_LOGGED = ConcurrentHashMap.newKeySet();

    private RandomFeatureFactory() {}

    /** Called once per server by {@code RandomWorldPlan} with {@code Registries.CARVER}. */
    public static void configureCarvers(Registry<WorldCarver> registry) {
        carverRegistry = registry;
    }

    /**
     * The full generation settings of an old biome: its 26.3 vanilla settings (trees, ores, …) plus
     * this factory's deterministic random features.
     *
     * @param oldBiomeId the 1.16 biome id ({@code DimensionSpec#biomeIds})
     * @param vanilla    the settings the resolved 26.3 biome already carries; may be
     *                   {@link BiomeGenerationSettings#EMPTY}
     */
    public static BiomeGenerationSettings settingsFor(int oldBiomeId, BiomeGenerationSettings vanilla) {
        return settingsFor(oldBiomeId, vanilla, null);
    }

    /**
     * The full generation settings of a <b>lush</b> generated biome: the vanilla decoration of
     * {@code plains} (all steps, its carvers) followed by the 32 random 20w14 features.
     *
     * <p>A lush dimension wants grass, flowers, trees, springs and vanilla ores <i>on top of</i> its
     * random blocks, so {@code lushDecoration} is the {@code BiomeGenerationSettings} of
     * {@code minecraft:plains} (or {@code forest}), resolved by
     * {@link net.jhjack.infinity.worldgen.random.RandomWorldPlan#create} from the server registry
     * access. The holders inside it belong to that registry and are passed straight through — 26.3's
     * {@code FeatureSorter} then schedules them exactly like a vanilla biome's.
     *
     * <p>The carvers are taken from the vanilla decoration <b>instead of</b> the 20w14 random draw
     * ({@link #addRandomCarvers}): plains already brings {@code cave}, {@code cave_extra_underground}
     * and {@code canyon}, and stacking both lists would double the cave density under the grass.
     * The 32 random features stay last, i.e. the vanilla steps win the ordering ties (20w14's
     * decoration is additive, not exclusive).
     *
     * <p>{@code lushDecoration == null} reproduces {@link #settingsFor(int,
     * BiomeGenerationSettings)} byte for byte, so non-lush dimensions are untouched.
     *
     * <p>Modern 26.3 features are <b>not</b> added by this overload; see {@link #settingsFor(int,
     * BiomeGenerationSettings, BiomeGenerationSettings, List)}.
     */
    public static BiomeGenerationSettings settingsFor(int oldBiomeId, BiomeGenerationSettings vanilla,
                                                      @Nullable BiomeGenerationSettings lushDecoration) {
        return settingsFor(oldBiomeId, vanilla, lushDecoration, List.of());
    }

    /**
     * The full generation settings of one generated 20w14 biome, with the 26.3 "modern" placed
     * features ({@link net.jhjack.infinity.worldgen.random.ModernFeatures}) merged in.
     *
     * <p>The modern list is resolved once per dimension by
     * {@link net.jhjack.infinity.worldgen.random.RandomWorldPlan#create} and stored on the chunk
     * generator; it is runtime-only (the level-stem codec is deliberately unchanged, see
     * {@link net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator}).
     *
     * <p>Ordering, which matters for what the features can see:
     * <pre>
     * carvers   : vanilla decoration (lush) or the 20w14 random draw
     * features  : vanilla decoration steps (lush)          // e.g. plains trees/grass
     *             the biome's own steps                     // empty for a generated biome
     *             modern features at their own step          // 26.3, this batch
     *             the 32 random 20w14 features               // always last
     * </pre>
     *
     * <p><b>Synthetic biomes only.</b> Same predicate as the random carvers of {@link
     * #settingsFor(int, BiomeGenerationSettings, BiomeGenerationSettings)}: a biome that carries
     * vanilla carvers or vanilla features is a real vanilla biome and keeps exactly its own
     * decoration. 20w14 only magicizes unregistered biome ids, and the generator never routes a
     * vanilla biome through this factory, so in production every modern feature lands on a
     * {@code _generated:<id>} biome.
     *
     * <p>The step of each holder comes from {@link ModernFeatures#stepOf(Holder)} (the curated
     * table in vanilla's own step for that feature). Passing an empty list reproduces {@link
     * #settingsFor(int, BiomeGenerationSettings, BiomeGenerationSettings)} byte for byte.
     *
     * @param oldBiomeId     the 1.16 biome id ({@code DimensionSpec#biomeIds})
     * @param vanilla        the settings the resolved 26.3 biome already carries; may be
     *                       {@link BiomeGenerationSettings#EMPTY}
     * @param lushDecoration {@code minecraft:plains}' settings for a lush dimension, else {@code null}
     * @param modern         the resolved modern placed features; {@code null}/empty to add none
     */
    public static BiomeGenerationSettings settingsFor(int oldBiomeId, BiomeGenerationSettings vanilla,
                                                      @Nullable BiomeGenerationSettings lushDecoration,
                                                      List<Holder<PlacedFeature>> modern) {
        return settingsFor(oldBiomeId, vanilla, lushDecoration, modern,
                InfinityConfig.featurePoolAll());
    }

    /**
     * The same merge with the feature pool made explicit, so a unit test can pin
     * {@code featurePool=legacy} without touching the memoised configuration.
     *
     * @param includeModern {@code false} reproduces {@code featurePool=legacy}: the biome keeps its
     *                      32 random 20w14 features and drops the 26.3 modern additions
     */
    public static BiomeGenerationSettings settingsFor(int oldBiomeId, BiomeGenerationSettings vanilla,
                                                      @Nullable BiomeGenerationSettings lushDecoration,
                                                      List<Holder<PlacedFeature>> modern,
                                                      boolean includeModern) {
        return settingsFor(oldBiomeId, vanilla, lushDecoration, modern, includeModern, List.of());
    }

    /**
     * M37: an <b>extra</b> placed feature attached to a generated biome on top of the 32 random
     * 20w14 features and the modern picks.
     *
     * <p>The three M37 passes (host-agnostic ore veins, chorus plants on end stone, …) are not 20w14
     * palette entries: 20w14 never had them, they exist because a random dimension's underground is
     * not the stone those features expect. They are therefore appended instead of being drawn, and
     * this record is what carries "which step" plus "which feature" from
     * {@code server/FeatureIntegration} (which owns the config switches) to the settings merge here.
     *
     * @param step    the decoration step the pass belongs to
     * @param feature the placed feature; must be a <b>fresh instance per biome</b> (see
     *                {@link #addModernFeatures} for why instance identity matters to 26.3's
     *                {@code FeatureSorter})
     */
    public record Extra(GenerationStep.Decoration step, PlacedFeature feature) {

        public Extra {
            java.util.Objects.requireNonNull(step, "step");
            java.util.Objects.requireNonNull(feature, "feature");
        }
    }

    /**
     * The M37 merge: the old merge plus a list of extra placed features appended after the 20w14
     * decoration of their step.
     *
     * <p>Ordering: the extras are added <b>after</b> the 32 random 20w14 features of the same step,
     * so a dimension that was generated before M37 keeps the exact relative order of its 20w14
     * features (the {@code FeatureSorter} edges of the old chain are unchanged; the extras only
     * extend the tail of their own step). Deduplication is the same instance test as every other
     * source, and an empty {@code extras} list reproduces the five-argument overload byte for byte.
     *
     * @param extras the extra placed features; {@code null} is treated as empty
     */
    public static BiomeGenerationSettings settingsFor(int oldBiomeId, BiomeGenerationSettings vanilla,
                                                      @Nullable BiomeGenerationSettings lushDecoration,
                                                      List<Holder<PlacedFeature>> modern,
                                                      boolean includeModern,
                                                      @Nullable List<Extra> extras) {
        List<Prepared> plan = plan(oldBiomeId);
        boolean addModern = modern != null && includeModern;
        List<Holder<PlacedFeature>> modernFeatures = addModern ? modern : List.of();
        BiomeGenerationSettings.PlainBuilder builder = new BiomeGenerationSettings.PlainBuilder();
        // 26.3's FeatureSorter keys placed features by *instance* identity and adds an edge between
        // every consecutive pair of a biome's feature list. The same PlacedFeature instance appearing
        // twice in one biome therefore closes a cycle ("Feature order cycle found"), which aborts
        // chunk generation deterministically for that dimension. A lush dimension's vanilla
        // decoration (plains/forest) and the modern feature list can both contain, say,
        // minecraft:amethyst_geode, so every source below is deduplicated by instance before it
        // reaches the builder. The first occurrence wins: vanilla decoration, then modern picks,
        // then the 32 random 20w14 features.
        Set<PlacedFeature> seenFeatures = Collections.newSetFromMap(new IdentityHashMap<>());
        if (vanilla == null || vanilla == BiomeGenerationSettings.EMPTY) {
            if (lushDecoration == null) {
                addRandomCarvers(builder, oldBiomeId);
            } else {
                addVanillaDecoration(builder, oldBiomeId, lushDecoration, seenFeatures);
            }
            // A generated 20w14 biome with no settings of its own: synthetic by definition.
            addModernFeatures(builder, oldBiomeId, modernFeatures, seenFeatures);
            addPlanFeatures(builder, plan, seenFeatures);
            addExtraFeatures(builder, oldBiomeId, extras, seenFeatures);
            return builder.build();
        }
        boolean synthetic = true;
        for (Holder<WorldCarver> carver : vanilla.getCarvers()) {
            builder.addCarver(carver);
            synthetic = false;
        }
        for (HolderSet<PlacedFeature> step : vanilla.features()) {
            if (step.size() > 0) {
                synthetic = false;
            }
        }
        if (lushDecoration != null) {
            addVanillaDecoration(builder, oldBiomeId, lushDecoration, seenFeatures);
        } else if (synthetic) {
            // A generated 20w14 biome: it carries no vanilla carvers/features of its own, so this is
            // where its random carvers belong. Vanilla biomes keep exactly their own (adding ours on
            // top would double their cave density).
            addRandomCarvers(builder, oldBiomeId);
        }
        List<HolderSet<PlacedFeature>> vanillaSteps = vanilla.features();
        for (int step = 0; step < vanillaSteps.size(); step++) {
            for (Holder<PlacedFeature> feature : vanillaSteps.get(step)) {
                addFeature(builder, oldBiomeId, step, feature, seenFeatures);
            }
        }
        if (synthetic) {
            // After the vanilla/lush decoration, before the 32 random features: a modern feature
            // sees everything a vanilla biome of that step would have seen, and the 20w14
            // decoration still has the last word.
            addModernFeatures(builder, oldBiomeId, modernFeatures, seenFeatures);
        }
        addPlanFeatures(builder, plan, seenFeatures);
        addExtraFeatures(builder, oldBiomeId, extras, seenFeatures);
        return builder.build();
    }

    /**
     * Adds one placed feature unless the same <b>instance</b> is already part of this biome.
     *
     * <p>See {@link #settingsFor(int, BiomeGenerationSettings, BiomeGenerationSettings, List)}:
     * 26.3's {@code FeatureSorter} connects every consecutive pair of a biome's feature list, so a
     * repeated instance is not a duplicate decoration but a hard "Feature order cycle found" crash
     * during chunk generation. The first occurrence wins; a later one is dropped with a debug line.
     */
    private static void addFeature(BiomeGenerationSettings.PlainBuilder builder, int oldBiomeId,
                                   int step, Holder<PlacedFeature> feature,
                                   Set<PlacedFeature> seen) {
        if (feature == null) {
            return;
        }
        PlacedFeature value = feature.value();
        if (!seen.add(value)) {
            String id = feature.unwrapKey()
                    .map(key -> key.identifier().toString()).orElse("<direct>");
            if (DEDUP_LOGGED.add(oldBiomeId + ":" + id)) {
                InfinityMod.LOGGER.info("[features] biome {}: dropped duplicate placed feature {} "
                                + "(26.3 feature-order-cycle guard; the first occurrence wins)",
                        oldBiomeId, id);
            }
            return;
        }
        builder.addFeature(step, feature);
    }

    /**
     * Adds the 32 random 20w14 features of one biome, deduplicated by instance like every other
     * source. The plan is cached and each {@code Prepared#feature()} is a unique object, so this
     * never drops one in practice; it is the belt-and-braces layer for hand-built plans.
     */
    private static void addPlanFeatures(BiomeGenerationSettings.PlainBuilder builder,
                                        List<Prepared> plan, Set<PlacedFeature> seen) {
        for (Prepared prepared : plan) {
            PlacedFeature feature = prepared.feature();
            if (!seen.add(feature)) {
                continue;
            }
            builder.addFeature(prepared.step(), Holder.direct(feature));
        }
    }

    /**
     * Adds the M37 extra passes at their own step, after the 20w14 decoration (see
     * {@link Extra}).
     *
     * <p>Two departures from {@link #addModernFeatures}, both deliberate:
     *
     * <ul>
     *   <li>the step comes from the {@link Extra}, not from a curated table: these are the port's own
     *       passes and each one documents its vanilla step at its source;</li>
     *   <li>no private copy is made. {@code FeatureIntegration} builds fresh instances per call
     *       (see {@link #extrasForBiome}), so the identity is already unique per biome and a copy
     *       would only hide a wiring mistake.</li>
     * </ul>
     *
     * <p>A duplicate instance (the same extra handed to the same biome twice) is dropped with the
     * same log line as every other source, because a repeat is a {@code FeatureSorter} cycle rather
     * than a second decoration.
     */
    private static void addExtraFeatures(BiomeGenerationSettings.PlainBuilder builder, int oldBiomeId,
                                         @Nullable List<Extra> extras, Set<PlacedFeature> seen) {
        if (extras == null || extras.isEmpty()) {
            return;
        }
        for (Extra extra : extras) {
            if (extra == null || extra.feature() == null) {
                continue;
            }
            if (!seen.add(extra.feature())) {
                if (DEDUP_LOGGED.add(oldBiomeId + ":extra:" + System.identityHashCode(extra.feature()))) {
                    InfinityMod.LOGGER.info("[features] biome {}: dropped a duplicate extra placed "
                            + "feature (26.3 feature-order-cycle guard)", oldBiomeId);
                }
                continue;
            }
            builder.addFeature(extra.step(), Holder.direct(extra.feature()));
        }
    }

    /**
     * Adds the resolved modern features at their own decoration step, in list order.
     *
     * <p>Deduplicates by placed-feature instance against everything already added (the lush
     * vanilla decoration in particular: a plains/forest feature list also contains e.g.
     * {@code minecraft:amethyst_geode}, which would otherwise repeat and crash {@code FeatureSorter}).
     * The step comes from {@link ModernFeatures#stepOf(Holder)}: the holder's registry key is matched
     * against the curated table, and a keyless/direct holder falls back to
     * {@link ModernFeatures#FALLBACK_STEP}.
     *
     * <h2>Why each accepted feature gets a private copy</h2>
     * 26.3's {@code FeatureSorter} keys placed features by <b>instance</b>, chains every consecutive
     * pair of a biome's list into an edge, and then runs <b>one</b> depth-first search over the
     * feature lists of <i>every</i> biome of the dimension. Sharing an instance between two biomes
     * is therefore only safe while both biomes agree on its position; a modern pick such as
     * {@code minecraft:pale_garden_vegetation} is exactly the kind of instance that a vanilla biome
     * of the same dimension already runs, and the curated order/step need not match that biome's
     * order. Measured on M36: building a dimension that contained both {@code _generated:<id>} and
     * {@code minecraft:pale_garden} aborted chunk generation with
     * {@code IllegalStateException: Feature order cycle found, involved sources:
     * [_generated:955707656, minecraft:pale_garden]} (reported 2026-11-21).
     *
     * <p>A copy ({@code new PlacedFeature(feature, placement)} - same content, new identity) gives
     * the generated biome its own node, so the only edges it contributes are the biome's own chain:
     * cross-biome cycles cannot form, whatever the curated order is. The lush vanilla-decoration
     * branch does <b>not</b> need this treatment because every generated biome receives that list in
     * the same order as the vanilla biome it was copied from, so the shared instances keep one
     * consistent relative order.
     */
    private static void addModernFeatures(BiomeGenerationSettings.PlainBuilder builder, int oldBiomeId,
                                          List<Holder<PlacedFeature>> modern, Set<PlacedFeature> seen) {
        if (modern.isEmpty()) {
            return;
        }
        List<Holder<PlacedFeature>> accepted = new ArrayList<>(modern.size());
        for (Holder<PlacedFeature> feature : modern) {
            if (feature == null) {
                continue;
            }
            if (!seen.add(feature.value())) {
                String id = feature.unwrapKey()
                        .map(key -> key.identifier().toString()).orElse("<direct>");
                if (DEDUP_LOGGED.add(oldBiomeId + ":" + id)) {
                    InfinityMod.LOGGER.info("[modern] biome {}: skipped duplicate modern feature {} "
                                    + "(already in the biome's vanilla decoration)",
                            oldBiomeId, id);
                }
                continue;
            }
            GenerationStep.Decoration step = ModernFeatures.stepOf(feature);
            PlacedFeature value = feature.value();
            // Private copy: see the "Why each accepted feature gets a private copy" note above.
            PlacedFeature own = new PlacedFeature(value.feature(), value.placement());
            seen.add(own);
            builder.addFeature(step, Holder.direct(own));
            accepted.add(feature);
        }
        if (InfinityMod.LOGGER.isDebugEnabled()) {
            InfinityMod.LOGGER.debug("[modern] biome {} gets {} modern feature(s) at {}",
                    oldBiomeId, accepted.size(),
                    accepted.stream().map(feature -> ModernFeatures.stepOf(feature) + ":"
                                    + feature.unwrapKey()
                                            .map(key -> key.identifier().getPath()).orElse("?"))
                            .toList());
        }
    }

    /**
     * Appends a vanilla biome's carvers and every decoration step, in step order.
     *
     * <p>{@code BiomeGenerationSettings#features()} is indexed by
     * {@link GenerationStep.Decoration} ordinal and may be shorter than the enum, so the loop is
     * driven by the list itself; the step index is the ordinal 26.3 expects. Features are added
     * through {@link #addFeature} so a source cannot repeat an instance.
     */
    private static void addVanillaDecoration(BiomeGenerationSettings.PlainBuilder builder,
                                             int oldBiomeId, BiomeGenerationSettings decoration,
                                             Set<PlacedFeature> seen) {
        for (Holder<WorldCarver> carver : decoration.getCarvers()) {
            builder.addCarver(carver);
        }
        List<HolderSet<PlacedFeature>> steps = decoration.features();
        for (int step = 0; step < steps.size(); step++) {
            for (Holder<PlacedFeature> feature : steps.get(step)) {
                addFeature(builder, oldBiomeId, step, feature, seen);
            }
        }
    }

    /**
     * Attaches the 0–3 random carvers of one 20w14 biome.
     *
     * <p>{@code Util.randomObjectStream(random, 4, Registry.CARVER)} draws the <i>count</i>
     * ({@code nextInt(4)}), then one carver per draw with {@code distinct()}. The port keeps the
     * count and the distinctness; the concrete carver comes from the running server's
     * {@code Registries.CARVER} (cave / canyon / nether_cave), which is the same set 1.16 had.
     */
    private static void addRandomCarvers(BiomeGenerationSettings.PlainBuilder builder, int oldBiomeId) {
        Registry<WorldCarver> registry = carverRegistry;
        if (registry == null) {
            return;
        }
        RandomSource random = RandomSource.create(Seeds.of(oldBiomeId, -1));
        int count = random.nextInt(4);
        Set<WorldCarver> seen = new LinkedHashSet<>();
        for (int i = 0; i < count; i++) {
            registry.getRandom(random).ifPresent(holder -> {
                if (seen.add(holder.value())) {
                    builder.addCarver(holder);
                }
            });
        }
        if (!seen.isEmpty() && CARVER_LOGGED.add(oldBiomeId)) {
            InfinityMod.LOGGER.info("[carver] biome {} draws {} carver(s): {}",
                    oldBiomeId, seen.size(), seen.stream()
                            .map(carver -> carver.getClass().getSimpleName()).toList());
        }
    }

    /** The random {@link PlacedFeature}s of one biome id, in draw order (step information dropped). */
    public static List<PlacedFeature> featuresFor(int oldBiomeId) {
        List<PlacedFeature> features = new ArrayList<>(drawCountFor(oldBiomeId));
        for (Prepared prepared : plan(oldBiomeId)) {
            features.add(prepared.feature());
        }
        return List.copyOf(features);
    }

    /**
     * M39 {@code feature.count.min/max}: the number of 20w14 draws of one biome.
     *
     * <p>Default {@code [32,32]} -> {@code 32} for every biome, i.e. the pre-M39 constant. A
     * non-degenerate range draws a deterministic count from the biome id; the biome id is the cache
     * key, so the count is fixed per biome for the session (config is a startup-time knob).
     */
    public static int drawCountFor(int oldBiomeId) {
        int[] range = net.jhjack.infinity.worldgen.random.PlanTuning.featureCountRange();
        if (range[0] == range[1]) {
            return range[0];
        }
        return net.jhjack.infinity.worldgen.random.PlanTuning.pick(range, oldBiomeId,
                net.jhjack.infinity.worldgen.random.PlanTuning.FEATURE_COUNT_SALT);
    }

    /** The full plan of one biome id: draws (default 32), deterministic and cached. */
    public static List<Prepared> plan(int oldBiomeId) {
        return CACHE.computeIfAbsent(oldBiomeId, RandomFeatureFactory::draw);
    }

    /**
     * Unit-test hook (M39): drops the per-biome draw cache so a {@code TuningSupport#override} of
     * {@code feature.count.*}/{@code shape.*} is visible to the next {@link #plan(int)} call.
     */
    public static void clearCacheForTests() {
        CACHE.clear();
    }

    private static List<Prepared> draw(int oldBiomeId) {
        int count = drawCountFor(oldBiomeId);
        int stepCount = net.jhjack.infinity.worldgen.random.PlanTuning.featureStepCount();
        List<Prepared> plan = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            DrawContext ctx = new DrawContext(
                    RandomSource.create(Seeds.of(oldBiomeId, i)), oldBiomeId, i);
            GenerationStep.Decoration step = STEP_MAP[ctx.random().nextInt(stepCount)];
            PlacedFeature feature = ctx.drawDecorated();
            if (feature.feature().value() instanceof CharFeature glyph) {
                // A scenic letter chooses its own surface and local density. Applying
                // the arbitrary old 0..49 count / underground band again buries it.
                feature = new PlacedFeature(Holder.direct(glyph.forBiome(oldBiomeId)), List.of());
                step = STEP_MAP[stepCount - 1];
            }
            plan.add(new Prepared(step, ctx.lastFeatureIndex(), ctx.lastDecoratorIndex(), feature));
        }
        return clampShapeCount(oldBiomeId, plan);
    }

    /**
     * M39 {@code shape.count.min/max}: clamps the number of <b>root</b> shape draws of one biome.
     *
     * <p>Only lowering is supported: an excess draw is replaced by a no-op feature (same step, same
     * placement slot), so the decoration order of the remaining draws is untouched. Both keys are
     * {@code -1} by default, which keeps the pre-M39 count exactly (no scan, no replacement).
     */
    private static List<Prepared> clampShapeCount(int oldBiomeId, List<Prepared> plan) {
        int[] range = net.jhjack.infinity.worldgen.random.PlanTuning.shapeCountRange();
        if (range[0] < 0 || range[1] < 0) {
            return List.copyOf(plan);
        }
        int max = range[1];
        int shapes = 0;
        List<Prepared> result = new ArrayList<>(plan.size());
        for (Prepared prepared : plan) {
            if (prepared.featureIndex() == net.jhjack.infinity.worldgen.random.PlanTuning.SHAPE_INDEX
                    && ++shapes > max) {
                result.add(new Prepared(prepared.step(), prepared.featureIndex(),
                        prepared.decoratorIndex(), new PlacedFeature(
                                Holder.direct(new net.minecraft.world.level.levelgen.feature
                                        .NoOpFeature()), List.of())));
            } else {
                result.add(prepared);
            }
        }
        return List.copyOf(result);
    }

    /**
     * {@code ShapeConfiguration#random(Random)}: metric, material, radius, radius — in that order.
     *
     * <pre>
     * metric    = Metric.values()[nextInt(3)]
     * material  = BlockStateProvider.random(random)
     * radiusMin = 1 + nextFloat() * 5
     * radiusMax = min(radiusMin + nextFloat() * 10, 15)
     * </pre>
     */
    public static ShapeFeature randomShape(RandomSource random) {
        ShapeMetric metric = ShapeMetric.values()[random.nextInt(ShapeMetric.values().length)];
        ShapeMaterial material = ShapeMaterial.random(random);
        ShapeRadii radii = ShapeRadii.draw(random.nextFloat(), random.nextFloat());
        // M39 shape.radius.min/max: clamp the drawn window into the configured 1..15 window. The two
        // nextFloat draws and their order are unchanged, and the default [1,15] is a no-op (the
        // pre-M39 draw already lands inside it), so this is bit-identical by default.
        int[] range = net.jhjack.infinity.worldgen.random.PlanTuning.shapeRadiusRange();
        float radiusMin = Math.max(range[0], radii.min());
        float radiusMax = Math.min(range[1], radii.max());
        if (radiusMax < radiusMin) {
            radiusMax = radiusMin;
        }
        return new ShapeFeature(material, metric, radiusMin, radiusMax);
    }

    /** The four mod-watermark strings; {@code ∞} has a built-in bitmap. */
    private static final String[] WATERMARKS = {"JH", "∞", "Inf", "Infinity"};

    /**
     * {@code CharConfiguration#random}: material provider, glyph, orientation.
     *
     * <p>About one in six char features is a multi-glyph mod watermark instead of one random
     * vanilla glyph; the four strings are {@code JH}, {@code ∞}, {@code Inf}, {@code Infinity}.
     */
    public static net.minecraft.world.level.levelgen.feature.Feature randomChar(RandomSource random) {
        ShapeMaterial material = ShapeMaterial.random(random);
        if (random.nextInt(6) == 0) {
            String text = WATERMARKS[random.nextInt(WATERMARKS.length)];
            // Watermarks are always standing; flat text is unreadable from normal player height.
            int orientation = random.nextInt(4);
            return new net.jhjack.infinity.worldgen.feature.glyph.WatermarkFeature(material, text,
                    orientation);
        }
        return CharFeature.scenic(material, random);
    }
}
