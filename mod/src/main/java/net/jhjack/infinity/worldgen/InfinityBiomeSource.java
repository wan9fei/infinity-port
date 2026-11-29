package net.jhjack.infinity.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

/**
 * Per-dimension {@link BiomeSource}: picks one of the dimension's mixed 1.16 biomes from a 2D noise
 * field instead of 26.3's six-dimensional {@code MultiNoiseBiomeSource}.
 *
 * <h2>Why not {@code MultiNoiseBiomeSource}</h2>
 * 20w14 picks biomes from a weighted list of {@code (temperature, humidity, altitude, weirdness)}
 * points; 26.3's multi noise source needs a {@code Climate.ParameterList} over six axes plus a
 * matching {@code NoiseRouter}. M2a-2 only has to make dimensions look <i>different and stable</i>,
 * so a 2D noise over the dimension's own biome list is enough and keeps the class small. This is a
 * documented deviation from the original (see {@code M2A2-REPORT.md} §7).
 *
 * <h2>Determinism</h2>
 * The biome at a quart position depends only on {@code (seed, quartX, quartZ)} — no RNG state and no
 * chunk order, so re-entering a dimension always shows the same biomes.
 *
 * <h2>26.3 API note: there is no {@code BuiltInRegistries.BIOME}</h2>
 * In 26.3 biomes are a <b>data-driven</b> registry: only the server's {@code RegistryAccess} owns
 * the biome holders, so a key can only be resolved against the level's registry. The source
 * therefore keeps the {@code ResourceKey}s from the dimension spec and resolves them lazily against
 * a {@link HolderGetter} handed in by {@code DimensionManager#createLevel} via
 * {@link #bind(HolderGetter)}. The codec stores holders directly ({@code Biome.CODEC} is a
 * {@code Codec<Holder<Biome>>} and encodes to exactly the same {@code minecraft:plains} strings a
 * {@code ResourceKey} codec would), which makes the stem round-trip through {@code RegistryOps}.
 *
 * <h2>M2 scope: vanilla biomes only</h2>
 * {@code MOD_BIOME_TODO} — {@code infinity:between}/{@code shapes}/{@code busy} are not registered
 * yet; {@link BiomeMap} maps them to {@code minecraft:plains}, and any unknown key is skipped with a
 * log line (never a crash).
 */
public final class InfinityBiomeSource extends BiomeSource {

    /** Registered name of this source inside {@code BuiltInRegistries.BIOME_SOURCE}. */
    public static final Identifier ID = Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "infinity");

    public static final MapCodec<InfinityBiomeSource> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    Biome.CODEC.listOf().fieldOf("biomes")
                            .forGetter(source -> source.holders()),
                    Codec.LONG.fieldOf("seed").forGetter(source -> source.seed)
            ).apply(instance, (holders, seed) -> new InfinityBiomeSource(holders, seed, true))
    );

    /** Biome used when the dimension has no resolvable biome at all. */
    public static final ResourceKey<Biome> FALLBACK = ResourceKey.create(
            Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", "ocean"));

    /** Noise frequency of the biome lookup, in quart coordinates (1/4 block). */
    private static final double FREQUENCY = 0.02;

    /** Keys the dimension asked for, in spec order, duplicates removed. */
    private final List<ResourceKey<Biome>> biomeKeys;
    /** 1.16 biome ids aligned with {@link #biomeKeys} ({@code -1} when unknown); empty after a codec round trip. */
    private final List<Integer> oldBiomeIds;
    private final long seed;
    private final InfinityNoise noise;

    /** Registry the keys are resolved against; {@code null} until {@link #bind(HolderGetter)}. */
    private volatile HolderGetter<Biome> lookup;

    /** Resolved, non-empty holder list; {@code null} until the first {@link #holders()} call. */
    private volatile List<Holder<Biome>> resolved;

    /** Per-holder decoration result; {@code generationSettings} is on the hot path of chunk decoration. */
    private final java.util.Map<Holder<Biome>, BiomeGenerationSettings> settingsCache =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * @param keys the dimension's biome keys (in {@code DimensionSpec#biomeIds} order); may be empty,
     *             in which case the resolver falls back to {@link #FALLBACK}
     * @param seed the dimension's {@code biomeSettingsSeed}, so two ids with the same biome list still
     *             differ
     */
    public InfinityBiomeSource(List<ResourceKey<Biome>> keys, long seed) {
        this(keys, List.of(), seed);
    }

    /**
     * @param keys   the dimension's biome keys (in {@code DimensionSpec#biomeIds} order); may be empty,
     *               in which case the resolver falls back to {@link #FALLBACK}
     * @param oldIds the 1.16 ids the keys were derived from, aligned with {@code keys}; used by
     *               {@link #generationSettings(Holder)} to seed the per-biome random decoration
     * @param seed   the dimension's {@code biomeSettingsSeed}, so two ids with the same biome list still
     *               differ
     */
    public InfinityBiomeSource(List<ResourceKey<Biome>> keys, List<Integer> oldIds, long seed) {
        // LinkedHashSet: keep spec order (the noise index must be stable) but drop duplicates, since
        // two 1.16 ids can map onto the same 26.3 biome.
        List<ResourceKey<Biome>> uniqueKeys = new ArrayList<>(keys.size());
        List<Integer> uniqueIds = new ArrayList<>(keys.size());
        for (int i = 0; i < keys.size(); i++) {
            ResourceKey<Biome> key = keys.get(i);
            if (uniqueKeys.contains(key)) {
                continue;
            }
            uniqueKeys.add(key);
            uniqueIds.add(i < oldIds.size() ? oldIds.get(i) : -1);
        }
        this.biomeKeys = List.copyOf(uniqueKeys);
        this.oldBiomeIds = List.copyOf(uniqueIds);
        this.seed = seed;
        // Mix the seed so the biome field and the terrain field of a dimension are independent.
        this.noise = new InfinityNoise(seed ^ 0x5DEECE66DL);
    }

    /** Codec path: already resolved holders (they come from {@code RegistryOps}). */
    private InfinityBiomeSource(List<Holder<Biome>> holders, long seed, boolean resolved) {
        this.biomeKeys = List.copyOf(holders.stream()
                .map(Holder::unwrapKey)
                .filter(java.util.Optional::isPresent)
                .map(java.util.Optional::get)
                .toList());
        this.oldBiomeIds = List.of();
        this.seed = seed;
        this.noise = new InfinityNoise(seed ^ 0x5DEECE66DL);
        this.resolved = Collections.unmodifiableList(List.copyOf(holders));
    }

    /** Registers the codec so {@code BiomeSource.CODEC} (and therefore the level stem) round-trips. */
    public static void register() {
        Registry.register(BuiltInRegistries.BIOME_SOURCE, ID, CODEC);
        InfinityMod.LOGGER.info("[worldgen] registered biome source {}", ID);
    }

    /**
     * Binds the biome registry the keys are resolved against.
     *
     * <p>Called by {@code DimensionManager} with the server's
     * {@code registryAccess().lookupOrThrow(Registries.BIOME)} <b>before</b> the generator is built:
     * 26.3 has no static biome registry, and resolving early turns "unknown biome" into a warning
     * instead of a crash during chunk generation.
     *
     * @return {@code this}, for chaining
     */
    public InfinityBiomeSource bind(HolderGetter<Biome> lookup) {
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
        return holders().stream();
    }

    /**
     * The biome at a quart position: noise in {@code [-1, 1]} mapped onto the resolved biome list.
     *
     * <p>{@code sampler} is deliberately ignored — this source does not use {@code Climate}, which is
     * what makes it cheap. The returned lambda is stateless apart from the pre-resolved list.
     */
    @Override
    public BiomeResolver createResolver(Climate.Sampler sampler) {
        List<Holder<Biome>> available = holders();
        int size = available.size();
        return (quartX, quartY, quartZ) -> {
            double value = noise.noise2(quartX * FREQUENCY, quartZ * FREQUENCY);
            // [-1,1] -> [0,1) -> [0,size); the noise is inclusive of +/-1, so clamp both ends.
            int index = (int) Math.floor((value * 0.5 + 0.5) * size);
            if (index < 0) {
                index = 0;
            } else if (index >= size) {
                index = size - 1;
            }
            return available.get(index);
        };
    }

    // ---------------------------------------------------------------------------------------
    // Accessors
    // ---------------------------------------------------------------------------------------

    /** The keys this source was built from, in dimension order, duplicates removed. */
    public List<ResourceKey<Biome>> biomeKeys() {
        return biomeKeys;
    }

    public long seed() {
        return seed;
    }

    /**
     * The 1.16 biome id behind a resolved holder, or {@code -1} when the source was rebuilt from a
     * codec (no ids) or the holder is not one of ours.
     *
     * <p>M4a: a generated biome carries its id in the key ({@code _generated:<id>}), so the key wins
     * over the aligned {@link #oldBiomeIds} list. That makes the mapping robust for holders that did
     * not come from this source's own list (a registry lookup, a codec round trip, the client's
     * rebuilt biome) — the decoration of a biome must depend on its id, not on how it was reached.
     */
    public int oldIdFor(Holder<Biome> holder) {
        java.util.Optional<ResourceKey<Biome>> key = holder.unwrapKey();
        if (key.isPresent()) {
            int parsed = RandomBiomeRegistry.oldIdOf(key.get());
            if (parsed != RandomBiomeRegistry.UNKNOWN_OLD_ID) {
                return parsed;
            }
        }
        List<Holder<Biome>> available = holders();
        for (int i = 0; i < available.size(); i++) {
            if (available.get(i) == holder) {
                return i < oldBiomeIds.size() ? oldBiomeIds.get(i) : -1;
            }
        }
        return -1;
    }

    /**
     * The generation settings used by {@code ChunkGenerator}: the vanilla biome's own settings plus
     * {@link RandomFeatureFactory}'s deterministic random features for the biome id.
     *
     * <p>Cached per holder: 26.3 calls the getter once per biome per generation step on every chunk,
     * and rebuilding 32 features that often would dominate chunk generation.
     */
    public BiomeGenerationSettings generationSettings(Holder<Biome> holder) {
        BiomeGenerationSettings cachedSettings = settingsCache.get(holder);
        if (cachedSettings != null) {
            return cachedSettings;
        }
        BiomeGenerationSettings vanilla = holder.value().getGenerationSettings();
        int oldId = oldIdFor(holder);
        // 20w14 only magicizes *unregistered* biome ids. A vanilla biome id resolves through the
        // registry and keeps its vanilla features — so the random 32-feature list (and therefore
        // shapes) must only be attached to `_generated:<id>` biomes. Attaching it to vanilla biomes
        // made shapes appear in dimensions that the original would fill with ordinary trees/ores.
        boolean generated = holder.unwrapKey()
                .map(RandomBiomeRegistry::isGeneratedKey)
                .orElse(false);
        BiomeGenerationSettings settings = generated && oldId >= 0
                ? RandomFeatureFactory.settingsFor(oldId, vanilla)
                : vanilla;
        if (SETTINGS_LOGGED.incrementAndGet() <= 12) {
            InfinityMod.LOGGER.info("[biome] settings {} oldId={} generated={} vanillaSteps={} -> steps={} features={}",
                    holder.unwrapKey().map(k -> k.identifier().toString()).orElse("?"), oldId, generated,
                    vanilla.features().size(), settings.features().size(),
                    settings.features().stream().mapToLong(step -> step.stream().count()).sum());
        }
        settingsCache.put(holder, settings);
        return settings;
    }

    /** Diagnostics cap for the settings log line above. */
    private static final java.util.concurrent.atomic.AtomicInteger SETTINGS_LOGGED =
            new java.util.concurrent.atomic.AtomicInteger();

    /** Resolved, non-empty biome holders. Never empty: falls back to {@link #FALLBACK}. */
    public List<Holder<Biome>> holders() {
        List<Holder<Biome>> cached = resolved;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            cached = resolved;
            if (cached == null) {
                cached = resolve();
                resolved = cached;
            }
            return cached;
        }
    }

    /**
     * Resolves every key against the bound registry.
     *
     * <p>Unknown keys are skipped <b>and logged</b>, never thrown: a 20w14 biome id that has no 26.3
     * counterpart must not make a dimension unenterable. If nothing resolves, the source falls back to
     * plains so that {@code possibleBiomes} is always non-empty (the chunk generator's feature sorter
     * requires it).
     */
    private List<Holder<Biome>> resolve() {
        HolderGetter<Biome> registry = lookup;
        if (registry == null) {
            throw new IllegalStateException(
                    "[biome] InfinityBiomeSource is not bound: call bind(HolderGetter<Biome>) with "
                            + "registryAccess().lookupOrThrow(Registries.BIOME) before building the "
                            + "chunk generator (biomes=" + biomeKeys + ")");
        }
        List<Holder<Biome>> found = new ArrayList<>(biomeKeys.size());
        List<ResourceKey<Biome>> missing = new ArrayList<>();
        for (ResourceKey<Biome> key : biomeKeys) {
            Holder.Reference<Biome> holder = registry.get(key).orElse(null);
            if (holder == null) {
                missing.add(key);
            } else {
                found.add(holder);
            }
        }
        if (!missing.isEmpty()) {
            // A missing _generated key means the biome was never registered on this side: the server
            // creates them in DimensionManager#build before binding the source, the client learns them
            // from BiomeAddPayload (or the login sync). Seeing one here is a real ordering bug, so say
            // so instead of only "unknown biome".
            List<ResourceKey<Biome>> generatedMissing = new ArrayList<>();
            for (ResourceKey<Biome> key : missing) {
                if (RandomBiomeRegistry.isGeneratedKey(key)) {
                    generatedMissing.add(key);
                }
            }
            if (!generatedMissing.isEmpty()) {
                InfinityMod.LOGGER.error(
                        "[biome] {} generated biome(s) are not in the bound registry: {} — the biome "
                                + "was registered on neither side (payload/sync order problem)",
                        generatedMissing.size(), generatedMissing);
            }
            InfinityMod.LOGGER.warn(
                    "[biome] dimension biome source skipped {} unknown biome(s) {}",
                    missing.size(), missing);
        }
        if (found.isEmpty()) {
            Holder.Reference<Biome> plains = registry.get(FALLBACK).orElse(null);
            if (plains == null) {
                throw new IllegalStateException("[biome] neither the dimension's biomes nor "
                        + FALLBACK.identifier() + " exist in the bound biome registry");
            }
            InfinityMod.LOGGER.warn("[biome] dimension has no resolvable biome ({} key(s)); "
                    + "falling back to {}", biomeKeys.size(), FALLBACK.identifier());
            found.add(plains);
        }
        InfinityMod.LOGGER.debug("[biome] resolved {}/{} biome(s): {}",
                found.size(), biomeKeys.size(), describe(found));
        return Collections.unmodifiableList(found);
    }

    /** {@code minecraft:ocean, minecraft:plains, ...}, for {@code /infinity info} and logs. */
    public String describe() {
        return describe(holders());
    }

    private static String describe(List<Holder<Biome>> holders) {
        List<String> names = new ArrayList<>(holders.size());
        for (Holder<Biome> holder : holders) {
            names.add(holder.unwrapKey().map(key -> key.identifier().toString()).orElse("?"));
        }
        return String.join(", ", names);
    }

    @Override
    public String toString() {
        return "InfinityBiomeSource[seed=" + seed + ", biomes=" + biomeKeys + "]";
    }
}

