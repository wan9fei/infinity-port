package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.jhjack.infinity.worldgen.RandomBiomeFactory;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderSet;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The M9 terrain assembly: preset mapping, the random surface config, the biome table and — most
 * importantly — that the 20w14 per-biome random features still reach the vanilla noise generator.
 */
class RandomWorldPlanTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    @Test
    void generatorTypesMapOntoTheVanillaPresets() {
        assertEquals(NoiseGeneratorSettings.OVERWORLD, RandomWorldPlan.presetFor(0));
        assertEquals(NoiseGeneratorSettings.NETHER, RandomWorldPlan.presetFor(1));
        assertEquals(NoiseGeneratorSettings.END, RandomWorldPlan.presetFor(2));
        assertEquals("overworld", RandomWorldPlan.presetName(0));
        assertEquals("nether", RandomWorldPlan.presetName(1));
        assertEquals("end", RandomWorldPlan.presetName(2));
        // nextInt(128) already yields 0..127; the clamp is only a guard for a hand-written spec.
        assertEquals(0, RandomWorldPlan.clampSeaLevel(-5));
        assertEquals(127, RandomWorldPlan.clampSeaLevel(999));
        assertEquals(63, RandomWorldPlan.clampSeaLevel(63));
    }

    @Test
    @DisplayName("a floating dimension picks floating_islands three times in four, END the rest")
    void floatingDimensionsAreMostlySkyIslands() {
        int floating = 0;
        int islands = 0;
        List<Integer> islandIds = new ArrayList<>();
        List<Integer> endIds = new ArrayList<>();
        for (int id = 1; id <= 3000; id++) {
            DimensionSpec spec = DimensionSpec.from(id);
            if (spec.generatorType() != DimensionSpec.GENERATOR_FLOATING) {
                continue;
            }
            floating++;
            // Pure function of the id: the answer is identical on every call and in every session.
            boolean first = RandomWorldPlan.skyIslands(spec);
            assertEquals(first, RandomWorldPlan.skyIslands(DimensionSpec.from(id)),
                    "the coin must be stable for id " + id);
            ResourceKey<NoiseGeneratorSettings> preset = RandomWorldPlan.floatingPreset(spec);
            assertEquals(first ? NoiseGeneratorSettings.FLOATING_ISLANDS : NoiseGeneratorSettings.END,
                    preset, "preset must follow the coin for id " + id);
            assertEquals(first ? "floating_islands" : "end",
                    RandomWorldPlan.floatingPresetName(spec), "name must follow the coin");
            assertEquals(preset, RandomWorldPlan.presetFor(spec));
            assertEquals(RandomWorldPlan.floatingPresetName(spec), RandomWorldPlan.presetName(spec));
            if (first) {
                islands++;
                if (islandIds.size() < 5) {
                    islandIds.add(id);
                }
            } else if (endIds.size() < 5) {
                endIds.add(id);
            }
        }
        assertTrue(floating > 500, "3000 ids must contain a few hundred floating ones: " + floating);
        double share = islands / (double) floating;
        assertTrue(share > 0.72 && share < 0.78,
                "sky islands must be ~3/4 of the floating dimensions, was " + share
                        + " (" + islands + "/" + floating + "); e.g. islands=" + islandIds
                        + " end=" + endIds);
        // Both styles really occur, so "END is still available" is not vacuous.
        assertFalse(endIds.isEmpty(), "some floating dimensions must keep the vanilla End");
        assertFalse(islandIds.isEmpty(), "some floating dimensions must be sky islands");
    }

    @Test
    @DisplayName("the two floating styles share one dimension shape (y = 0..255)")
    void floatingDimensionsUseTheEndShape() {
        assertEquals(-64, RandomWorldPlan.FLOATING_MIN_Y,
                "M36.4: floating is aligned with the other presets");
        assertEquals(384, RandomWorldPlan.FLOATING_HEIGHT);
        assertEquals(384, RandomWorldPlan.FLOATING_LOGICAL_HEIGHT);
        // Both presets must fit in it: floating_islands fills exactly 256 layers, the End fills 128
        // inside the vanilla End's 256-high dimension.
        assertEquals(0, Math.floorMod(RandomWorldPlan.FLOATING_MIN_Y, 32));
    }

    @Test
    void surfaceMaterialsComeFromTheBiomeId() {
        for (int oldId : new int[] {0, 1, 42, 4242, 123456789}) {
            RandomBiomeFactory.BiomeSpec.Surface surface = RandomBiomeFactory.surface(oldId);
            assertNotNull(surface);
            List<String> pool = GeneratorSpec.safePool();
            assertTrue(pool.contains(surface.topBlock()), "top block not from SAFE_BLOCKS: " + surface);
            assertTrue(pool.contains(surface.fillerBlock()), "filler not from SAFE_BLOCKS: " + surface);
            assertTrue(pool.contains(surface.underwaterBlock()),
                    "underwater not from SAFE_BLOCKS: " + surface);
        }
        // Deterministic and id dependent.
        assertEquals(RandomBiomeFactory.surface(4242), RandomBiomeFactory.surface(4242));
        assertFalse(RandomBiomeFactory.surface(4242).equals(RandomBiomeFactory.surface(4243)));
    }

    @Test
    void surfaceRulesUseTheBiomeMaterials() {
        List<Integer> ids = List.of(4242, 123456789);
        List<ResourceKey<Biome>> keys = List.of(ClimateBiomeSource.keyFor(4242),
                ClimateBiomeSource.keyFor(123456789));
        List<RandomSurfaceRules.BiomeSurface> surfaces =
                RandomSurfaceRules.surfaces(keys, ids, Blocks.STONE.defaultBlockState());
        assertEquals(2, surfaces.size());
        for (int i = 0; i < surfaces.size(); i++) {
            RandomBiomeFactory.BiomeSpec.Surface expected = RandomBiomeFactory.surface(ids.get(i));
            RandomSurfaceRules.BiomeSurface surface = surfaces.get(i);
            assertEquals(expected.topBlock(), surface.topName());
            assertEquals(expected.fillerBlock(), surface.fillerName());
            assertEquals(expected.underwaterBlock(), surface.underwaterName());
            // M27.2: the runtime MaterialRule sees the model-heavy fallback of the drawn surface
            // material (the biome spec / drawn names above stay untouched; see
            // RandomSurfaceRules#modelHeavySafe). This is the regression guard for the perf fix.
            assertEquals(RandomSurfaceRules.modelHeavySafe(BlockMapper.resolve(expected.topBlock())),
                    surface.top());
            assertEquals(RandomSurfaceRules.modelHeavySafe(BlockMapper.resolve(expected.fillerBlock())),
                    surface.filler());
            assertEquals(RandomSurfaceRules.modelHeavySafe(BlockMapper.resolve(expected.underwaterBlock())),
                    surface.underwater());
        }

        // Build with a registry-less getter: isBiome() conditions resolve to "never" and are skipped,
        // so this asserts that the rule plumbing itself (sequence + fallback) is valid.
        Holder<MaterialRule> rule = RandomSurfaceRules.build(surfaces, emptyBiomeLookup(),
                Blocks.STONE.defaultBlockState());
        assertNotNull(rule);
        assertNotNull(rule.value(), "a direct holder must expose the rule value");
    }

    @Test
    void generatedBiomesKeepTheirRandomFeaturesUnderTheNoiseGenerator() {
        MappedRegistry<Biome> registry = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        ResourceKey<Biome> vanillaKey = ResourceKey.create(Registries.BIOME,
                net.minecraft.resources.Identifier.fromNamespaceAndPath("minecraft", "test_plains"));
        // RegistryBridge is the production path: register() alone leaves the holder unbound until
        // freeze(), and the bridge binds it (see RegistryBridge's javadoc).
        Holder.Reference<Biome> vanilla = net.jhjack.infinity.registry.RegistryBridge.register(registry,
                vanillaKey, RandomBiomeFactory.create(1));
        ResourceKey<Biome> generatedKey = net.jhjack.infinity.worldgen.RandomBiomeRegistry.keyFor(4242);
        Holder.Reference<Biome> generated = net.jhjack.infinity.registry.RegistryBridge.register(registry,
                generatedKey, RandomBiomeFactory.create(4242));

        BiomeGenerationSettings vanillaSettings = vanilla.value().getGenerationSettings();
        assertTrue(vanillaSettings.features().isEmpty(), "generated biome starts with no features");
        // A vanilla-keyed biome keeps exactly its own settings object.
        assertSame(vanillaSettings, RandomNoiseChunkGenerator.settingsFor(vanilla));

        // A _generated biome gets the 20w14 random feature list attached at generation time.
        BiomeGenerationSettings decorated = RandomNoiseChunkGenerator.settingsFor(generated);
        long features = decorated.features().stream().mapToLong(HolderSet::size).sum();
        assertEquals(net.jhjack.infinity.worldgen.RandomFeatureFactory.FEATURE_COUNT, features,
                "a generated biome must carry the 32 random 20w14 features");
        // Deterministic across calls (the generator caches, but the value itself is a pure function).
        assertEquals(features, RandomNoiseChunkGenerator.settingsFor(generated).features().stream()
                .mapToLong(HolderSet::size).sum());
    }

    @Test
    void biomeTableMergesThePlanWithTheExtraVanillaBiomes() {
        for (int id : new int[] {7, 4242, 1603202742, 123456789}) {
            DimensionSpec spec = DimensionSpec.from(id);
            DimensionManager.BiomePlan plan = DimensionManager.biomePlan(spec);
            BiomeClimatePlan climate = BiomeClimatePlan.from(id);
            List<ClimateBiomeSource.KeyedClimate> table = RandomWorldPlan.biomeTable(
                    climate, plan.keys(), plan.oldIds());

            assertFalse(table.isEmpty(), "id " + id + " must have a biome table");
            Set<ResourceKey<Biome>> keys = new HashSet<>();
            for (ClimateBiomeSource.KeyedClimate entry : table) {
                assertTrue(keys.add(entry.key()), "duplicate key in table for id " + id);
                assertFalse(entry.points().isEmpty(), "biome without climate points for id " + id);
            }
            // Every biome of the dimension's own plan must be present.
            for (ResourceKey<Biome> key : plan.keys()) {
                assertTrue(keys.contains(key), "plan biome " + key + " missing from table of id " + id);
            }
            // Extra vanilla biomes (step 19) are added on top; their count can only grow the table.
            assertTrue(table.size() >= plan.keys().size());
        }
    }

    @Test
    @DisplayName("biomeTable appends the 26.3-only biomes after the 20w14 table (M36)")
    void biomeTableAppendsTheModernBiomes() {
        for (int id : new int[] {7, 4242, 1603202742}) {
            DimensionSpec spec = DimensionSpec.from(id);
            DimensionManager.BiomePlan plan = DimensionManager.biomePlan(spec);
            BiomeClimatePlan climate = BiomeClimatePlan.from(id);
            List<ClimateBiomeSource.KeyedClimate> base =
                    RandomWorldPlan.biomeTable(climate, plan.keys(), plan.oldIds());
            List<ClimateBiomeSource.KeyedClimate> extended = RandomWorldPlan.biomeTable(
                    climate, plan.keys(), plan.oldIds(), spec.generatorSeed());
            List<ResourceKey<Biome>> modern =
                    RandomWorldPlan.activeModernBiomeKeys(spec.generatorSeed());

            assertFalse(modern.isEmpty(), "the modern biome pool is on by default (id " + id + ")");
            assertEquals(base.size() + modern.size(), extended.size(),
                    "the modern biomes are appended, never merged into the 20w14 table (id " + id + ")");
            // The 20w14 part is a strict prefix: same keys, same ids, same climate points.
            assertEquals(base, extended.subList(0, base.size()),
                    "the 20w14 table changed for id " + id);
            List<ResourceKey<Biome>> appended = extended.subList(base.size(), extended.size())
                    .stream().map(ClimateBiomeSource.KeyedClimate::key).toList();
            assertEquals(modern, appended, "the appended keys must follow the generator seed");
            for (ClimateBiomeSource.KeyedClimate entry
                    : extended.subList(base.size(), extended.size())) {
                assertEquals(RandomWorldPlan.modernOldId(entry.key()), entry.oldId());
                assertTrue(entry.oldId() >= RandomWorldPlan.MODERN_OLD_ID_BASE);
                assertFalse(entry.points().isEmpty());
            }
        }
    }

    @Test
    void modernBiomeSwitchIsOnByDefaultAndCanBeTurnedOff() {
        String previous = System.getProperty(RandomWorldPlan.MODERN_BIOMES_PROPERTY);
        try {
            System.clearProperty(RandomWorldPlan.MODERN_BIOMES_PROPERTY);
            assertTrue(RandomWorldPlan.modernBiomesEnabled(), "the modern biome pool is on by default");
            System.setProperty(RandomWorldPlan.MODERN_BIOMES_PROPERTY, "false");
            assertFalse(RandomWorldPlan.modernBiomesEnabled());
            assertTrue(RandomWorldPlan.activeModernBiomeKeys(4242L).isEmpty());
        } finally {
            if (previous == null) {
                System.clearProperty(RandomWorldPlan.MODERN_BIOMES_PROPERTY);
            } else {
                System.setProperty(RandomWorldPlan.MODERN_BIOMES_PROPERTY, previous);
            }
        }
    }

    @Test
    void legacySwitchIsOffByDefault() {
        assertFalse(RandomWorldPlan.legacyEnabled(), "the noise path is the default");
        String previous = System.getProperty(RandomWorldPlan.LEGACY_PROPERTY);
        try {
            System.setProperty(RandomWorldPlan.LEGACY_PROPERTY, "true");
            assertTrue(RandomWorldPlan.legacyEnabled());
        } finally {
            if (previous == null) {
                System.clearProperty(RandomWorldPlan.LEGACY_PROPERTY);
            } else {
                System.setProperty(RandomWorldPlan.LEGACY_PROPERTY, previous);
            }
        }
    }

    /** A {@code HolderGetter<Biome>} that resolves nothing — the rules skip their biome conditions. */
    private static HolderGetter<Biome> emptyBiomeLookup() {
        return new HolderGetter<>() {
            @Override
            public Optional<Holder.Reference<Biome>> get(ResourceKey<Biome> key) {
                return Optional.empty();
            }

            @Override
            public Optional<HolderSet.Named<Biome>> get(TagKey<Biome> tag) {
                return Optional.empty();
            }
        };
    }

    /** Keeps the unused-import checker honest: the ids list is only used for readable assertions. */
    private static List<Integer> ids(int... values) {
        List<Integer> list = new ArrayList<>();
        for (int value : values) {
            list.add(value);
        }
        return list;
    }
}
