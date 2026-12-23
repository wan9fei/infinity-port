package net.jhjack.infinity.worldgen.structure;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.GeneratedStructureRegistry;
import net.jhjack.infinity.worldgen.random.Seeds;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.StructureSet;

/** Compute one immutable set of plans for the actual generator, including its vanilla biomes. */
public final class RegionalLandmarks {
    private final Map<Holder<Biome>, List<LandmarkProfiles.Rule>> profiles = new HashMap<>();
    private final Set<String> active = new HashSet<>();
    private final long seed;

    public RegionalLandmarks(long seed, Set<Holder<Biome>> biomes) {
        this.seed = seed;
        for (var biome : biomes) {
            var key = biome.unwrapKey();
            if (key.isEmpty()) continue;
            var rules = LandmarkProfiles.regionalRules(seed, key.get().identifier().toString());
            profiles.put(biome, rules);
            for (var r : rules) active.add(setName(r.type(), r.mode(), r.dense()));
        }
    }

    public static String setName(String type, LandmarkMode mode, boolean dense) {
        return (dense ? "regional_dense_" : "regional_") + mode.name().toLowerCase(Locale.ROOT) + "_" + type;
    }

    public List<LandmarkProfiles.Rule> rules(Holder<Biome> biome) {
        return profiles.getOrDefault(biome, List.of());
    }

    /** Variants of one family share a grid. Break a tie once, before sampling any heights. */
    public boolean accepts(Holder<Biome> biome, String type, LandmarkMode mode, boolean dense, int cx, int cz) {
        int salt = LandmarkProfiles.salt(type);
        LandmarkProfiles.Rule winner = null;
        long priority = Long.MIN_VALUE;
        for (var r : rules(biome)) {
            if (r.dense() != dense || LandmarkProfiles.salt(r.type()) != salt || !r.accepts(seed, cx, cz)) continue;
            long score = Seeds.mix64(seed ^ (cx * 341873128712L + cz * 132897987541L) ^ r.type().hashCode());
            if (winner == null || score > priority) {
                priority = score;
                winner = r;
            }
        }
        return winner != null && winner.mode() == mode && winner.type().equals(type);
    }

    /** Only enabled for ordinary Infinity noise dimensions. Other namespaces and the port ship stay intact. */
    private boolean visible(Holder.Reference<StructureSet> holder) {
        if (PackedStructures.isPackedSetKey(holder.key())) return false;
        Identifier id = holder.key().identifier();
        String path = id.getPath();
        if (id.getNamespace().equals(InfinityMod.MOD_ID)) {
            if (path.startsWith("regional_")) return active.contains(path);
            if (path.equals("underground_landmarks")) return false;
            if (path.startsWith(GeneratedStructureRegistry.PREFIX)) return path.endsWith("_ship_set");
        }
        if (!id.getNamespace().equals("minecraft")) return true;
        return !holder.value().structures().stream().allMatch(entry -> entry.structure().unwrapKey()
                .map(k -> k.identifier().getNamespace().equals("minecraft")
                        && LandmarkProfiles.TYPES.contains(k.identifier().getPath())).orElse(false));
    }

    /** A generator using legacy vanilla sets must not scan all the other modes too. */
    public static HolderLookup.RegistryLookup<StructureSet> withoutRegional(
            HolderLookup.RegistryLookup<StructureSet> lookup) {
        return filtered(lookup, holder -> {
            var id = holder.key().identifier();
            return !id.getNamespace().equals(InfinityMod.MOD_ID) || !id.getPath().startsWith("regional_");
        });
    }

    public HolderLookup<StructureSet> filter(HolderLookup.RegistryLookup<StructureSet> lookup) {
        return filtered(lookup, this::visible);
    }

    private static HolderLookup.RegistryLookup<StructureSet> filtered(
            HolderLookup.RegistryLookup<StructureSet> lookup,
            java.util.function.Predicate<Holder.Reference<StructureSet>> visible) {
        return new HolderLookup.RegistryLookup.Delegate<>() {
            @Override public HolderLookup.RegistryLookup<StructureSet> parent() { return lookup; }
            @Override public Optional<Holder.Reference<StructureSet>> get(ResourceKey<StructureSet> key) {
                return lookup.get(key).filter(visible);
            }
            @Override public Stream<Holder.Reference<StructureSet>> listElements() {
                return lookup.listElements().filter(visible);
            }
        };
    }
}
