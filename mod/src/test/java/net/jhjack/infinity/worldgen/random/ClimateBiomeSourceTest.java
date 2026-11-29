package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.jhjack.infinity.registry.RegistryBridge;
import net.jhjack.infinity.worldgen.RandomBiomeFactory;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Pins 20w14's multi-noise biome selection: the fitness rule, determinism and the fact that a
 * dimension's table really produces <b>more than one</b> biome.
 *
 * <p>The selection is exercised with direct biome holders (no registry), which is the same path the
 * codec takes: {@code forResolvedTable} fills the resolved snapshot that {@code getNoiseBiome} uses, so
 * everything below the binding step is covered.
 */
class ClimateBiomeSourceTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    private static Holder<Biome> biome(int id) {
        return Holder.direct(net.jhjack.infinity.worldgen.RandomBiomeFactory.create(id));
    }

    private static List<BiomeClimatePlan.ClimatePoint> point(float t, float h, float a, float w, float weight) {
        return List.of(new BiomeClimatePlan.ClimatePoint(t, h, a, w, weight));
    }

    @Test
    void fitnessMatchesTheOriginalFormula() {
        // Biome.ClimateParameters#fitness(point, sample): squared axis deltas minus the squared weight
        // delta. The negative weight term is the original's own quirk: a *low* weight point scores
        // better than a full-weight point at the same distance, and that is what 20w14 did.
        BiomeClimatePlan.ClimatePoint origin = new BiomeClimatePlan.ClimatePoint(0.0F, 0.0F, 0.0F, 0.0F, 1.0F);
        BiomeClimatePlan.ClimatePoint far = new BiomeClimatePlan.ClimatePoint(1.0F, 1.0F, 1.0F, 1.0F, 0.5F);
        BiomeClimatePlan.ClimatePoint sample = new BiomeClimatePlan.ClimatePoint(1.0F, 1.0F, 1.0F, 1.0F, 1.0F);
        assertEquals(4.0F, origin.fitness(sample), 1.0E-6F);
        assertEquals(4.0F - 0.25F, far.fitness(origin), 1.0E-6F);
        // Same axes but a different weight: only the negative weight term remains.
        assertEquals(-0.25F, far.fitness(sample), 1.0E-6F);
        // An exact match of value and weight scores 0.
        assertEquals(0.0F, origin.fitness(origin), 1.0E-6F);
    }

    @Test
    void selectPicksTheClosestClimatePoint() {
        List<Holder<Biome>> holders = List.of(biome(101), biome(202), biome(303));
        List<List<BiomeClimatePlan.ClimatePoint>> points = List.of(
                point(1.0F, 1.0F, 1.0F, 1.0F, 0.5F),
                point(-1.0F, -1.0F, -1.0F, -1.0F, 0.5F),
                point(0.0F, 0.0F, 0.0F, 0.0F, 1.0F));
        ClimateBiomeSource source = ClimateBiomeSource.forResolvedTable(holders, points, 4242L);
        assertEquals(3, source.pointCount());
        assertEquals(2, source.select(0.0F, 0.0F, 0.0F, 0.0F));
        assertEquals(1, source.select(-0.9F, -0.9F, -0.9F, -0.9F));
        assertEquals(0, source.select(0.9F, 0.9F, 0.9F, 0.9F));
    }

    @Test
    void selectionIsDeterministicAndCoversSeveralBiomes() {
        List<Holder<Biome>> holders = List.of(biome(11), biome(22), biome(33), biome(44));
        List<List<BiomeClimatePlan.ClimatePoint>> points = List.of(
                point(0.5F, 0.5F, 0.5F, 0.5F, 0.8F),
                point(-0.5F, -0.5F, -0.5F, -0.5F, 0.7F),
                point(0.9F, -0.9F, 0.0F, 0.2F, 0.6F),
                point(-0.2F, 0.8F, 0.4F, -0.6F, 0.9F));
        ClimateBiomeSource first = ClimateBiomeSource.forResolvedTable(holders, points, 777L);
        ClimateBiomeSource second = ClimateBiomeSource.forResolvedTable(holders, points, 777L);

        Set<Integer> seen = new HashSet<>();
        for (int x = -256; x <= 256; x += 8) {
            for (int z = -256; z <= 256; z += 8) {
                int index = first.biomeIndexAt(x, z);
                assertEquals(index, second.biomeIndexAt(x, z), "same seed must select the same biome");
                assertTrue(index >= 0 && index < holders.size(), "index out of range: " + index);
                seen.add(index);
            }
        }
        assertTrue(seen.size() >= 2, "a 20w14 climate table must produce several biomes, saw " + seen);

        // A different seed is a different climate field: at least one column must disagree.
        ClimateBiomeSource other = ClimateBiomeSource.forResolvedTable(holders, points, 778L);
        int differences = 0;
        for (int x = -64; x <= 64; x += 8) {
            for (int z = -64; z <= 64; z += 8) {
                if (first.biomeIndexAt(x, z) != other.biomeIndexAt(x, z)) {
                    differences++;
                }
            }
        }
        assertTrue(differences > 0, "a different biomeSettingsSeed must change the biome field");
    }

    @Test
    void resolverUsesTheSameSelectionAsTheIndex() {
        List<Holder<Biome>> holders = List.of(biome(5), biome(6));
        List<List<BiomeClimatePlan.ClimatePoint>> points = List.of(
                point(0.0F, 0.0F, 0.0F, 0.0F, 1.0F),
                point(1.0F, 1.0F, 1.0F, 1.0F, 0.5F));
        ClimateBiomeSource source = ClimateBiomeSource.forResolvedTable(holders, points, 3L);
        var resolver = source.createResolver(null); // the sampler is deliberately unused
        for (int x = -8; x <= 8; x += 4) {
            for (int z = -8; z <= 8; z += 4) {
                Holder<Biome> byResolver = resolver.getNoiseBiome(x, 0, z);
                assertSame(holders.get(source.biomeIndexAt(x, z)), byResolver);
                // y must not matter: 20w14's climate is two-dimensional.
                assertSame(resolver.getNoiseBiome(x, 7, z), resolver.getNoiseBiome(x, -7, z));
            }
        }
    }

    @Test
    void biomeKeysFollowTheVanillaAndGeneratedRule() {
        // Mapped ids keep their vanilla biome, everything else becomes _generated:<id>.
        assertEquals("minecraft:ocean", ClimateBiomeSource.keyFor(0).identifier().toString());
        assertEquals("minecraft:plains", ClimateBiomeSource.keyFor(1).identifier().toString());
        ResourceKeyAssert.assertGenerated(ClimateBiomeSource.keyFor(4242), 4242);
        assertNotEquals(ClimateBiomeSource.keyFor(4242), ClimateBiomeSource.keyFor(4243));
        // It must agree with what the dimension manager registers, otherwise the climate source would
        // resolve to the plains fallback instead of the dimension's own biome.
        for (int id : new int[] {0, 1, 7, 80, 175, 4242, 123456789, -1}) {
            assertEquals(net.jhjack.infinity.world.DimensionManager.planKeyFor(id),
                    ClimateBiomeSource.keyFor(id), "mapping disagreement for id " + id);
        }
    }

    @Test
    void remoteIdsResolveToDistinctGeneratedKeys() {
        List<Integer> ids = new ArrayList<>();
        Random random = new Random(99L);
        for (int i = 0; i < 32; i++) {
            ids.add(Math.abs(random.nextInt()));
        }
        Set<net.minecraft.resources.ResourceKey<Biome>> keys = new HashSet<>();
        for (int id : ids) {
            if (net.jhjack.infinity.worldgen.BiomeMap.isMapped(id)) {
                continue;
            }
            keys.add(ClimateBiomeSource.keyFor(id));
            assertEquals(RandomBiomeRegistry.keyFor(id), ClimateBiomeSource.keyFor(id));
        }
        assertTrue(keys.size() > 20, "generated keys must be per-id distinct");
    }

    @Test
    /**
     * M36: the climate source can hold a modern biome under its reserved id without going through
     * {@link ClimateBiomeSource#keyFor(int)} (which would produce {@code _generated:100000}).
     */
    void modernReservedIdsKeepTheirVanillaBiomeKey() {
        MappedRegistry<Biome> registry = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        ResourceKey<Biome> cherry = ResourceKey.create(Registries.BIOME,
                Identifier.fromNamespaceAndPath("minecraft", "cherry_grove"));
        Holder.Reference<Biome> holder = RegistryBridge.register(registry, cherry,
                RandomBiomeFactory.create(1));
        int reserved = RandomWorldPlan.MODERN_OLD_ID_BASE;
        ClimateBiomeSource source = new ClimateBiomeSource(List.of(
                new ClimateBiomeSource.KeyedClimate(cherry, reserved,
                        point(0.0F, 0.0F, 0.0F, 0.0F, 1.0F))), 11L).bind(registry);

        assertEquals(List.of(cherry), source.biomeKeys());
        assertEquals(1, source.holders().size());
        assertEquals(reserved, source.oldIdOf(holder));
        assertFalse(RandomBiomeRegistry.isGeneratedKey(cherry),
                "a modern biome must stay a vanilla key, never _generated");
        // The id -> key rule really would have produced a generated key for the reserved id; that is
        // exactly why RandomWorldPlan#biomeTable builds the modern entries from their vanilla keys.
        assertTrue(RandomBiomeRegistry.isGeneratedKey(ClimateBiomeSource.keyFor(reserved)));
    }

    /** Small assertion helper so the generated-key check reads as one line. */
    private static final class ResourceKeyAssert {
        static void assertGenerated(net.minecraft.resources.ResourceKey<Biome> key, int oldId) {
            assertTrue(RandomBiomeRegistry.isGeneratedKey(key), "not a generated key: " + key);
            assertEquals(oldId, RandomBiomeRegistry.oldIdOf(key));
        }
    }
}
