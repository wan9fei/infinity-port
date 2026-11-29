package net.jhjack.infinity.worldgen.random;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.BiomeMap;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

/**
 * 20w14's {@code MultiNoiseBiomeSource}, rebuilt on {@link PerlinNoise116} and the climate table of
 * {@link BiomeClimatePlan}.
 *
 * <h2>The original algorithm</h2>
 * <pre>
 * // net/minecraft/world/level/biome/MultiNoiseBiomeSource.java (20w14)
 * double d2 = quartX * 1.0181268882175227, d3 = quartZ * 1.0181268882175227;
 * ClimateParameters target = new ClimateParameters(
 *     (temperature.getValue(d2, 0, d3) + temperature.getValue(quartX, 0, quartZ)) * 0.5,
 *     ... humidity, altitude, weirdness ...,
 *     1.0F);
 * return possibleBiomes.stream()
 *     .min(comparing(b -&gt; fitness(b, target)))     // min over the biome's own point list
 *     .orElse(Biomes.THE_END);
 * </pre>
 *
 * <p>So the biome is a function of the <b>quart</b> column only (y is ignored), each of the four
 * noises is sampled twice — once on a 1.0181… stretched coordinate — and averaged, and the winner is
 * the biome whose climate points have the smallest fitness. This class is a direct transliteration;
 * the only adaptation is the biome &rarr; 26.3 mapping.
 *
 * <h2>26.3 mapping</h2>
 * The table is keyed by {@link ResourceKey}: ids {@link BiomeMap} knows keep their vanilla 26.3 biome,
 * every other id becomes {@code _generated:&lt;id&gt;} (registered by {@link RandomBiomeRegistry}).
 * That is the same rule {@code DimensionManager#planKeyFor} applies — see {@link #keyFor(int)}.
 *
 * <h2>Empty tables</h2>
 * A real 20w14 id always has at least one biome (step 19 appends vanilla biomes even when step 18
 * draws none), but the port must stay total: an empty resolved table falls back to
 * {@code minecraft:plains}, like the M2a-2 {@link net.jhjack.infinity.worldgen.InfinityBiomeSource}.
 */
public final class ClimateBiomeSource extends BiomeSource {

    /** Registered name inside {@code BuiltInRegistries.BIOME_SOURCE} (see {@link #register()}). */
    public static final Identifier ID =
            Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "climate");

    /** Biome used when the dimension's table is empty or nothing resolves. */
    public static final ResourceKey<Biome> FALLBACK = ResourceKey.create(
            Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", "plains"));

    /** {@code MultiNoiseBiomeSource}'s magic coordinate stretch. */
    public static final double COORDINATE_STRETCH = 1.0181268882175227;

    /** {@code MultiNoiseBiomeSourceSettings} octave ranges. */
    public static final int CLIMATE_FIRST_OCTAVE = -8;
    public static final int ALTITUDE_FIRST_OCTAVE = -9;
    public static final int CLIMATE_LAST_OCTAVE = -1;

    /** One biome of the dimension's climate table. */
    public record KeyedClimate(ResourceKey<Biome> key, int oldId,
                               List<BiomeClimatePlan.ClimatePoint> points) {

        public KeyedClimate {
            points = List.copyOf(points);
        }
    }

    /** Codec for one climate point (floats stay floats: no string rounding). */
    public static final Codec<BiomeClimatePlan.ClimatePoint> CLIMATE_POINT_CODEC =
            RecordCodecBuilder.create(instance -> instance.group(
                    Codec.FLOAT.fieldOf("temperature")
                            .forGetter(BiomeClimatePlan.ClimatePoint::temperature),
                    Codec.FLOAT.fieldOf("humidity")
                            .forGetter(BiomeClimatePlan.ClimatePoint::humidity),
                    Codec.FLOAT.fieldOf("altitude")
                            .forGetter(BiomeClimatePlan.ClimatePoint::altitude),
                    Codec.FLOAT.fieldOf("weirdness")
                            .forGetter(BiomeClimatePlan.ClimatePoint::weirdness),
                    Codec.FLOAT.fieldOf("weight")
                            .forGetter(BiomeClimatePlan.ClimatePoint::weight)
            ).apply(instance, BiomeClimatePlan.ClimatePoint::new));

    /**
     * Stores the resolved holders plus the climate table, so a round trip through {@code RegistryOps}
     * needs no {@code bind()} (the holders come back resolved).
     */
    public static final MapCodec<ClimateBiomeSource> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    Biome.CODEC.listOf().fieldOf("biomes").forGetter(ClimateBiomeSource::codecHolders),
                    CLIMATE_POINT_CODEC.listOf().listOf().fieldOf("climate")
                            .forGetter(ClimateBiomeSource::codecPoints),
                    Codec.LONG.fieldOf("seed").forGetter(ClimateBiomeSource::seed)
            ).apply(instance, ClimateBiomeSource::fromCodec));

    private final List<KeyedClimate> table;
    private final long seed;

    /**
     * M39 {@code biome.size.min/max}: the climate cell size in blocks this source samples with
     * (1024 = the pre-M39 octave range, bit for bit). Derived from the dimension's biome-settings
     * seed when the configured range is non-degenerate, so the choice is part of the id's pure
     * function and needs no codec field.
     */
    private final int biomeSizeBlocks;

    private final PerlinNoise116 temperatureNoise;
    private final PerlinNoise116 humidityNoise;
    private final PerlinNoise116 altitudeNoise;
    private final PerlinNoise116 weirdnessNoise;

    /** Registry the keys are resolved against; {@code null} until {@link #bind(HolderGetter)}. */
    private volatile HolderGetter<Biome> lookup;

    /** Resolved table; {@code null} until the first {@link #resolved()} call. */
    private volatile Resolved resolved;

    /**
     * @param table the dimension's climate table, in spec order; may be empty, in which case the
     *              source falls back to {@link #FALLBACK}
     * @param seed  {@code DimensionSpec#biomeSettingsSeed()}; the four noise seeds are this {@code +0}
     *              to {@code +3}
     */
    public ClimateBiomeSource(List<KeyedClimate> table, long seed) {
        this(table, seed, PlanTuning.pick(PlanTuning.biomeSizeRange(), seed,
                PlanTuning.BIOME_SIZE_SALT));
    }

    /**
     * M39: explicit climate cell size, used by a persisted plan (so an old dimension keeps the
     * biome scale it was generated with even after the config changed).
     */
    public ClimateBiomeSource(List<KeyedClimate> table, long seed, int biomeSizeBlocks) {
        this.seed = seed;
        this.biomeSizeBlocks = Math.max(64, biomeSizeBlocks);
        Map<ResourceKey<Biome>, KeyedClimate> merged = new LinkedHashMap<>();
        for (KeyedClimate entry : table) {
            // Two ids can collapse onto one 26.3 biome (generated biomes disabled, or two 1.16 ids
            // sharing a vanilla key). Merge their climate points instead of dropping one: the biome
            // stays selectable through either id, which is what 20w14's per-Biome map did.
            merged.merge(entry.key(), entry, ClimateBiomeSource::mergePoints);
        }
        this.table = List.copyOf(merged.values());

        // M39: the octave range of the four perlin noises follows the configured biome size. The
        // default 1024 blocks maps to -8 (climate) / -9 (altitude), i.e. exactly the pre-M39
        // constants; a smaller cell size (e.g. 512) gives -7/-8 and twice as many biomes per area.
        int climateFirstOctave = PlanTuning.climateFirstOctaveFor(this.biomeSizeBlocks);
        int altitudeFirstOctave = climateFirstOctave - 1;

        // The original creates the four noises from the same seed with +0/+1/+2/+3 offsets, and
        // WorldgenRandom(long) is a plain java.util.Random.
        this.temperatureNoise = PerlinNoise116.ofRange(
                new Random(seed), climateFirstOctave, CLIMATE_LAST_OCTAVE);
        this.humidityNoise = PerlinNoise116.ofRange(
                new Random(seed + 1L), climateFirstOctave, CLIMATE_LAST_OCTAVE);
        this.altitudeNoise = PerlinNoise116.ofRange(
                new Random(seed + 2L), altitudeFirstOctave, CLIMATE_LAST_OCTAVE);
        this.weirdnessNoise = PerlinNoise116.ofRange(
                new Random(seed + 3L), climateFirstOctave, CLIMATE_LAST_OCTAVE);
    }

    private static KeyedClimate mergePoints(KeyedClimate first, KeyedClimate second) {
        if (second.points().isEmpty()) {
            return first;
        }
        if (first.points().isEmpty()) {
            return second;
        }
        List<BiomeClimatePlan.ClimatePoint> merged = new ArrayList<>(first.points());
        merged.addAll(second.points());
        return new KeyedClimate(first.key(), first.oldId(), merged);
    }

    /** Codec path: holders are already resolved (they come from {@code RegistryOps}). */
    private static ClimateBiomeSource fromCodec(List<Holder<Biome>> holders,
                                                List<List<BiomeClimatePlan.ClimatePoint>> climate,
                                                long seed) {
        List<KeyedClimate> entries = new ArrayList<>(holders.size());
        for (int i = 0; i < holders.size(); i++) {
            ResourceKey<Biome> key = holders.get(i).unwrapKey().orElse(FALLBACK);
            List<BiomeClimatePlan.ClimatePoint> points = i < climate.size() && !climate.get(i).isEmpty()
                    ? climate.get(i)
                    : List.of(BiomeClimatePlan.ClimatePoint.neutral());
            entries.add(new KeyedClimate(key, -1, points));
        }
        ClimateBiomeSource source = new ClimateBiomeSource(entries, seed);
        if (!holders.isEmpty()) {
            source.resolved = buildResolved(holders, source.pointsOf(holders));
        }
        return source;
    }

    /**
     * Test seam: a source whose table is already resolved, so the selection can be exercised without
     * a registry (direct holders). Production paths go through {@link #bind(HolderGetter)}.
     */
    static ClimateBiomeSource forResolvedTable(List<Holder<Biome>> holders,
                                               List<List<BiomeClimatePlan.ClimatePoint>> points,
                                               long seed) {
        List<KeyedClimate> entries = new ArrayList<>(holders.size());
        for (int i = 0; i < holders.size(); i++) {
            int index = i;
            ResourceKey<Biome> key = holders.get(i).unwrapKey()
                    .orElseGet(() -> RandomBiomeRegistry.keyFor(index));
            entries.add(new KeyedClimate(key, index, points.get(index)));
        }
        ClimateBiomeSource source = new ClimateBiomeSource(entries, seed);
        source.resolved = buildResolved(holders, points);
        return source;
    }

    /**
     * Registers the codec under {@code BIOME_SOURCE}.
     *
     * <p><b>Not called in M9.</b> Built-in registries are frozen before the first level is built, and
     * the only mod-init hook ({@code InfinityMod#onInitialize}) is outside the M9 file budget. The
     * source is still fully usable: the level stem of a runtime dimension is never serialised, and an
     * encoder uses {@link #CODEC} directly instead of the registry entry.
     */
    public static void register() {
        try {
            if (!BuiltInRegistries.BIOME_SOURCE.containsKey(ID)) {
                Registry.register(BuiltInRegistries.BIOME_SOURCE, ID, CODEC);
                InfinityMod.LOGGER.info("[worldgen] registered biome source {}", ID);
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.info("[worldgen] biome source {} stays unregistered ({}); its codec is "
                    + "only needed for level-stem serialisation", ID, t.toString());
        }
    }

    /**
     * Binds the biome registry the keys are resolved against.
     *
     * <p>Called by {@code DimensionManager} with
     * {@code registryAccess().lookupOrThrow(Registries.BIOME)} <b>before</b> the generator is built, so
     * an unknown biome becomes a warning instead of a crash during generation.
     *
     * @return {@code this}, for chaining
     */
    public ClimateBiomeSource bind(HolderGetter<Biome> lookup) {
        if (lookup == null) {
            throw new IllegalArgumentException("lookup must not be null");
        }
        synchronized (this) {
            this.lookup = lookup;
            this.resolved = null;
        }
        return this;
    }

    // ---------------------------------------------------------------------------------------
    // BiomeSource contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends BiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return resolved().holders().stream();
    }

    @Override
    public BiomeResolver createResolver(Climate.Sampler sampler) {
        // The sampler is ignored on purpose: 20w14's climate is sampled by this class' own four
        // perlin noises, not by 26.3's density-function climate.
        Resolved snapshot = resolved();
        java.util.Map<Long, Integer> columns = new java.util.concurrent.ConcurrentHashMap<>();
        return (quartX, quartY, quartZ) -> {
            // 20w14's getNoiseBiome ignores y, but 26.3 asks once per *vertical* quart position —
            // 96 times per 384-high chunk. Memoising the (quartX, quartZ) column is therefore a ~96x
            // saving and keeps chunk generation inside the vanilla budget. The cache is bounded and
            // dropped when it grows, so a long-lived resolver (ServerLevel#getUncachedNoiseBiome)
            // cannot leak.
            long key = ((long) quartX << 32) ^ (quartZ & 0xFFFFFFFFL);
            Integer cached = columns.get(key);
            int index;
            if (cached != null) {
                index = cached;
            } else {
                index = indexAt(snapshot, quartX, quartZ);
                if (columns.size() > MAX_CACHED_COLUMNS) {
                    columns.clear();
                }
                columns.put(key, index);
            }
            return snapshot.holders().get(index);
        };
    }

    /** Bound of the per-resolver column memo; one chunk only needs 16 entries. */
    private static final int MAX_CACHED_COLUMNS = 4096;

    // ---------------------------------------------------------------------------------------
    // Selection
    // ---------------------------------------------------------------------------------------

    /** The biome index at a quart column — the original's {@code getNoiseBiome}. */
    public int biomeIndexAt(int quartX, int quartZ) {
        return indexAt(resolved(), quartX, quartZ);
    }

    private int indexAt(Resolved snapshot, int quartX, int quartZ) {
        double stretchedX = quartX * COORDINATE_STRETCH;
        double stretchedZ = quartZ * COORDINATE_STRETCH;
        float temperature = sample(this.temperatureNoise, quartX, quartZ, stretchedX, stretchedZ);
        float humidity = sample(this.humidityNoise, quartX, quartZ, stretchedX, stretchedZ);
        float altitude = sample(this.altitudeNoise, quartX, quartZ, stretchedX, stretchedZ);
        float weirdness = sample(this.weirdnessNoise, quartX, quartZ, stretchedX, stretchedZ);
        return select(snapshot, temperature, humidity, altitude, weirdness);
    }

    /**
     * The fitness loop for an explicit climate sample.
     *
     * <p>Equivalent to the original's "min over each biome's point list, then min over biomes", with
     * the tie broken by table order (the original's set iteration order is unspecified, so any stable
     * choice is as faithful).
     */
    public int select(float temperature, float humidity, float altitude, float weirdness) {
        return select(resolved(), temperature, humidity, altitude, weirdness);
    }

    private static int select(Resolved snapshot, float temperature, float humidity, float altitude,
                              float weirdness) {
        float[] values = snapshot.pointValues();
        int[] owners = snapshot.pointOwners();
        int bestBiome = 0;
        float bestFitness = Float.POSITIVE_INFINITY;
        for (int i = 0; i < owners.length; i++) {
            int base = i * 5;
            float dt = values[base] - temperature;
            float dh = values[base + 1] - humidity;
            float da = values[base + 2] - altitude;
            float dw = values[base + 3] - weirdness;
            float dWeight = values[base + 4] - 1.0F;
            float fitness = dt * dt + dh * dh + da * da + dw * dw - dWeight * dWeight;
            if (fitness < bestFitness) {
                bestFitness = fitness;
                bestBiome = owners[i];
            }
        }
        return bestBiome;
    }

    private static float sample(PerlinNoise116 noise, int quartX, int quartZ,
                                double stretchedX, double stretchedZ) {
        return (float) ((noise.getValue(stretchedX, 0.0, stretchedZ)
                + noise.getValue(quartX, 0.0, quartZ)) * 0.5);
    }

    // ---------------------------------------------------------------------------------------
    // Resolution
    // ---------------------------------------------------------------------------------------

    /** Resolved holders plus the flattened climate table aligned with them. */
    private record Resolved(List<Holder<Biome>> holders, float[] pointValues, int[] pointOwners) {}

    /** The table the resolver works on (never empty: falls back to {@link #FALLBACK}). */
    Resolved resolved() {
        Resolved cached = this.resolved;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            cached = this.resolved;
            if (cached == null) {
                cached = resolve();
                this.resolved = cached;
            }
            return cached;
        }
    }

    private Resolved resolve() {
        HolderGetter<Biome> registry = this.lookup;
        if (registry == null) {
            throw new IllegalStateException(
                    "[biome] ClimateBiomeSource is not bound: call bind(HolderGetter<Biome>) with "
                            + "registryAccess().lookupOrThrow(Registries.BIOME) before building the "
                            + "chunk generator (biomes=" + this.table.size() + ")");
        }
        List<Holder<Biome>> found = new ArrayList<>(this.table.size());
        List<ResourceKey<Biome>> foundKeys = new ArrayList<>(this.table.size());
        List<List<BiomeClimatePlan.ClimatePoint>> points = new ArrayList<>(this.table.size());
        List<ResourceKey<Biome>> missing = new ArrayList<>();
        for (KeyedClimate entry : this.table) {
            Holder.Reference<Biome> holder = registry.get(entry.key()).orElse(null);
            if (holder == null) {
                missing.add(entry.key());
                continue;
            }
            found.add(holder);
            foundKeys.add(entry.key());
            points.add(entry.points());
        }
        if (!missing.isEmpty()) {
            InfinityMod.LOGGER.warn("[biome] climate source skipped {} unknown biome(s) {}",
                    missing.size(), missing);
        }
        if (found.isEmpty()) {
            Holder.Reference<Biome> fallback = registry.get(FALLBACK).orElse(null);
            if (fallback == null) {
                throw new IllegalStateException("[biome] neither the dimension's biomes nor "
                        + FALLBACK.identifier() + " exist in the bound biome registry");
            }
            InfinityMod.LOGGER.warn("[biome] the dimension's climate table resolved to no biome "
                    + "({} key(s)); falling back to {}", this.table.size(), FALLBACK.identifier());
            found.add(fallback);
            points.add(List.of(BiomeClimatePlan.ClimatePoint.neutral()));
        }
        Resolved resolvedTable = buildResolved(found, points);
        InfinityMod.LOGGER.debug("[biome] climate source resolved {}/{} biome(s), {} point(s); {}",
                found.size(), this.table.size(), resolvedTable.pointOwners().length, describeNoises());
        return resolvedTable;
    }

    /** Flattens the (holder, points) pairs into the resolver's primitive arrays. */
    private static Resolved buildResolved(List<Holder<Biome>> holders,
                                          List<List<BiomeClimatePlan.ClimatePoint>> points) {
        int total = 0;
        for (List<BiomeClimatePlan.ClimatePoint> list : points) {
            total += Math.max(1, list.size());
        }
        float[] values = new float[total * 5];
        int[] owners = new int[total];
        int point = 0;
        for (int biome = 0; biome < holders.size(); biome++) {
            List<BiomeClimatePlan.ClimatePoint> list = points.get(biome);
            if (list.isEmpty()) {
                // A biome without points could never win; give it the neutral sample instead.
                list = List.of(BiomeClimatePlan.ClimatePoint.neutral());
            }
            for (BiomeClimatePlan.ClimatePoint p : list) {
                int base = point * 5;
                values[base] = p.temperature();
                values[base + 1] = p.humidity();
                values[base + 2] = p.altitude();
                values[base + 3] = p.weirdness();
                values[base + 4] = p.weight();
                owners[point] = biome;
                point++;
            }
        }
        return new Resolved(List.copyOf(holders), values, owners);
    }

    /** The climate points of one held biome (codec getter and codec path). */
    private List<List<BiomeClimatePlan.ClimatePoint>> pointsOf(List<Holder<Biome>> holders) {
        List<List<BiomeClimatePlan.ClimatePoint>> points = new ArrayList<>(holders.size());
        for (Holder<Biome> holder : holders) {
            ResourceKey<Biome> key = holder.unwrapKey().orElse(FALLBACK);
            List<BiomeClimatePlan.ClimatePoint> found = List.of();
            for (KeyedClimate entry : this.table) {
                if (entry.key().equals(key)) {
                    found = entry.points();
                    break;
                }
            }
            points.add(found.isEmpty()
                    ? List.of(BiomeClimatePlan.ClimatePoint.neutral())
                    : found);
        }
        return points;
    }

    // ---------------------------------------------------------------------------------------
    // Accessors
    // ---------------------------------------------------------------------------------------

    public long seed() {
        return this.seed;
    }

    /** M39: the climate cell size in blocks this source samples with (default 1024). */
    public int biomeSizeBlocks() {
        return this.biomeSizeBlocks;
    }

    /** M39: the first climate octave implied by {@link #biomeSizeBlocks()} (-8 for 1024). */
    public int climateFirstOctave() {
        return PlanTuning.climateFirstOctaveFor(this.biomeSizeBlocks);
    }

    /** The biome keys of the table, in spec order (diagnostics, surface-rule builder). */
    public List<ResourceKey<Biome>> biomeKeys() {
        List<ResourceKey<Biome>> keys = new ArrayList<>(this.table.size());
        for (KeyedClimate entry : this.table) {
            keys.add(entry.key());
        }
        return List.copyOf(keys);
    }

    /** The resolved holders (never empty). */
    public List<Holder<Biome>> holders() {
        return resolved().holders();
    }

    /** The 1.16 id behind a resolved holder, or {@code -1} after a codec round trip. */
    public int oldIdOf(Holder<Biome> holder) {
        List<Holder<Biome>> available = holders();
        for (int i = 0; i < available.size(); i++) {
            if (available.get(i) == holder) {
                return i < this.table.size() ? this.table.get(i).oldId() : -1;
            }
        }
        return -1;
    }

    /** {@code minecraft:plains, _generated:42, ...} for logs and {@code /infinity info}. */
    public String describe() {
        List<String> names = new ArrayList<>();
        for (Holder<Biome> holder : holders()) {
            names.add(holder.unwrapKey().map(key -> key.identifier().toString()).orElse("?"));
        }
        return String.join(", ", names);
    }

    /** Number of climate points in the table (a biome may own several). */
    public int pointCount() {
        return resolved().pointOwners().length;
    }

    /** {@code "temp=8/8 hum=8/8 alt=9/9 weird=8/8"}, for logs. */
    public String describeNoises() {
        return "temp=" + this.temperatureNoise.populatedLevels() + "/"
                + this.temperatureNoise.levelCount()
                + " hum=" + this.humidityNoise.populatedLevels() + "/"
                + this.humidityNoise.levelCount()
                + " alt=" + this.altitudeNoise.populatedLevels() + "/"
                + this.altitudeNoise.levelCount()
                + " weird=" + this.weirdnessNoise.populatedLevels() + "/"
                + this.weirdnessNoise.levelCount();
    }

    /**
     * The biome key a 1.16 id maps to.
     *
     * <p>Mirrors {@code DimensionManager#planKeyFor}: mapped ids keep their vanilla 26.3 biome, every
     * other id becomes {@code _generated:&lt;id&gt;} unless generated biomes are disabled.
     */
    public static ResourceKey<Biome> keyFor(int oldId) {
        boolean generated = RandomBiomeRegistry.generatedEnabled() && !BiomeMap.isMapped(oldId);
        if (generated) {
            return RandomBiomeRegistry.keyFor(oldId);
        }
        return ResourceKey.create(Registries.BIOME, Identifier.parse(BiomeMap.keyFor(oldId)));
    }

    // Codec getters -------------------------------------------------------------------------

    private List<Holder<Biome>> codecHolders() {
        return holders();
    }

    private List<List<BiomeClimatePlan.ClimatePoint>> codecPoints() {
        return pointsOf(holders());
    }

    @Override
    public String toString() {
        return "ClimateBiomeSource[seed=" + this.seed + ", biomes=" + this.table.size() + "]";
    }
}
