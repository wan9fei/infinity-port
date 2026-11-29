package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.DimensionManager;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The key contract of M4a: a 1.16 biome id that 26.3 does not know becomes the <b>exact</b> 20w14 key
 * {@code _generated:<id>}, and the id can be read back from that key.
 *
 * <p>Nothing here boots Minecraft: the key rules, the plan and the id round trip are pure data, which
 * is what makes them cheap to pin down. {@code RandomBiomeRegistryTest} covers the parts that do need
 * a registry.
 */
class RandomBiomeKeyTest {

    private static final String PROPERTY = RandomBiomeRegistry.PROPERTY_ENABLED;

    @AfterEach
    void clearProperty() {
        System.clearProperty(PROPERTY);
    }

    @Test
    void generatedKeyUsesTheOriginalNamespaceAndDecimalPath() {
        ResourceKey<Biome> key = RandomBiomeRegistry.keyFor(1852123009);
        assertEquals("_generated:1852123009", key.identifier().toString());
        assertEquals(Registries.BIOME, key.registryKey());
        assertTrue(RandomBiomeRegistry.isGeneratedKey(key));
        assertEquals(1852123009, RandomBiomeRegistry.oldIdOf(key));
    }

    @Test
    void generatedKeyHandlesZeroAndLargeIds() {
        assertEquals("_generated:0", RandomBiomeRegistry.keyFor(0).identifier().toString());
        assertEquals(0, RandomBiomeRegistry.oldIdOf(RandomBiomeRegistry.keyFor(0)));
        int max = Integer.MAX_VALUE;
        assertEquals("_generated:" + max,
                RandomBiomeRegistry.keyFor(max).identifier().toString());
        assertEquals(max, RandomBiomeRegistry.oldIdOf(RandomBiomeRegistry.keyFor(max)));
    }

    @Test
    void foreignKeysAreNotGenerated() {
        ResourceKey<Biome> plains = ResourceKey.create(Registries.BIOME,
                Identifier.fromNamespaceAndPath("minecraft", "plains"));
        assertFalse(RandomBiomeRegistry.isGeneratedKey(plains));
        assertEquals(RandomBiomeRegistry.UNKNOWN_OLD_ID, RandomBiomeRegistry.oldIdOf(plains));
        assertEquals(RandomBiomeRegistry.UNKNOWN_OLD_ID,
                RandomBiomeRegistry.oldIdOf(null));
    }

    @Test
    void malformedGeneratedPathIsUnknownNotAnException() {
        Identifier broken = Identifier.fromNamespaceAndPath("_generated", "not_a_number");
        assertEquals(RandomBiomeRegistry.UNKNOWN_OLD_ID, RandomBiomeRegistry.parseOldId(broken));
    }

    @Test
    void planUsesGeneratedKeysForUnmappedIdsAndVanillaKeysForMappedOnes() {
        // The 176 vanilla ids are a vanishing minority of the 2^31 id range, so a real dimension
        // practically never draws one. Both rules are therefore pinned directly:
        assertEquals("minecraft:ocean", DimensionManager.planKeyFor(0).identifier().toString());
        assertEquals("minecraft:plains", DimensionManager.planKeyFor(1).identifier().toString());
        assertEquals(RandomBiomeRegistry.keyFor(176),
                DimensionManager.planKeyFor(176), "176 is the first unregistered 1.16 biome id");
        assertEquals(RandomBiomeRegistry.keyFor(0x7FFFFFFF),
                DimensionManager.planKeyFor(0x7FFFFFFF));

        // ... and the plan built from a real dimension uses that rule consistently.
        for (int dimensionId = 0; dimensionId < 400; dimensionId++) {
            DimensionSpec spec = DimensionSpec.from(dimensionId);
            DimensionManager.BiomePlan plan = DimensionManager.biomePlan(spec);
            assertEquals(plan.keys().size(), plan.oldIds().size(),
                    "keys/ids must stay index aligned for " + dimensionId);
            assertFalse(plan.keys().isEmpty(), "a plan is never empty for " + dimensionId);
            for (int i = 0; i < plan.keys().size(); i++) {
                int oldId = plan.oldIds().get(i);
                ResourceKey<Biome> key = plan.keys().get(i);
                if (BiomeMap.isMapped(oldId)) {
                    assertEquals(BiomeMap.keyFor(oldId), key.identifier().toString(),
                            "mapped id must keep its vanilla biome");
                } else {
                    assertEquals(RandomBiomeRegistry.keyFor(oldId), key,
                            "unmapped id must become _generated:<id>");
                }
            }
        }
    }

    @Test
    void planIsDeduplicatedByKey() {
        for (int dimensionId = 0; dimensionId < 200; dimensionId++) {
            DimensionManager.BiomePlan plan = DimensionManager.biomePlan(DimensionSpec.from(dimensionId));
            long distinct = plan.keys().stream().distinct().count();
            assertEquals(plan.keys().size(), distinct,
                    "duplicate biome key in plan of " + dimensionId + ": " + plan.keys());
        }
    }

    @Test
    void emptyBiomeListSynthesisesOneGeneratedIdFromTheBiomeSettingsSeed() {
        DimensionSpec empty = findSpecWithoutBiomes();
        DimensionManager.BiomePlan plan = DimensionManager.biomePlan(empty);
        assertEquals(1, plan.keys().size());
        int synthetic = empty.biomeSettingsSeed() & 0x7FFFFFFF;
        assertEquals(RandomBiomeRegistry.keyFor(synthetic), plan.keys().get(0));
        assertEquals(synthetic, plan.oldIds().get(0));
        assertTrue(plan.usesGenerated());
        assertEquals(List.of(synthetic), plan.generatedOldIds());
    }

    @Test
    void killSwitchFallsBackToTheVanillaMapping() {
        System.setProperty(PROPERTY, "false");
        assertFalse(RandomBiomeRegistry.generatedEnabled());
        for (int dimensionId = 0; dimensionId < 120; dimensionId++) {
            DimensionSpec spec = DimensionSpec.from(dimensionId);
            DimensionManager.BiomePlan plan = DimensionManager.biomePlan(spec);
            assertFalse(plan.usesGenerated(),
                    "kill switch must remove every _generated key (" + dimensionId + ")");
            for (int i = 0; i < plan.keys().size(); i++) {
                assertEquals(BiomeMap.keyFor(plan.oldIds().get(i)),
                        plan.keys().get(i).identifier().toString());
            }
        }
    }

    @Test
    void forcedVanillaPlanOnlyDowngradesTheGivenIds() {
        DimensionSpec spec = findSpecWithGeneratedBiomes();
        DimensionManager.BiomePlan normal = DimensionManager.biomePlan(spec);
        int firstGenerated = normal.generatedOldIds().get(0);
        DimensionManager.BiomePlan downgraded =
                DimensionManager.biomePlan(spec, java.util.Set.of(firstGenerated));
        assertFalse(downgraded.keys().contains(RandomBiomeRegistry.keyFor(firstGenerated)),
                "the forced id must not stay generated");
        assertTrue(downgraded.keys().contains(
                        ResourceKey.create(Registries.BIOME, Identifier.parse(BiomeMap.keyFor(firstGenerated)))),
                "the forced id must map to its vanilla biome instead");
        assertEquals(normal.oldIds(), downgraded.oldIds(),
                "downgrading changes the key of an id, never the id list");
    }

    @Test
    void generatedIdsAreUniqueInAPlan() {
        for (int dimensionId = 0; dimensionId < 200; dimensionId++) {
            List<Integer> generated = DimensionManager.biomePlan(DimensionSpec.from(dimensionId))
                    .generatedOldIds();
            assertEquals(generated.size(), generated.stream().distinct().count());
        }
    }

    // ---------------------------------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------------------------------

    private static DimensionSpec findSpecWithoutBiomes() {
        for (int id = 0; id < 2000; id++) {
            DimensionSpec spec = DimensionSpec.from(id);
            if (spec.biomeIds().isEmpty()) {
                return spec;
            }
        }
        throw new IllegalStateException("no dimension without biomes in 0..1999");
    }

    private static DimensionSpec findSpecWithGeneratedBiomes() {
        for (int id = 0; id < 400; id++) {
            DimensionSpec spec = DimensionSpec.from(id);
            if (!DimensionManager.biomePlan(spec).generatedOldIds().isEmpty()) {
                return spec;
            }
        }
        throw new IllegalStateException("no dimension with unmapped biome ids in 0..399");
    }

    @Test
    void planIsPureAndStable() {
        // Nothing in the plan may consume RNG (the id stream belongs to DimensionSpec only), so the
        // same spec must always produce the same keys — on both sides of the connection.
        DimensionSpec spec = DimensionSpec.from(4242);
        assertEquals(DimensionManager.biomePlan(spec), DimensionManager.biomePlan(spec));
        assertEquals(spec.biomeIds(), DimensionManager.biomePlan(spec).oldIds().stream()
                .filter(spec.biomeIds()::contains).toList());
    }
}
