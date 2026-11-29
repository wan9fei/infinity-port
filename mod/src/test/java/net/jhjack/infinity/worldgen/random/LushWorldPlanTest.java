package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.RegistryBridge;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.jhjack.infinity.worldgen.RandomBiomeFactory;
import net.jhjack.infinity.worldgen.RandomFeatureFactory;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderSet;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M12's lush dimensions: the coin, the grass surface and the vanilla decoration merge.
 *
 * <p>Everything here is a pure function of the dimension id / biome id, so the test needs no server:
 * the vanilla bootstrap is enough for {@code Blocks}, the biome factory and the material rules.
 */
class LushWorldPlanTest {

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
    @DisplayName("the lush coin is stable and lands on the configured chance")
    void lushCoinMatchesTheConfiguredChance() {
        assertEquals(6, RandomWorldPlan.LUSH_SURFACE_IN, "SURFACE is one in six");
        assertEquals(4, RandomWorldPlan.LUSH_FLOATING_IN, "FLOATING is one in four");
        assertEquals(63, RandomWorldPlan.LUSH_SEA_LEVEL, "lush SURFACE keeps the overworld sea level");

        int surface = 0;
        int surfaceLush = 0;
        int floating = 0;
        int floatingLush = 0;
        int floatingLushIslands = 0;
        int caves = 0;
        int cavesLush = 0;
        List<Integer> lushIds = new ArrayList<>();
        for (int id = 1; id <= 3000; id++) {
            DimensionSpec spec = DimensionSpec.from(id);
            boolean lush = RandomWorldPlan.lush(spec);
            // Pure function of (type, seed): same answer on every call and every session.
            assertEquals(lush, RandomWorldPlan.lush(spec.generatorType(), spec.generatorSeed()),
                    "the coin must be stable for id " + id);
            assertEquals(lush, RandomWorldPlan.lush(DimensionSpec.from(id)),
                    "a rebuilt spec must toss the same coin for id " + id);
            switch (spec.generatorType()) {
                case DimensionSpec.GENERATOR_SURFACE -> {
                    surface++;
                    if (lush) {
                        surfaceLush++;
                    }
                }
                case DimensionSpec.GENERATOR_FLOATING -> {
                    floating++;
                    if (lush) {
                        floatingLush++;
                        if (RandomWorldPlan.skyIslands(spec)) {
                            floatingLushIslands++;
                        }
                    }
                }
                default -> {
                    caves++;
                    if (lush) {
                        cavesLush++;
                    }
                }
            }
            if (lush && lushIds.size() < 5) {
                lushIds.add(id);
            }
        }

        assertTrue(surface > 800, "3000 ids must contain a few hundred surface dimensions: " + surface);
        assertTrue(floating > 800, "3000 ids must contain a few hundred floating dimensions: "
                + floating);
        assertTrue(caves > 800, "3000 ids must contain a few hundred cave dimensions: " + caves);

        // The nether style has no grass: CAVES never tosses a winning coin.
        assertEquals(0, cavesLush, "CAVES dimensions must never be lush");

        double surfaceShare = surfaceLush / (double) surface;
        assertTrue(surfaceShare > 0.145 && surfaceShare < 0.19,
                "SURFACE lush share must be ~1/6, was " + surfaceShare
                        + " (" + surfaceLush + "/" + surface + "); e.g. ids=" + lushIds);
        double floatingShare = floatingLush / (double) floating;
        assertTrue(floatingShare > 0.22 && floatingShare < 0.28,
                "FLOATING lush share must be ~1/4, was " + floatingShare
                        + " (" + floatingLush + "/" + floating + "); e.g. ids=" + lushIds);

        // The lush salt is independent of the sky-islands salt: both floating styles can be lush.
        assertTrue(floatingLush > 0, "some floating dimensions must be lush");
        assertTrue(floatingLushIslands > 0,
                "a lush floating dimension must still be able to be sky islands");
        assertTrue(floatingLush - floatingLushIslands > 0,
                "a lush floating dimension must still be able to be the vanilla End");
        assertFalse(lushIds.isEmpty());
    }

    @Test
    @DisplayName("a lush generated biome is grass on top, dirt below, random ground underneath")
    void lushSurfacesAreGrassOverTheRandomGround() {
        List<Integer> ids = List.of(4242, 123456789);
        List<ResourceKey<Biome>> keys = List.of(ClimateBiomeSource.keyFor(4242),
                ClimateBiomeSource.keyFor(123456789));
        BlockState ground = Blocks.TERRACOTTA.defaultBlockState();

        List<RandomSurfaceRules.BiomeSurface> lush =
                RandomSurfaceRules.surfaces(keys, ids, ground, true);
        assertEquals(2, lush.size(), "only generated biomes get a surface branch");
        for (int i = 0; i < lush.size(); i++) {
            RandomSurfaceRules.BiomeSurface surface = lush.get(i);
            assertEquals(keys.get(i), surface.key());
            assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), surface.top());
            assertEquals(Blocks.DIRT.defaultBlockState(), surface.filler());
            assertEquals(Blocks.DIRT.defaultBlockState(), surface.underwater(),
                    "a lake/ocean bed must be dirt, not grass");
            assertEquals(RandomSurfaceRules.LUSH_TOP_NAME, surface.topName());
            assertEquals(RandomSurfaceRules.LUSH_FILLER_NAME, surface.fillerName());
            assertEquals(RandomSurfaceRules.LUSH_UNDERWATER_NAME, surface.underwaterName());
        }

        // The synthetic fallback biome (no old id) is a generated biome too: it gets grass as well.
        List<RandomSurfaceRules.BiomeSurface> fallback =
                RandomSurfaceRules.surfaces(keys, List.of(-1, -1), ground, true);
        for (RandomSurfaceRules.BiomeSurface surface : fallback) {
            assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), surface.top());
        }

        // The rule itself must build against the generated biomes, with the random ground as the
        // unconditional fallback (that is what keeps the subsurface random).
        Holder<MaterialRule> rule = RandomSurfaceRules.build(lush, emptyBiomeLookup(), ground);
        assertNotNull(rule);
        assertNotNull(rule.value(), "a direct holder must expose the rule value");
    }

    @Test
    @DisplayName("non-lush surfaces are exactly the old per-biome random draw")
    void nonLushSurfacesAreByteIdenticalToTheRandomDraw() {
        // 1.16 ids above the mapped range: every one of them becomes a _generated biome.
        List<Integer> ids = List.of(4242, 123456789, 777777);
        List<ResourceKey<Biome>> keys = new ArrayList<>();
        for (int id : ids) {
            keys.add(ClimateBiomeSource.keyFor(id));
        }
        BlockState ground = Blocks.STONE.defaultBlockState();
        List<RandomSurfaceRules.BiomeSurface> old =
                RandomSurfaceRules.surfaces(keys, ids, ground);
        List<RandomSurfaceRules.BiomeSurface> explicit =
                RandomSurfaceRules.surfaces(keys, ids, ground, false);
        assertEquals(old, explicit, "lush=false must be value-identical to the old overload");
        for (int i = 0; i < ids.size(); i++) {
            RandomBiomeFactory.BiomeSpec.Surface expected = RandomBiomeFactory.surface(ids.get(i));
            assertEquals(expected.topBlock(), old.get(i).topName());
            assertEquals(expected.fillerBlock(), old.get(i).fillerName());
            assertEquals(expected.underwaterBlock(), old.get(i).underwaterName());
            // M27.2: runtime surface rule uses the model-heavy fallback of the drawn material.
            assertEquals(RandomSurfaceRules.modelHeavySafe(BlockMapper.resolve(expected.topBlock())),
                    old.get(i).top());
        }

        // Two-arg factory settings must stay value-identical to the explicit null decoration.
        for (int oldId : new int[] {0, 4242}) {
            BiomeGenerationSettings legacy =
                    RandomFeatureFactory.settingsFor(oldId, BiomeGenerationSettings.EMPTY);
            BiomeGenerationSettings explicitNull =
                    RandomFeatureFactory.settingsFor(oldId, BiomeGenerationSettings.EMPTY, null);
            assertEquals(featureCount(legacy), featureCount(explicitNull),
                    "lush=null must not change the feature count of biome " + oldId);
            assertEquals(legacy.features().size(), explicitNull.features().size());
            for (int step = 0; step < legacy.features().size(); step++) {
                assertEquals(holderList(legacy.features().get(step)),
                        holderList(explicitNull.features().get(step)),
                        "lush=null changed step " + step + " of biome " + oldId);
            }
            assertEquals(RandomFeatureFactory.FEATURE_COUNT, featureCount(legacy),
                    "a non-lush generated biome still carries exactly the 32 random features");
        }
    }

    @Test
    @DisplayName("a lush generated biome gets the vanilla decoration before the 32 random features")
    void lushGeneratedBiomesMergeTheVanillaDecoration() {
        int oldId = 4242;
        // A stand-in for minecraft:plains: three features over two steps, no carvers. The factory
        // passes holders through untouched, so a vanilla registry holder and a direct one behave
        // identically here.
        PlacedFeature vanillaFeature0 = RandomFeatureFactory.plan(0).get(0).feature();
        PlacedFeature vanillaFeature1 = RandomFeatureFactory.plan(1).get(1).feature();
        PlacedFeature vanillaFeature2 = RandomFeatureFactory.plan(2).get(2).feature();
        Holder<PlacedFeature> holder0 = Holder.direct(vanillaFeature0);
        Holder<PlacedFeature> holder1 = Holder.direct(vanillaFeature1);
        Holder<PlacedFeature> holder2 = Holder.direct(vanillaFeature2);
        BiomeGenerationSettings vanillaDecoration = new BiomeGenerationSettings.PlainBuilder()
                .addFeature(GenerationStep.Decoration.RAW_GENERATION, holder0)
                .addFeature(GenerationStep.Decoration.UNDERGROUND_ORES, holder1)
                .addFeature(GenerationStep.Decoration.UNDERGROUND_ORES, holder2)
                .build();
        assertEquals(3, featureCount(vanillaDecoration));

        BiomeGenerationSettings nonLush =
                RandomFeatureFactory.settingsFor(oldId, BiomeGenerationSettings.EMPTY);
        BiomeGenerationSettings lush = RandomFeatureFactory.settingsFor(oldId,
                BiomeGenerationSettings.EMPTY, vanillaDecoration);

        assertEquals(RandomFeatureFactory.FEATURE_COUNT + 3, featureCount(lush),
                "lush must prepend the vanilla decoration in front of the 32 random features");
        assertEquals(featureCount(nonLush) + 3, featureCount(lush));

        // The vanilla features really are the ones that were passed in, in their own steps, and
        // they come first (the 32 random features of this id may share those steps).
        List<Holder<PlacedFeature>> rawStep = holderList(lush.features().get(
                GenerationStep.Decoration.RAW_GENERATION.ordinal()));
        assertEquals(holder0, rawStep.get(0), "vanilla RAW_GENERATION feature must come first");
        List<Holder<PlacedFeature>> oreStep = holderList(lush.features().get(
                GenerationStep.Decoration.UNDERGROUND_ORES.ordinal()));
        assertTrue(oreStep.size() >= 2);
        assertEquals(List.of(holder1, holder2), oreStep.subList(0, 2),
                "vanilla UNDERGROUND_ORES features must come first");

        // And the 32 random features still follow them (so they were not replaced).
        int randomSteps = 0;
        for (int step = 0; step < lush.features().size(); step++) {
            if (step == GenerationStep.Decoration.RAW_GENERATION.ordinal()
                    || step == GenerationStep.Decoration.UNDERGROUND_ORES.ordinal()) {
                continue;
            }
            randomSteps += lush.features().get(step).size();
        }
        assertTrue(randomSteps > 0, "the random features must survive the vanilla merge");
        for (RandomFeatureFactory.Prepared prepared : RandomFeatureFactory.plan(oldId)) {
            assertTrue(lush.hasFeature(prepared.feature()),
                    "random feature at step " + prepared.step() + " vanished from the lush merge");
        }
    }

    @Test
    @DisplayName("the generator forwards the lush decoration to generated biomes only")
    void generatorForwardsTheLushDecoration() {
        MappedRegistry<Biome> registry = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        ResourceKey<Biome> generatedKey =
                net.jhjack.infinity.worldgen.RandomBiomeRegistry.keyFor(4242);
        Holder.Reference<Biome> generated = RegistryBridge.register(registry, generatedKey,
                RandomBiomeFactory.create(4242));

        PlacedFeature vanillaFeature = RandomFeatureFactory.plan(3).get(0).feature();
        Holder<PlacedFeature> vanillaHolder = Holder.direct(vanillaFeature);
        BiomeGenerationSettings vanillaDecoration = new BiomeGenerationSettings.PlainBuilder()
                .addFeature(GenerationStep.Decoration.VEGETAL_DECORATION, vanillaHolder)
                .build();

        BiomeGenerationSettings merged =
                RandomNoiseChunkGenerator.settingsFor(generated, vanillaDecoration);
        assertEquals(RandomFeatureFactory.FEATURE_COUNT + 1, featureCount(merged));
        assertTrue(merged.hasFeature(vanillaFeature));

        // The plain overload keeps its old value (32 features, no vanilla decoration).
        assertEquals(RandomFeatureFactory.FEATURE_COUNT,
                featureCount(RandomNoiseChunkGenerator.settingsFor(generated)));

        // A vanilla-keyed biome ignores the lush decoration and keeps exactly its own settings.
        ResourceKey<Biome> vanillaKey = ResourceKey.create(Registries.BIOME,
                net.minecraft.resources.Identifier.fromNamespaceAndPath("minecraft",
                        "test_lush_plains"));
        Holder.Reference<Biome> vanilla = RegistryBridge.register(registry, vanillaKey,
                RandomBiomeFactory.create(1));
        assertSame(vanilla.value().getGenerationSettings(),
                RandomNoiseChunkGenerator.settingsFor(vanilla, vanillaDecoration));
    }

    @Test
    @DisplayName("a placed feature repeated across sources is dropped (26.3 FeatureSorter cycle guard)")
    void duplicateFeatureInstancesAreDropped() {
        // Stand-in for the real collision: minecraft:plains' built-in decoration and the modern
        // feature pick can both contain the same registry PlacedFeature instance (e.g.
        // amethyst_geode). 26.3's FeatureSorter links every consecutive pair of a biome's feature
        // list, so a repeated instance closes a cycle and aborts chunk generation with
        // "Feature order cycle found"; the duplicate must be dropped before the builder sees it.
        int oldId = 4242;
        PlacedFeature shared = RandomFeatureFactory.plan(11).get(0).feature();
        Holder<PlacedFeature> sharedHolder = Holder.direct(shared);
        PlacedFeature other = RandomFeatureFactory.plan(12).get(1).feature();

        BiomeGenerationSettings vanillaDecoration = new BiomeGenerationSettings.PlainBuilder()
                .addFeature(GenerationStep.Decoration.RAW_GENERATION, sharedHolder)
                .addFeature(GenerationStep.Decoration.UNDERGROUND_DECORATION,
                        Holder.direct(other))
                .addFeature(GenerationStep.Decoration.UNDERGROUND_DECORATION, sharedHolder)
                .build();

        BiomeGenerationSettings merged = RandomFeatureFactory.settingsFor(oldId,
                BiomeGenerationSettings.EMPTY, vanillaDecoration, List.of(sharedHolder));

        assertEquals(RandomFeatureFactory.FEATURE_COUNT + 2, featureCount(merged),
                "the shared instance may appear once; the other vanilla feature and the 32 random "
                        + "features must survive");
        assertEquals(1, occurrences(merged, shared), "the repeated instance must be dropped");
        assertEquals(1, occurrences(merged, other), "a unique vanilla feature must survive");
        for (RandomFeatureFactory.Prepared prepared : RandomFeatureFactory.plan(oldId)) {
            assertEquals(1, occurrences(merged, prepared.feature()),
                    "each random feature must stay exactly once");
        }
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    private static int featureCount(BiomeGenerationSettings settings) {
        return (int) settings.features().stream().mapToLong(HolderSet::size).sum();
    }

    /** How many times {@code feature} appears in the settings, compared by instance identity. */
    private static int occurrences(BiomeGenerationSettings settings, PlacedFeature feature) {
        int count = 0;
        for (HolderSet<PlacedFeature> step : settings.features()) {
            for (Holder<PlacedFeature> holder : step) {
                if (holder.value() == feature) {
                    count++;
                }
            }
        }
        return count;
    }

    private static List<Holder<PlacedFeature>> holderList(HolderSet<PlacedFeature> set) {
        List<Holder<PlacedFeature>> holders = new ArrayList<>(set.size());
        for (Holder<PlacedFeature> holder : set) {
            holders.add(holder);
        }
        return holders;
    }

    /** A {@code HolderGetter<Biome>} that resolves nothing — the rules skip their biome conditions. */
    private static HolderGetter<Biome> emptyBiomeLookup() {
        return new HolderGetter<>() {
            @Override
            public java.util.Optional<Holder.Reference<Biome>> get(ResourceKey<Biome> key) {
                return java.util.Optional.empty();
            }

            @Override
            public java.util.Optional<HolderSet.Named<Biome>> get(TagKey<Biome> tag) {
                return java.util.Optional.empty();
            }
        };
    }
}
