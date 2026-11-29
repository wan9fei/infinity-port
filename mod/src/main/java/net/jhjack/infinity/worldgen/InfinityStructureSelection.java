package net.jhjack.infinity.worldgen;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.StructureSet;

/**
 * Chooses which {@code StructureSet}s a 20w14 dimension may generate.
 *
 * <h2>Original model</h2>
 * {@code BiomeGenerator.GeneratedBiome} adds <b>five</b> random structure features to every random
 * biome:
 *
 * <pre>
 * Util.randomObjectStream(random, 5, Registry.STRUCTURE_FEATURE)
 *     .forEach(structure -&gt; addFeatureStart(randomDecorationStep(), structure.random2(random)));
 * </pre>
 *
 * <p>{@code randomObjectStream} draws {@code 5 + nextInt(5)} types and then {@code distinct()}s
 * them, so a biome gets five <i>different</i> structure types, each with a randomly generated
 * config, and the structure start is allowed in that biome regardless of what 26.3 would call its
 * "natural" biome.
 *
 * <h2>26.3 mapping</h2>
 * 26.3 decides structures per {@code StructureSet}, and {@code ChunkGenerator#createState} receives
 * the <b>whole</b> {@code STRUCTURE_SET} registry for every level. This class is the per-dimension
 * filter: it keeps a deterministic subset of {@value #SET_COUNT} sets, so one dimension can spawn
 * villages while another only spawns ocean monuments.
 *
 * <p>Only sets whose structures list at least one of the dimension's biomes are candidates — 26.3
 * drops the others in {@code ChunkGeneratorStructureState#createForNormal} anyway, and picking from
 * the candidates is what keeps "five structures" from silently becoming zero.
 *
 * <h2>Status since M4c: legacy / A-B only</h2>
 * This was the M4b stopgap, before generated biomes existed: it filtered whole structure <i>sets</i>
 * per dimension, so every biome of the dimension necessarily saw the same structures. M4c replaced it
 * with {@link GeneratedStructureRegistry} (one wrapper {@code Structure} per biome × type, gated by
 * {@code Structure#biomes()}), which is the actual 20w14 model. The class is kept because
 * {@code -Dinfinity.structures.legacy=true} re-enables it for comparison; it is <b>not</b> on the
 * default path any more.
 */
@Deprecated
public final class InfinityStructureSelection {

    /**
     * 20w14's upper bound: {@code randomObjectStream(random, 5, STRUCTURE_FEATURE)} draws
     * {@code nextInt(5)} times, i.e. <b>0–4</b> structure types per biome. The port keeps that
     * distribution (ADR-013 step 1); the per-biome split arrives with M4a.
     */
    public static final int MAX_SET_COUNT = 4;

    /** System property that restores this M4b stopgap ({@code -Dinfinity.structures.legacy=true}). */
    public static final String PROPERTY_LEGACY = "infinity.structures.legacy";

    private InfinityStructureSelection() {}

    /** Whether the legacy per-dimension set filter is enabled (default off since M4c). */
    public static boolean legacyEnabled() {
        return "true".equalsIgnoreCase(System.getProperty(PROPERTY_LEGACY, "false"));
    }

    /**
     * @param all           every structure set of the server's data pack
     * @param possibleBiomes the dimension's biomes (the generator's {@code BiomeSource})
     * @param seed          deterministic seed, normally {@code DimensionSpec#biomeSettingsSeed()}
     */
    public static HolderLookup<StructureSet> select(HolderLookup.RegistryLookup<StructureSet> all,
                                                    Set<Holder<Biome>> possibleBiomes,
                                                    long seed) {
        List<Holder.Reference<StructureSet>> candidates = new ArrayList<>();
        for (Holder.Reference<StructureSet> holder : all.listElements().toList()) {
            if (hasAnyBiome(holder.value(), possibleBiomes)) {
                candidates.add(holder);
            }
        }
        if (candidates.isEmpty()) {
            InfinityMod.LOGGER.info("[structure] no structure set fits this dimension's biomes");
            return all;
        }

        RandomSource random = RandomSource.create(seed);
        // 20w14: nextInt(5) draws -> 0..4 distinct structure types. Zero means "this dimension has
        // no structures at all", which is a legitimate original outcome.
        int wanted = random.nextInt(MAX_SET_COUNT + 1);
        if (wanted == 0) {
            InfinityMod.LOGGER.info("[structure] nextInt(5)=0: this dimension gets no structures");
            return empty(all);
        }
        if (candidates.size() <= wanted) {
            InfinityMod.LOGGER.info("[structure] nextInt(5)={} but only {} candidate set(s); keeping all",
                    wanted, candidates.size());
            return all;
        }

        Set<Holder.Reference<StructureSet>> chosen = new LinkedHashSet<>();
        int guard = 0;
        while (chosen.size() < wanted && guard++ < wanted * 32) {
            chosen.add(candidates.get(random.nextInt(candidates.size())));
        }

        List<String> names = chosen.stream()
                .map(holder -> holder.key().identifier().toString())
                .toList();
        InfinityMod.LOGGER.info("[structure] {} selected for this dimension (nextInt(5)={}, of {} candidate set(s)): {}",
                chosen.size(), wanted, candidates.size(), names);

        return filtered(all, chosen);
    }

    /** A lookup that only exposes {@code chosen}; everything else (tags, keys) delegates. */
    private static HolderLookup<StructureSet> filtered(HolderLookup.RegistryLookup<StructureSet> all,
                                                       Set<Holder.Reference<StructureSet>> chosen) {
        return new HolderLookup.RegistryLookup.Delegate<StructureSet>() {
            @Override
            public HolderLookup.RegistryLookup<StructureSet> parent() {
                return all;
            }

            @Override
            public Optional<Holder.Reference<StructureSet>> get(ResourceKey<StructureSet> id) {
                return all.get(id).filter(chosen::contains);
            }

            @Override
            public Stream<Holder.Reference<StructureSet>> listElements() {
                return chosen.stream();
            }
        };
    }

    /** The "no structures here" lookup (20w14 can draw zero structure types for a biome). */
    private static HolderLookup<StructureSet> empty(HolderLookup.RegistryLookup<StructureSet> all) {
        return filtered(all, Set.of());
    }

    /** Mirrors {@code ChunkGeneratorStructureState#hasBiomesForStructureSet} (private there). */
    private static boolean hasAnyBiome(StructureSet set, Set<Holder<Biome>> possibleBiomes) {
        for (StructureSet.StructureSelectionEntry entry : set.structures()) {
            HolderSet<Biome> biomes = entry.structure().value().biomes();
            for (Holder<Biome> biome : biomes) {
                if (possibleBiomes.contains(biome)) {
                    return true;
                }
            }
        }
        return false;
    }
}
