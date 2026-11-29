package net.jhjack.infinity.worldgen;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.registry.RegistryBridge;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;

/**
 * Server-side registry of the {@code _generated:<id>} biomes — 20w14's "generating biome registry",
 * rebuilt for 26.3.
 *
 * <h2>Original model</h2>
 * 20w14's {@code Registry.BIOME} is a {@code GeneratingRegistry}:
 *
 * <pre>
 * public T byId(int i) {
 *     T t = super.byId(i);
 *     if (t != null) return t;
 *     else if (i &lt; 0) return null;
 *     else { T t1 = this.generator.apply(i); this.a(i, new ResourceLocation("_generated", Integer.toString(i)), t1); return t1; }
 * }
 * </pre>
 *
 * <p>Asking for an unregistered, non-negative id silently materialises a brand new biome with the
 * key {@code _generated:<decimal id>}. That is why every dimension id — even one that "has no
 * biomes" — still shows a biome, and why two dimensions sharing a biome id share its whole look.
 *
 * <h2>26.3 constraints</h2>
 * 26.3 has no static biome registry: {@code Registries.BIOME} is a <b>data-driven</b> registry owned
 * by the server's {@code RegistryAccess}, frozen after datapack load. Registration therefore goes
 * through {@link RegistryBridge}, and the numeric id it assigns is an invariant that must hold on
 * the client too, because {@code ClientboundLevelChunkWithLightPacket} ships the chunk's biome
 * palette as raw registry ids ({@code PalettedContainer<Holder<Biome>>}). That is what
 * {@code BiomeAddPayload.expectedId} verifies on the client.
 *
 * <h2>Determinism and id order</h2>
 * The biome's <i>content</i> is a pure function of the id ({@link RandomBiomeFactory#create(int)}),
 * but its <i>numeric registry id</i> depends on registration order. Callers must therefore register
 * in the same order on both sides; the payload is sent in registration order, and joining players
 * get the whole registry through vanilla's login sync.
 *
 * <h2>Failure policy</h2>
 * A biome that does not build (codec error, frozen registry, …) is <b>remembered as failed</b> and
 * never retried; {@code DimensionManager} then falls back to {@code BiomeMap}'s vanilla key for that
 * id, so a broken biome costs a dimension its "randomness", never its playability.
 * {@code -Dinfinity.biomes.generated=false} disables generation entirely (same fallback).
 */
public final class RandomBiomeRegistry {

    /** Namespace of every generated biome key, exactly as in 20w14 ({@code _generated:<id>}). */
    public static final String NAMESPACE = "_generated";

    /** System property that turns the whole M4a generation off (fallback to {@code BiomeMap}). */
    public static final String PROPERTY_ENABLED = "infinity.biomes.generated";

    /** Returned by {@link #oldIdOf(ResourceKey)} / {@link #parseOldId(Identifier)} for foreign keys. */
    public static final int UNKNOWN_OLD_ID = Integer.MIN_VALUE;

    private final Registry<Biome> registry;

    /** {@code oldId -> holder}; insertion order == registration order (evidence + stable logging). */
    private final Map<Integer, Holder.Reference<Biome>> byOldId = new LinkedHashMap<>();

    /** Ids whose registration threw; never retried within this server instance. */
    private final Set<Integer> failed = new LinkedHashSet<>();

    public RandomBiomeRegistry(Registry<Biome> registry) {
        this.registry = registry;
    }

    /** The registry of the running server ({@code registryAccess().lookupOrThrow(Registries.BIOME)}). */
    public static RandomBiomeRegistry forServer(net.minecraft.server.MinecraftServer server) {
        return new RandomBiomeRegistry(server.registryAccess().lookupOrThrow(Registries.BIOME));
    }

    // ---------------------------------------------------------------------------------------
    // Key rules (static: the client and the tests use them without a registry)
    // ---------------------------------------------------------------------------------------

    /** {@code _generated:<decimal id>} — the 20w14 key format, digit for digit. */
    public static ResourceKey<Biome> keyFor(int oldId) {
        return ResourceKey.create(Registries.BIOME,
                Identifier.fromNamespaceAndPath(NAMESPACE, Integer.toString(oldId)));
    }

    /** True for {@code _generated:*} identifiers (namespace check only). */
    public static boolean isGenerated(Identifier identifier) {
        return identifier != null && NAMESPACE.equals(identifier.getNamespace());
    }

    /** True when the key lives in the {@code _generated} namespace. */
    public static boolean isGeneratedKey(ResourceKey<Biome> key) {
        return key != null && isGenerated(key.identifier());
    }

    /** The id encoded in a {@code _generated:<id>} key, or {@link #UNKNOWN_OLD_ID}. */
    public static int oldIdOf(ResourceKey<Biome> key) {
        return key == null ? UNKNOWN_OLD_ID : parseOldId(key.identifier());
    }

    /** The id encoded in a {@code _generated:<id>} identifier, or {@link #UNKNOWN_OLD_ID}. */
    public static int parseOldId(Identifier identifier) {
        if (!isGenerated(identifier)) {
            return UNKNOWN_OLD_ID;
        }
        try {
            return Integer.parseInt(identifier.getPath());
        } catch (NumberFormatException e) {
            InfinityMod.LOGGER.warn("[biome] malformed generated biome key {}", identifier);
            return UNKNOWN_OLD_ID;
        }
    }

    /** Whether M4a generation is enabled ({@code -Dinfinity.biomes.generated}, default on). */
    public static boolean generatedEnabled() {
        return !"false".equalsIgnoreCase(System.getProperty(PROPERTY_ENABLED, "true"));
    }

    // ---------------------------------------------------------------------------------------
    // Registration
    // ---------------------------------------------------------------------------------------

    /**
     * One newly registered biome, in the form the S2C broadcast needs.
     *
     * @param key        the {@code _generated:<id>} identifier
     * @param oldId      the 1.16 biome id (also the seed of the biome's random content)
     * @param registryId the numeric id the <b>server</b> assigned; the client must reproduce it
     */
    public record Registration(Identifier key, int oldId, int registryId) {}

    /** The holder for {@code oldId}, or {@code null} when it was never registered. */
    public Holder.Reference<Biome> lookup(int oldId) {
        return byOldId.get(oldId);
    }

    /** True when {@code oldId} failed to register (the caller must fall back to a vanilla biome). */
    public boolean hasFailed(int oldId) {
        return failed.contains(oldId);
    }

    /** Every id registered so far, in registration order (diagnostics). */
    public Set<Integer> registeredIds() {
        return Set.copyOf(byOldId.keySet());
    }

    /** Registers every id that is not known yet; returns only the entries created by this call. */
    public List<Registration> ensureAll(Collection<Integer> oldIds) {
        List<Registration> created = new ArrayList<>();
        for (int oldId : oldIds) {
            Registration registration = ensure(oldId);
            if (registration != null) {
                created.add(registration);
            }
        }
        return created;
    }

    /**
     * Registers {@code oldId} if needed.
     *
     * @return the registration when this call created it, {@code null} when it already existed or
     *         could not be created (see {@link #hasFailed(int)})
     */
    public Registration ensure(int oldId) {
        if (byOldId.containsKey(oldId) || failed.contains(oldId)) {
            return null;
        }
        ResourceKey<Biome> key = keyFor(oldId);
        if (registry.containsKey(key)) {
            // Someone else (a previous manager instance, a data pack, a reload) already put it there.
            Holder.Reference<Biome> existing = registry.getOrThrow(key);
            byOldId.put(oldId, existing);
            InfinityMod.LOGGER.info("[biome] {} already registered (registryId={})",
                    key.identifier(), registry.getId(existing.value()));
            return null;
        }
        int sizeBefore = registry.size();
        try {
            Biome biome = RandomBiomeFactory.create(oldId);
            Holder.Reference<Biome> holder = RegistryBridge.register(registry, key, biome);
            int registryId = registry.getId(holder.value());
            byOldId.put(oldId, holder);
            InfinityMod.LOGGER.info(
                    "[biome] registered {} -> registryId={} size {} -> {} frozen={} temp={} wet={} "
                            + "water=#{}",
                    key.identifier(), registryId, sizeBefore, registry.size(),
                    RegistryBridge.isFrozen(registry), biome.getBaseTemperature(),
                    biome.hasPrecipitation(), Integer.toHexString(biome.getWaterColor()));
            return new Registration(key.identifier(), oldId, registryId);
        } catch (Throwable t) {
            failed.add(oldId);
            InfinityMod.LOGGER.error("[biome] could not register {}; falling back to a vanilla biome "
                    + "for this id", key.identifier(), t);
            return null;
        }
    }
}
