package net.jhjack.infinity.worldgen.random;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.jhjack.infinity.worldgen.RandomFeatureFactory;
import net.jhjack.infinity.worldgen.spawn.DimensionSpawnContext;
import net.jhjack.infinity.worldgen.spawn.DimensionSpawnFactory;
import net.jhjack.infinity.worldgen.spawn.DimensionSpawnTuning;
import net.jhjack.infinity.worldgen.feature.OncePerChunkFeature;
import net.jhjack.infinity.worldgen.structure.PackedStructures;
import net.jhjack.infinity.worldgen.structure.UndergroundLandmark;
import net.jhjack.infinity.worldgen.structure.RegionalLandmarks;
import net.jhjack.infinity.worldgen.structure.RegionalPieces;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.jspecify.annotations.Nullable;

/**
 * The chunk generator of a random 20w14dimension: vanilla noise-based terrain, 20w14 biomes and
 * 20w14 per-biome decoration.
 *
 * <h2>Why a wrapper and not just {@code NoiseBasedChunkGenerator}</h2>
 * The terrain must be 26.3's own noise generator (that is what makes a random dimension look like a
 * <i>real</i> world instead of single-block noise islands), but 26.3's {@code NoiseBasedChunkGenerator}
 * is {@code final} and takes its per-biome generation settings from the {@code Biome} object itself.
 * 20w14 instead attaches 32 random features per generated biome at generation time
 * ({@code RandomFeatureFactory}), and {@code ChunkGenerator} exposes exactly the seam for that: the
 * {@code Function<Holder<Biome>, BiomeGenerationSettings>} constructor argument. This class is a thin
 * {@link ChunkGenerator} decorator that
 *
 * <ul>
 *   <li>passes {@link #settingsFor(Holder)} as that function, so {@code _generated:&lt;id&gt;} biomes
 *       get their deterministic feature list while vanilla biomes keep theirs;</li>
 *   <li>for a <b>lush</b> dimension ({@link RandomWorldPlan#lush(DimensionSpec)}) passes
 *       {@link #settingsFor(Holder, BiomeGenerationSettings)} instead, which prepends the vanilla
 *       {@code plains} carvers/features to the same 32 random features (M12);</li>
 *   <li>passes the dimension's resolved 26.3 {@link ModernFeatures} list for a modern dimension
 *       ({@link #settingsFor(Holder, BiomeGenerationSettings, List)}), which merges 1–3 vanilla
 *       placed features between the vanilla/lush decoration and the 32 random ones;</li>
 *   <li>flags a <b>noodle</b> dimension (M28): the terrain comes from {@link NoodleNoise}'s hollow
 *       graph but the decoration/structure paths are exactly the same, so the flag only changes the
 *       diagnostics ({@code typeName()} = {@code NOODLE}, {@code presetName()} = {@code noodle});</li>
 *   <li>flags a <b>line/plane</b> dimension (M37): the terrain is the air-world settings of
 *       {@link LinePlaneNoise} plus one {@code LinePlaneFeature} placed into every biome, so the
 *       whole decoration is replaced by that single feature (no 20w14 random features, no modern
 *       features, no ore pass — the world is exactly the deterministic union of lines and planes).
 *       The feature holder is runtime-only; diagnostics report {@code typeName()} = {@code LINE_PLANE}
 *       and {@code presetName()} = {@code lineplane};</li>
 *   <li>delegates every terrain/height/mob/debug method to a private
 *       {@link NoiseBasedChunkGenerator};</li>
 *   <li>inherits {@code applyBiomeDecoration} from {@link ChunkGenerator} (calling {@code super}),
 *       which is the method that consumes the settings function.</li>
 * </ul>
 *
 * <p>This is the same mechanism the legacy {@code InfinityChunkGenerator} already uses, so the
 * decoration behaviour of M4a is preserved bit for bit; only the terrain underneath changes.
 *
 * <h2>Codec</h2>
 * The codec is self-contained (biome source + generator settings + the two informational seeds), and
 * is registered under {@code CHUNK_GENERATOR} by {@code InfinityMod#onInitialize} (before the
 * built-in registries freeze) so a level stem can be encoded if anything ever asks for it. Runtime
 * dimensions never serialise their stem (they are not part of the world's {@code WorldDimensions}),
 * so the entry is a safety net rather than a load-bearing part of the design.
 *
 * <p>The modern feature list and the lush decoration are therefore <b>runtime-only</b>: neither is
 * part of the codec, and a decoded stem (which this mod never produces) falls back to no lush
 * decoration and no modern features. Recreating the dimension from its spec re-resolves both.
 *
 * <h2>M40: packed void</h2>
 *
 * <p>A packed-void dimension is still this generator (void router + random biomes/features), but it
 * records one runtime-only field: {@link #packedDimensionId}, set by
 * {@code RandomWorldPlan#create} right after construction from the persisted plan. It is the
 * <b>only</b> thing a {@code PackedStructure} gate can see ({@code GenerationContext} carries no
 * level key), so {@link #createStructures} is called on {@code super} instead of on the inner
 * {@link NoiseBasedChunkGenerator}}: that makes {@code context.chunkGenerator()} this wrapper
 * (byte-equivalent behaviour, verified: {@code NoiseBasedChunkGenerator} does not override
 * {@code createStructures/createReferences/createState/getOrigin}). {@link #createState} then filters
 * the structure-set registry so a packed dimension sees only its own set and every other dimension
 * never even runs {@code isStructureChunk} for it. Both are fail-closed: a decoded stem (this field
 * defaults to {@link PackedStructures#NO_DIMENSION}) generates no packed structure and a broken merge
 * (a future {@code createStructures} delegating again) only loses the structure, never leaks it.
 */
public final class RandomNoiseChunkGenerator extends ChunkGenerator {

    /** Name used in logs and {@code /infinity info}. */
    public static final Identifier ID =
            Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "random_noise");

    public static final MapCodec<RandomNoiseChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(ChunkGenerator::getBiomeSource),
                    NoiseGeneratorSettings.CODEC.fieldOf("settings")
                            .forGetter(RandomNoiseChunkGenerator::settingsHolder),
                    Codec.LONG.fieldOf("seed").forGetter(RandomNoiseChunkGenerator::seed),
                    Codec.INT.fieldOf("generator_type").forGetter(RandomNoiseChunkGenerator::generatorType),
                    Codec.STRING.optionalFieldOf("terrain", "").forGetter(g -> g.terrainVariant),
                    Codec.BOOL.optionalFieldOf("randomized_districts", false).forGetter(g -> g.randomizedDistricts)
            ).apply(instance, (source, settings, seed, family, terrain, randomized) ->
                    new RandomNoiseChunkGenerator(source, settings, seed, family).terrain(terrain, randomized))
    );

    /** Registers the codec so {@code ChunkGenerator.CODEC#byNameCodec} can resolve the level stem. */
    public static void register() {
        Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
        InfinityMod.LOGGER.info("[worldgen] registered chunk generator {}", ID);
    }

    /** {@code _generated} biome settings are cached per generator; see {@link #settingsFor(Holder)}. */

    private final NoiseBasedChunkGenerator delegate;
    private final Holder<NoiseGeneratorSettings> settings;
    private final long seed;
    private final int generatorType;
    private String terrainVariant = "";
    private boolean randomizedDistricts;
    private @Nullable Megastructures monuments;
    private final WildForms wildForms = new WildForms();

    // Runtime dimensions are rebuilt from the saved plan, including non-default cave ceilings.
    private int floatingFieldTop = Integer.MAX_VALUE;

    /** Exclusive upper limit for animals in caves, independent of the decorative sky flags. */
    public int herdCeiling() {
        return floatingFieldTop;
    }

    // Derived from the already-resolved generator. These are possible materials, never
    // evidence of a particular block, biome location or drop.
    private List<BlockState> terrainMaterials = List.of();

    void terrainMaterials(List<BlockState> states) {
        terrainMaterials = List.copyOf(states);
    }

    public List<BlockState> terrainMaterials() { return terrainMaterials; }

    void limitFloatingFieldsBelow(int ceiling) {
        floatingFieldTop = ceiling - 1;
    }
    private volatile @Nullable RegionalLandmarks regionalLandmarks;

    public @Nullable RegionalLandmarks regionalLandmarks() { return regionalLandmarks; }

    RandomNoiseChunkGenerator terrain(String variant, boolean randomized) {
        terrainVariant = variant;
        randomizedDistricts = megastructure() && randomized;
        if (megastructure() && !(getBiomeSource() instanceof ClimateBiomeSource)) {
            throw new IllegalArgumentException("Megastructures require the dimension's climate biome source");
        }
        monuments = megastructure() ? new Megastructures(seed, settings.value(), randomizedDistricts,
                (ClimateBiomeSource) getBiomeSource()) : null;
        return this;
    }

    public boolean inverted() { return SampleDimensions.INVERTED.equals(terrainVariant); }
    public boolean megastructure() { return SampleDimensions.MEGASTRUCTURE.equals(terrainVariant); }

    private final BiomeGenerationSettings lushDecoration;
    private final List<Holder<PlacedFeature>> modernFeatures;
    /**
     * True for the M28 noodle kind ({@link RandomWorldPlan#noodle()}): the noise settings are the
     * noodle pack's graph and the terrain is a hollow network of stone ribbons. Purely informational
     * for diagnostics ({@code /infinity info}, {@code /infinity sample}, logs); the codec never
     * carries it because a noodle dimension is rebuilt from its id, like every other random one.
     */
    private final boolean noodle;

    /**
     * The single placed feature of a line/plane dimension (M37), or {@code null} for every other
     * random dimension. When non-null the generator is the line/plane kind: the settings function
     * returns exactly this feature for every biome (the world is the geometry alone, no 20w14 random
     * decoration and no modern features), and {@link #linePlane()} reports {@code true}.
     *
     * <p>Runtime-only like the modern feature list and the lush decoration: a level stem is never
     * serialised by this mod, and a decoded stem falls back to {@code null} (a plain random
     * dimension) because the settings object it carries decides the terrain anyway.
     */
    private final @Nullable Holder<PlacedFeature> linePlaneFeature;

    /**
     * M39: when non-null this generator is a line/plane dimension whose plan asked for normal
     * decoration ({@code linePlane.decoration=true}, the M39 default). The geometry feature stays at
     * {@code LOCAL_MODIFICATIONS} of every biome; the per-biome 20w14 decoration / lush decoration /
     * modern features come from the ordinary {@code FeatureIntegration} merge, so the dimension gets
     * shapes and features on top of its geometry.
     */
    private final boolean linePlaneDecoration;

    /**
     * M40: the random dimension id this generator serves as a packed-void dimension, or
     * {@link PackedStructures#NO_DIMENSION} when it serves a normal random dimension.
     *
     * <p>Runtime-only, exactly like {@link #noodle}/{@link #linePlaneFeature}/{@link #linePlaneDecoration}:
     * it is not part of the codec, because the dimension is always rebuilt from its persisted plan
     * ({@code RandomWorldPlan#create} calls {@link #packed(int)}). It is the value a
     * {@code PackedStructure#findGenerationPoint} gate compares its own dimension id against, which
     * is the only per-dimension signal available in a {@code GenerationContext}.
     */
    private int packedDimensionId = PackedStructures.NO_DIMENSION;

    /**
     * M41-B4: the dimension context of the M41-B4 spawn supplement
     * ({@link net.jhjack.infinity.worldgen.spawn.DimensionSpawnFactory}), or {@code null} for a
     * generator that was decoded from a level stem (which this mod never produces) or built before
     * {@code RandomWorldPlan} filled it.
     *
     * <p>Runtime-only exactly like {@link #packedDimensionId}: a dimension is always rebuilt from
     * its id/plan, and re-deriving the context from the built {@code NoiseGeneratorSettings} is what
     * makes the supplement honour the persisted plan (weighted kind, void/flat/packed, lush water).
     */
    private volatile @Nullable DimensionSpawnContext dimensionContext;

    // Vanilla already selected the exact biome or structure table. Use its identity
    // directly, avoiding a second biome lookup on the natural spawning path.
    private final SpawnChoice<WeightedList<MobSpawnSettings.SpawnerData>> spawnChoice = new SpawnChoice<>();

    public SpawnChoice<WeightedList<MobSpawnSettings.SpawnerData>> spawnChoice() {
        return spawnChoice;
    }

    private static final int TABLE_SLOTS = 16;
    private final AtomicReferenceArray<AugmentedTable> mobsAtCache =
            new AtomicReferenceArray<>(MobCategory.values().length * TABLE_SLOTS);

    /** One cached spawn table: the base it was built from and the augmented result. */
    private record AugmentedTable(DimensionSpawnContext context, WeightedList<MobSpawnSettings.SpawnerData> base,
                                  WeightedList<MobSpawnSettings.SpawnerData> augmented) {}

    /**
     * @param biomeSource   the dimension's {@link ClimateBiomeSource}
     * @param settings      the (direct) settings holder built by {@link RandomWorldPlan}
     * @param seed          {@code DimensionSpec#generatorSeed()}
     * @param generatorType 0 = surface, 1 = caves, 2 = floating (informational, see
     *                      {@code DimensionSpec})
     * @param lushDecoration the vanilla decoration a lush dimension merges into its generated
     *                       biomes, or {@code null} for the normal 20w14 decoration. The codec
     *                       does not carry it: a level stem is never serialised by this mod (see the
     *                       class javadoc), and a decoded stem falls back to the random decoration.
     * @param modernFeatures the 26.3 placed features resolved by
     *                       {@link RandomWorldPlan#create} (1–3, see {@link ModernFeatures}), added
     *                       to the generated biomes only; empty for the vanilla 20w14 decoration.
     *                       Runtime-only for the same reason as {@code lushDecoration}: the codec
     *                       does not carry it and a decoded stem falls back to none.
     */
    public RandomNoiseChunkGenerator(BiomeSource biomeSource, Holder<NoiseGeneratorSettings> settings,
                                     long seed, int generatorType,
                                     @Nullable BiomeGenerationSettings lushDecoration,
                                     List<Holder<PlacedFeature>> modernFeatures) {
        this(biomeSource, settings, seed, generatorType, lushDecoration, modernFeatures, false);
    }

    /**
     * The noodle constructor (M28).
     *
     * <p>Identical to the six-argument constructor — same terrain delegate, same per-biome random
     * decoration function, same structures — with the extra {@code noodle} flag so diagnostics can
     * tell a noodle dimension from a normal one. {@code RandomWorldPlan#createNoodle} is its only
     * caller; the flag is not part of the codec (a decoded stem falls back to {@code false}, which is
     * the correct default because the decoded settings object then decides the terrain on its own).
     *
     * @param noodle {@code true} for the M28 noodle kind
     */
    public RandomNoiseChunkGenerator(BiomeSource biomeSource, Holder<NoiseGeneratorSettings> settings,
                                     long seed, int generatorType,
                                     @Nullable BiomeGenerationSettings lushDecoration,
                                     List<Holder<PlacedFeature>> modernFeatures, boolean noodle) {
        this(biomeSource, settings, seed, generatorType, lushDecoration, modernFeatures, noodle,
                null);
    }

    /**
     * The main constructor (M37), with the line/plane feature of a line/plane dimension.
     *
     * <p>Every other constructor delegates here with {@code linePlaneFeature == null}, so the
     * behaviour of the existing random dimensions (including the noodle one) is unchanged. When
     * {@code linePlaneFeature} is non-null the generator is the line/plane kind
     * ({@link #linePlane()}): the settings function returns <b>only</b> that placed feature for
     * every biome — no 20w14 random decoration, no lush decoration, no 26.3 modern features, no ore
     * pass — because the world of a line/plane dimension is exactly the deterministic geometry.
     *
     * @param linePlaneFeature the single placed feature of a line/plane dimension, or {@code null}
     */
    public RandomNoiseChunkGenerator(BiomeSource biomeSource, Holder<NoiseGeneratorSettings> settings,
                                     long seed, int generatorType,
                                     @Nullable BiomeGenerationSettings lushDecoration,
                                     List<Holder<PlacedFeature>> modernFeatures, boolean noodle,
                                     @Nullable Holder<PlacedFeature> linePlaneFeature) {
        this(biomeSource, settings, seed, generatorType, lushDecoration, modernFeatures, noodle,
                linePlaneFeature, false);
    }

    /**
     * The full M39 constructor: the line/plane kind, optionally with the normal per-biome decoration
     * ({@code linePlane.decoration}).
     *
     * <p>Every other constructor delegates here with {@code linePlaneDecoration == false}, so the
     * pre-M39 behaviour of the existing random dimensions is untouched.
     */
    public RandomNoiseChunkGenerator(BiomeSource biomeSource, Holder<NoiseGeneratorSettings> settings,
                                     long seed, int generatorType,
                                     @Nullable BiomeGenerationSettings lushDecoration,
                                     List<Holder<PlacedFeature>> modernFeatures, boolean noodle,
                                     @Nullable Holder<PlacedFeature> linePlaneFeature,
                                     boolean linePlaneDecoration) {
        // The settings function is what makes 20w14's per-biome random decoration survive under a
        // vanilla noise generator; without it every _generated biome would decorate with nothing.
        super(biomeSource, cachedSettingsGetter(lushDecoration, modernFeatures, linePlaneFeature,
                linePlaneDecoration));
        this.settings = settings;
        this.delegate = new NoiseBasedChunkGenerator(biomeSource, settings);
        this.seed = seed;
        this.generatorType = generatorType;
        this.lushDecoration = lushDecoration;
        this.modernFeatures = modernFeatures == null ? List.of() : List.copyOf(modernFeatures);
        this.noodle = noodle;
        this.linePlaneFeature = linePlaneFeature;
        this.linePlaneDecoration = linePlaneDecoration && linePlaneFeature != null;
    }

    /**
     * The lush constructor, kept for callers that only have the 20w14 fields: no modern features.
     */
    public RandomNoiseChunkGenerator(BiomeSource biomeSource, Holder<NoiseGeneratorSettings> settings,
                                     long seed, int generatorType,
                                     @Nullable BiomeGenerationSettings lushDecoration) {
        this(biomeSource, settings, seed, generatorType, lushDecoration, List.of());
    }

    /**
     * The non-lush constructor, kept for the codec and for callers that only have the 20w14 fields.
     */
    public RandomNoiseChunkGenerator(BiomeSource biomeSource, Holder<NoiseGeneratorSettings> settings,
                                     long seed, int generatorType) {
        this(biomeSource, settings, seed, generatorType, null, List.of());
    }

    /**
     * The generation-settings function handed to {@code super}: one cache per generator.
     *
     * <p>A per-instance cache (rather than a static one) keeps a datapack reload or a second server in
     * the same JVM from reusing stale biome settings.
     *
     * <p>M37: for a line/plane dimension the function is the constant {@link #linePlaneSettings}
     * (the world is the geometry and nothing else). Every other random dimension goes through
     * {@code FeatureIntegration}, which is the shared per-biome settings merge (20w14 random
     * decoration + lush decoration + 26.3 modern features + the M37 host-agnostic ore/chorus pass on
     * {@code _generated} biomes); it keeps the feature-count/order semantics of
     * {@code RandomFeatureFactory} exactly and is the same function the level's decoration loop sees.
     */
    private static java.util.function.Function<Holder<Biome>, BiomeGenerationSettings>
            cachedSettingsGetter(@Nullable BiomeGenerationSettings lushDecoration,
                                 List<Holder<PlacedFeature>> modernFeatures,
                                 @Nullable Holder<PlacedFeature> linePlaneFeature,
                                 boolean linePlaneDecoration) {
        if (linePlaneFeature != null) {
            if (!linePlaneDecoration) {
                BiomeGenerationSettings linePlane = linePlaneSettings(linePlaneFeature);
                return holder -> linePlane;
            }
            // M39: geometry + the ordinary per-biome decoration. The merge happens once per biome
            // (the decoration loop asks for every biome of the chunk); the geometry feature is
            // appended after the merged features so it exists before later steps look at the world.
            List<Holder<PlacedFeature>> modern = modernFeatures == null
                    ? List.of()
                    : List.copyOf(modernFeatures);
            Map<Holder<Biome>, BiomeGenerationSettings> decorated = new ConcurrentHashMap<>();
            return holder -> decorated.computeIfAbsent(holder,
                    biome -> linePlaneDecoratedSettings(biome, linePlaneFeature, modern));
        }
        List<Holder<PlacedFeature>> modern = modernFeatures == null
                ? List.of()
                : List.copyOf(modernFeatures);
        Map<Holder<Biome>, BiomeGenerationSettings> cache = new ConcurrentHashMap<>();
        return holder -> cache.computeIfAbsent(holder,
                biome -> net.jhjack.infinity.server.FeatureIntegration.settingsFor(
                        biome, lushDecoration, modern));
    }

    /**
     * M39: the generation settings of one biome of a decorated line/plane dimension.
     *
     * <p>The world is still the deterministic geometry; the 20w14/lush/modern decoration of the
     * biome is merged normally (vanilla biomes keep their own settings) and the geometry feature is
     * appended at {@code LOCAL_MODIFICATIONS} for <b>every</b> biome — the geometry must exist
     * whatever biome a column belongs to.
     *
     * <p>The decoration is deliberately the ordinary integration path: the global
     * {@code FallingBlockGuard}/{@code GenerationFluidFilter} mixins (owned by guard-dev) are what
     * keep generated falling blocks / fluid sources bounded; this method adds no new placement
     * machinery.
     */
    public static BiomeGenerationSettings linePlaneDecoratedSettings(
            Holder<Biome> biome, Holder<PlacedFeature> geometry,
            @Nullable List<Holder<PlacedFeature>> modernFeatures) {
        BiomeGenerationSettings merged = net.jhjack.infinity.server.FeatureIntegration.settingsFor(
                biome, null, modernFeatures);
        BiomeGenerationSettings.PlainBuilder builder = new BiomeGenerationSettings.PlainBuilder();
        for (Holder<net.minecraft.world.level.levelgen.carver.WorldCarver> carver
                : merged.getCarvers()) {
            builder.addCarver(carver);
        }
        List<HolderSet<PlacedFeature>> features = merged.features();
        GenerationStep.Decoration[] steps = GenerationStep.Decoration.values();
        for (int step = 0; step < features.size() && step < steps.length; step++) {
            for (Holder<PlacedFeature> feature : features.get(step)) {
                builder.addFeature(steps[step], feature);
            }
        }
        builder.addFeature(GenerationStep.Decoration.LOCAL_MODIFICATIONS, geometry);
        return builder.build();
    }

    /**
     * The per-biome generation settings of a line/plane dimension: <b>one</b> placed feature at the
     * {@code LOCAL_MODIFICATIONS} step, no carvers and no other features.
     *
     * <p>The feature holder is a {@code Holder.direct} owned by the dimension's
     * {@link net.jhjack.infinity.worldgen.feature.LinePlaneFeature}; it is never registry-keyed and
     * never serialised. Returning the same {@code BiomeGenerationSettings} instance for every biome
     * is intentional: all biomes of a line/plane dimension carry the same single feature, so
     * 26.3's {@code FeatureSorter} has exactly one node per biome and no cross-biome order edge can
     * form.
     *
     * <p>The step is {@code LOCAL_MODIFICATIONS} (the earliest decoration step that features use),
     * so the geometry exists before a structure/feature of a later step could look at the world.
     * Anything a data pack adds to the dimension through structures is untouched; the decoration is
     * deliberately replaced, see the class javadoc.
     */
    public static BiomeGenerationSettings linePlaneSettings(Holder<PlacedFeature> feature) {
        BiomeGenerationSettings.PlainBuilder builder = new BiomeGenerationSettings.PlainBuilder();
        builder.addFeature(GenerationStep.Decoration.LOCAL_MODIFICATIONS, feature);
        return builder.build();
    }

    /**
     * The generation settings of one biome: vanilla settings plus the 20w14 random features when the
     * biome is a generated one.
     *
     * <p>A generated biome is recognised by its key ({@code _generated:<id>}), exactly like
     * {@code InfinityBiomeSource#generationSettings}, so a dimension behaves the same no matter which
     * generator produced it. Vanilla biomes keep their own features and are never decorated here —
     * 20w14 only magicized <i>unregistered</i> ids.
     */
    public static BiomeGenerationSettings settingsFor(Holder<Biome> biome) {
        return settingsFor(biome, null, List.of());
    }

    /**
     * The generation settings of one biome, with an optional vanilla decoration prepended to the
     * generated biomes' 32 random features.
     *
     * @param lushDecoration {@code minecraft:plains}' settings for a lush dimension, {@code null}
     *                       otherwise. Vanilla biomes ignore it (they already carry their own).
     */
    public static BiomeGenerationSettings settingsFor(Holder<Biome> biome,
                                                      @Nullable BiomeGenerationSettings lushDecoration) {
        return settingsFor(biome, lushDecoration, List.of());
    }

    /**
     * The generation settings of one biome, with the dimension's modern 26.3 features merged in.
     *
     * <p>A generated biome ({@code _generated:<id>}) is recognised by its key, exactly like
     * {@link #settingsFor(Holder)}, so a dimension behaves the same no matter which generator
     * produced it. Vanilla biomes keep their own features and are never decorated here — 20w14 only
     * magicized <i>unregistered</i> ids, and so does this port.
     *
     * <p>Note that the biome comes from the server's biome source, so a {@code _generated:<id>}
     * biome created by {@code RandomBiomeFactory} carries {@link BiomeGenerationSettings#EMPTY}
     * (no carvers, no features) and is therefore "synthetic" for
     * {@link RandomFeatureFactory#settingsFor(int, BiomeGenerationSettings,
     * BiomeGenerationSettings, List)}.
     *
     * @param lushDecoration {@code minecraft:plains}' settings for a lush dimension, {@code null}
     *                       otherwise
     * @param modernFeatures the resolved 26.3 placed features of the dimension (see
     *                       {@link ModernFeatures}); empty for the plain 20w14 decoration
     */
    public static BiomeGenerationSettings settingsFor(Holder<Biome> biome,
                                                      @Nullable BiomeGenerationSettings lushDecoration,
                                                      @Nullable List<Holder<PlacedFeature>> modernFeatures) {
        BiomeGenerationSettings vanilla = biome.value().getGenerationSettings();
        Optional<Identifier> key = biome.unwrapKey().map(k -> k.identifier());
        if (key.isEmpty() || !RandomBiomeRegistry.isGenerated(key.get())) {
            return vanilla;
        }
        int oldId = RandomBiomeRegistry.parseOldId(key.get());
        if (oldId == RandomBiomeRegistry.UNKNOWN_OLD_ID) {
            return vanilla;
        }
        return RandomFeatureFactory.settingsFor(oldId, vanilla, lushDecoration, modernFeatures);
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract: terrain and heights are the vanilla noise generator's
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        var terrain = this.delegate.buildTerrain(chunk, blender, randomState, structureManager, biomeManager,
                carverBiomeRegion, possibleBiomes);
        if (inverted()) return terrain.thenApply(result -> {
            MirrorTerrain.mirrorChunk(result, false);
            return result;
        });
        var cities = monuments;
        if (cities != null) return terrain.thenApply(result -> cities.place(result, biomeManager));
        if (!packedVoid() && (!linePlane() || linePlaneDecoration)
                && getBiomeSource() instanceof ClimateBiomeSource source) {
            boolean sky = PlanTuning.skyForms(), wild = PlanTuning.wildForms();
            if (!sky && !wild) return terrain;
            var noise = settings.value().noiseSettings();
            int sea = settings.value().seaLevel();
            return terrain.thenApply(result -> {
                if (sky) SkyForms.decorate(result, source, seed, generatorType, noise.minY(), noise.height(), sea);
                if (wild) wildForms.decorate(result, source, seed, generatorType, noise.minY(), noise.height(), sea);
                return result;
            });
        }
        return terrain;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        if (UndergroundLandmark.FLOOR.isBound()) return UndergroundLandmark.FLOOR.get();
        if (inverted()) return heightAccessor.getMaxY() + 1;
        return this.delegate.getBaseHeight(x, z, type, heightAccessor, randomState);
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        if (RegionalPieces.MODEL.isBound()) return RegionalPieces.MODEL.get();
        NoiseColumn column = this.delegate.getBaseColumn(x, z, heightAccessor, randomState);
        return inverted() ? MirrorTerrain.mirrorColumn(column, getMinY(), getGenDepth(), false) : column;
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
        if (!inverted()) this.delegate.spawnOriginalMobs(worldGenRegion);
    }

    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
        // The upward-facing height map of a reflected world ends at the build limit.
        if (!inverted()) {
            OncePerChunkFeature.decorate(() -> super.applyBiomeDecoration(level, chunk, structures));
            if (!megastructure() && !packedVoid() && (!linePlane() || linePlaneDecoration)) {
                if (PlanTuning.skyForms()) net.jhjack.infinity.worldgen.feature.MicroLandforms.place(level, chunk, seed);
                if (PlanTuning.wildForms()) {
                    WildForms.patch(level, chunk, seed);
                    FloatingFields.place(level, chunk, seed, floatingFieldTop);
                }
            }
        }
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        this.delegate.addDebugScreenInfo(text, randomState, feetPos, samplerContext);
    }

    @Override
    public int getGenDepth() {
        return RegionalPieces.MODEL.isBound() ? 384 : this.delegate.getGenDepth();
    }

    @Override
    public int getMinY() {
        return RegionalPieces.MODEL.isBound() ? -64 : this.delegate.getMinY();
    }

    @Override
    public int getSeaLevel() {
        return RegionalPieces.MODEL.isBound() ? 63 : this.delegate.getSeaLevel();
    }

    // ---------------------------------------------------------------------------------------
    // M41-B4: dimension-context spawn supplement
    // ---------------------------------------------------------------------------------------

    /**
     * {@inheritDoc}
     *
     * <p>M41-B4: the environment-attribute table plus {@link DimensionSpawnFactory}'s
     * context-matching entries (water body → fish/drowned, lava sea → strider). The result is cached
     * per category and keyed by the base list identity, so the several-thousand calls per tick
     * of {@code NaturalSpawner} stay allocation-free for the categories and dimensions the
     * supplement does not touch. Structure spawn overrides (returned by {@code super} before the
     * environment attribute) are augmented too, but only their matching category, and they are
     * re-augmented whenever the base object changes.
     */
    @Override
    public WeightedList<MobSpawnSettings.SpawnerData> getMobsAt(
            Level level, StructureManager structureManager, MobCategory mobCategory, BlockPos pos) {
        WeightedList<MobSpawnSettings.SpawnerData> base =
                super.getMobsAt(level, structureManager, mobCategory, pos);
        DimensionSpawnContext context = this.dimensionContext;
        if (!DimensionSpawnFactory.supplements(mobCategory, context)) {
            return base;
        }
        int slot = mobCategory.ordinal() * TABLE_SLOTS + (System.identityHashCode(base) & (TABLE_SLOTS - 1));
        AugmentedTable cached = this.mobsAtCache.get(slot);
        if (cached != null && cached.base() == base && cached.context() == context) {
            return cached.augmented();
        }
        WeightedList<MobSpawnSettings.SpawnerData> augmented =
                DimensionSpawnFactory.augment(base, mobCategory, context);
        this.mobsAtCache.set(slot, new AugmentedTable(context, base, augmented));
        return augmented;
    }

    /**
     * Installs the M41-B4 dimension context; called by {@code RandomWorldPlan} right after the
     * generator is built (the context is derived from the built settings).
     */
    public void dimensionContext(DimensionSpawnContext context) {
        this.dimensionContext = context;
    }

    /** The M41-B4 dimension context, or {@code null} when it was never installed. */
    public @Nullable DimensionSpawnContext dimensionContext() {
        return this.dimensionContext;
    }

    // ---------------------------------------------------------------------------------------
    // Structure/biome plumbing: identical to the base implementation, but the delegate owns the
    // noise-aware pieces, so both are kept in sync by forwarding.
    // ---------------------------------------------------------------------------------------

    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        // M40: the cheapest structure gate. A normal dimension never sees infinity:packed_* sets
        // (withoutPacked returns the original lookup untouched when nothing is registered, i.e. the
        // default configuration), a packed dimension sees ONLY its own set (fail-closed: an empty
        // lookup when its registration is missing). The structure instance's own dimension gate is
        // the second layer, so a filtering bug degrades to "no structure", not to a leak.
        if (structureSets instanceof HolderLookup.RegistryLookup<StructureSet> lookup) {
            if (!packedVoid() && !inverted() && net.jhjack.infinity.InfinityConfig.structurePoolAll()
                    && net.jhjack.infinity.worldgen.GeneratedStructureRegistry.enabled()
                    && lookup.listElements().anyMatch(h -> h.key().identifier().getNamespace().equals("infinity")
                    && h.key().identifier().getPath().startsWith("regional_"))) {
                var rules = new RegionalLandmarks(seed, getBiomeSource().possibleBiomes());
                regionalLandmarks = rules;
                return super.createState(rules.filter(lookup), randomState, legacyLevelSeed);
            }
            HolderLookup<StructureSet> filtered = packedVoid()
                    ? PackedStructures.onlyOwnPacked(lookup, this.packedDimensionId)
                    : PackedStructures.withoutPacked(RegionalLandmarks.withoutRegional(lookup));
            return super.createState(filtered, randomState, legacyLevelSeed);
        }
        return super.createState(structureSets, randomState, legacyLevelSeed);
    }

    @Override
    public CompletableFuture<ChunkAccess> createBiomes(RandomState randomState, Blender blender,
                                                       StructureManager structureManager,
                                                       ChunkAccess chunk) {
        return this.delegate.createBiomes(randomState, blender, structureManager, chunk);
    }

    @Override
    public void createStructures(net.minecraft.core.RegistryAccess registryAccess,
                                 ChunkGeneratorStructureState structureState,
                                 StructureManager structureManager, ChunkAccess chunk,
                                 net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager templateManager,
                                 net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> levelKey) {
        // M40: MUST be `super`, not the delegate. This is what makes context.chunkGenerator() the
        // wrapper itself, which is the only per-dimension signal a PackedStructure gate can read.
        // The delegate does not override createStructures, so the two calls are byte-equivalent.
        if (inverted()) return;
        super.createStructures(registryAccess, structureState, structureManager, chunk,
                templateManager, levelKey);
    }

    @Override
    public void createReferences(WorldGenLevel level, StructureManager structureManager,
                                 ChunkAccess chunk) {
        if (!inverted()) super.createReferences(level, structureManager, chunk);
    }

    @Override
    public com.mojang.datafixers.util.Pair<BlockPos, Holder<net.minecraft.world.level.levelgen.structure.Structure>>
            findNearestMapStructure(net.minecraft.server.level.ServerLevel level,
                                    net.minecraft.core.HolderSet<net.minecraft.world.level.levelgen.structure.Structure> structures,
                                    BlockPos pos, int radius, boolean skipExistingChunks) {
        return super.findNearestMapStructure(level, structures, pos, radius, skipExistingChunks);
    }

    @Override
    public void validate() {
        this.delegate.validate();
    }

    @Override
    public net.minecraft.world.level.ChunkPos getOrigin(RandomState randomState) {
        return this.delegate.getOrigin(randomState);
    }

    // ---------------------------------------------------------------------------------------
    // Accessors
    // ---------------------------------------------------------------------------------------

    /** The (direct) settings holder this generator was built with. */
    public Holder<NoiseGeneratorSettings> settingsHolder() {
        return this.settings;
    }

    /** The settings value, for {@code /infinity sample} and the create log. */
    public NoiseGeneratorSettings settings() {
        return this.settings.value();
    }

    /** The vanilla generator doing the actual terrain work. */
    public NoiseBasedChunkGenerator delegate() {
        return this.delegate;
    }

    /**
     * The vanilla decoration a lush dimension merges into its generated biomes
     * ({@code minecraft:plains}' settings), or {@code null} for a normal 20w14 dimension.
     */
    public @Nullable BiomeGenerationSettings lushDecoration() {
        return this.lushDecoration;
    }

    /**
     * The 26.3 placed features this dimension adds to its generated biomes (1–3, resolved by
     * {@link RandomWorldPlan#create} from {@link ModernFeatures#pickIds(int)}).
     *
     * <p>Never {@code null}; empty for a stem decoded from the codec (the list is runtime-only) and
     * for callers that used the 3-/4-arg constructors.
     */
    public List<Holder<PlacedFeature>> modernFeatures() {
        return this.modernFeatures;
    }

    /**
     * True when this generator is the M28 noodle kind: the terrain is the hollow noodle graph of
     * {@link NoodleNoise}, the dimension uses the overworld shape and the plan reports
     * {@code preset=noodle}.
     *
     * <p>Diagnostics only ({@code /infinity info}/{@code /infinity sample}/{@code [create]} log);
     * the value is not part of the codec and a decoded stem reports {@code false}.
     */
    public boolean noodle() {
        return this.noodle;
    }

    /**
     * True when this generator is the M37 line/plane kind: the terrain is the air-world settings of
     * {@link LinePlaneNoise} and the only decoration is the deterministic
     * {@link net.jhjack.infinity.worldgen.feature.LinePlaneFeature} attached to every biome.
     *
     * <p>Diagnostics only, exactly like {@link #noodle()}; the value is not part of the codec.
     */
    public boolean linePlane() {
        return this.linePlaneFeature != null;
    }

    /**
     * The single placed feature of a line/plane dimension, or {@code null} for every other random
     * dimension (see {@link #linePlane()}).
     */
    public @Nullable Holder<PlacedFeature> linePlaneFeature() {
        return this.linePlaneFeature;
    }

    /** M39: true when a line/plane dimension also gets the normal per-biome decoration. */
    public boolean linePlaneDecoration() {
        return this.linePlaneDecoration;
    }

    /**
     * M40: binds this generator to the packed-void dimension {@code dimensionId}.
     *
     * <p>Called by {@code RandomWorldPlan#create} immediately after construction, on the server
     * thread and before the level exists, exactly like the other runtime-only flags. A codec-decoded
     * stem never calls it, so a decoded packed stem would generate no packed structure (fail-closed).
     */
    public void packed(int dimensionId) {
        this.packedDimensionId = dimensionId;
    }

    /** M40: the packed dimension id this generator serves, or {@link PackedStructures#NO_DIMENSION}. */
    public int packedDimensionId() {
        return this.packedDimensionId;
    }

    /** M40: true when this generator serves a packed-void dimension. */
    public boolean packedVoid() {
        return this.packedDimensionId != PackedStructures.NO_DIMENSION;
    }

    public long seed() {
        return this.seed;
    }

    public int generatorType() {
        return this.generatorType;
    }

    /**
     * {@code NOODLE} / {@code LINE_PLANE} / {@code PACKED} / {@code SURFACE} / {@code CAVES} /
     * {@code FLOATING}, for logs and {@code /infinity sample}.
     */
    public String typeName() {
        if (this.noodle) {
            return "NOODLE";
        }
        if (linePlane()) {
            return "LINE_PLANE";
        }
        if (packedVoid()) {
            return "PACKED";
        }
        return switch (this.generatorType) {
            case 0 -> "SURFACE";
            case 1 -> "CAVES";
            case 2 -> "FLOATING";
            default -> "UNKNOWN(" + this.generatorType + ")";
        };
    }

    /**
     * The concrete noise preset of this generator ({@code noodle}/{@code lineplane}/{@code overworld}
     * /{@code nether}/{@code floating_islands}/{@code end}).
     *
     * <p>The floating family is split in two by {@link RandomWorldPlan#skyIslands(int)}; the seed the
     * plan passed to this generator is the dimension's {@code generatorSeed}, so the name is derived
     * without keeping another field (and without touching the codec). A noodle generator is
     * recognised by the {@code noodle} flag and a line/plane generator by
     * {@link #linePlaneFeature}, not by the seed.
     */
    public String presetName() {
        if (this.noodle) {
            return NoodleDimensions.PRESET_NAME;
        }
        if (linePlane()) {
            return LinePlaneDimensions.PRESET_NAME;
        }
        if (this.generatorType == 2) {
            return RandomWorldPlan.skyIslands((int) this.seed) ? "floating_islands" : "end";
        }
        return RandomWorldPlan.presetName(this.generatorType);
    }

    @Override
    public String toString() {
        return "RandomNoiseChunkGenerator[type=" + typeName() + ", seed=" + this.seed
                + ", seaLevel=" + getSeaLevel() + (this.noodle ? ", noodle" : "")
                + (linePlane() ? ", lineplane" : "")
                + (packedVoid() ? ", packed=" + this.packedDimensionId : "") + "]";
    }
}
