package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import java.util.List;
import net.jhjack.infinity.registry.RegistryBridge;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * {@link RandomBiomeRegistry} against a <b>frozen</b> {@link MappedRegistry}, i.e. the situation the
 * server is actually in: 26.3 freezes every data-driven registry after the data pack load, and
 * {@code _generated} biomes are created much later.
 *
 * <p>That makes {@code RegistryBridge}'s unfreeze/register/re-freeze dance part of this contract, so
 * it is exercised here rather than only on a live server.
 */
class RandomBiomeRegistryTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    /** A small registry that looks like a loaded biome registry: a few entries, then frozen. */
    private static MappedRegistry<Biome> frozenBiomeRegistry(int existingEntries) {
        MappedRegistry<Biome> registry = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        for (int i = 0; i < existingEntries; i++) {
            ResourceKey<Biome> key = ResourceKey.create(Registries.BIOME,
                    Identifier.fromNamespaceAndPath("minecraft", "test_biome_" + i));
            registry.register(key, RandomBiomeFactory.create(i), RegistrationInfo.BUILT_IN);
        }
        registry.freeze();
        return registry;
    }

    @Test
    void registersIntoAnAlreadyFrozenRegistryAndBindsTheHolder() {
        MappedRegistry<Biome> registry = frozenBiomeRegistry(3);
        assertTrue(RegistryBridge.isFrozen(registry), "precondition: the registry starts frozen");
        RandomBiomeRegistry biomes = new RandomBiomeRegistry(registry);

        List<RandomBiomeRegistry.Registration> created = biomes.ensureAll(List.of(424242));
        assertEquals(1, created.size(), "the biome must be registered exactly once");
        assertEquals("_generated:424242", created.get(0).key().toString());
        assertEquals(424242, created.get(0).oldId());
        assertEquals(3, created.get(0).registryId(), "the id continues after the existing entries");

        Holder.Reference<Biome> holder = biomes.lookup(424242);
        assertNotNull(holder);
        assertTrue(holder.isBound(), "a frozen-registry holder must still get its value bound");
        assertEquals(created.get(0).registryId(), registry.getId(holder.value()));
        assertTrue(RegistryBridge.isFrozen(registry), "the registry must be frozen again afterwards");
        assertFalse(biomes.hasFailed(424242));
    }

    @Test
    void ensureIsIdempotentAndCached() {
        RandomBiomeRegistry biomes = new RandomBiomeRegistry(frozenBiomeRegistry(1));
        assertEquals(1, biomes.ensureAll(List.of(7)).size());
        assertEquals(0, biomes.ensureAll(List.of(7)).size(), "second call must not register again");
        assertNotNull(biomes.lookup(7));
        assertEquals(java.util.Set.of(7), biomes.registeredIds());
    }

    @Test
    void adoptsAnEntryThatIsAlreadyInTheRegistry() {
        MappedRegistry<Biome> registry = frozenBiomeRegistry(0);
        // Someone else (a data pack, or a manager from an earlier server instance) already made it.
        RandomBiomeRegistry first = new RandomBiomeRegistry(registry);
        assertEquals(1, first.ensureAll(List.of(999)).size());

        RandomBiomeRegistry second = new RandomBiomeRegistry(registry);
        assertEquals(0, second.ensureAll(List.of(999)).size(), "must adopt, not duplicate");
        assertEquals(first.lookup(999), second.lookup(999));
        assertEquals(1, registry.size());
    }

    @Test
    void idsFollowRegistrationOrderWhichIsWhatTheClientReproduces() {
        RandomBiomeRegistry biomes = new RandomBiomeRegistry(frozenBiomeRegistry(2));
        List<RandomBiomeRegistry.Registration> created = biomes.ensureAll(List.of(500, 501, 502));
        assertEquals(3, created.size());
        // Registration order is the plan's order and the ids are contiguous; the payload is sent in
        // this order, so the client's registration must produce the same ids.
        assertEquals(500, created.get(0).oldId());
        assertEquals(501, created.get(1).oldId());
        assertEquals(502, created.get(2).oldId());
        assertEquals(2, created.get(0).registryId());
        assertEquals(3, created.get(1).registryId());
        assertEquals(4, created.get(2).registryId());
    }

    @Test
    void biomeTagsSurviveTheUnfreezeRegisterRefreezeCycle() {
        // Registries.BIOME is full of tags (#minecraft:is_forest, …), and the M4a path unfreezes,
        // registers and re-freezes it. Losing a tag here would silently change mob spawning and
        // structure biome checks, so pin it down explicitly.
        MappedRegistry<Biome> registry = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        ResourceKey<Biome> forestKey = ResourceKey.create(Registries.BIOME,
                Identifier.fromNamespaceAndPath("minecraft", "test_forest"));
        Holder.Reference<Biome> forest = registry.register(forestKey, RandomBiomeFactory.create(4),
                RegistrationInfo.BUILT_IN);

        // Tags are bound while the registry is still writable, exactly like the data pack loader does,
        // and freeze() then publishes them (allTags = TagSet.fromMap(frozenTags)).
        TagKey<Biome> isForest = TagKey.create(Registries.BIOME,
                Identifier.fromNamespaceAndPath("minecraft", "is_forest"));
        registry.bindTags(java.util.Map.of(isForest, List.of(forest)));
        registry.freeze();
        assertTrue(registry.get(isForest).isPresent(), "precondition: the tag survived freeze()");
        assertEquals(1, registry.getTagOrEmpty(isForest).spliterator().getExactSizeIfKnown());

        RandomBiomeRegistry biomes = new RandomBiomeRegistry(registry);
        assertEquals(1, biomes.ensureAll(List.of(1234)).size());

        assertTrue(RegistryBridge.isFrozen(registry), "the registry is frozen again");
        assertTrue(registry.get(isForest).isPresent(), "the biome tag must survive");
        assertEquals(1, registry.getTagOrEmpty(isForest).spliterator().getExactSizeIfKnown(),
                "the tag must keep its members");
        assertSame(forest, registry.getTagOrEmpty(isForest).iterator().next());
        assertEquals(1, registry.size() - 1, "exactly one biome was added");
    }

    @Test
    void unknownIdHasNoHolder() {
        RandomBiomeRegistry biomes = new RandomBiomeRegistry(frozenBiomeRegistry(1));
        assertNull(biomes.lookup(12345));
        assertFalse(biomes.hasFailed(12345));
    }
}
