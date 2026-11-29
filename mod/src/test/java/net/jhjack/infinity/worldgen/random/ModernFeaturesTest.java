package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.RegistryBridge;
import net.jhjack.infinity.worldgen.RandomBiomeFactory;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.jhjack.infinity.worldgen.RandomFeatureFactory;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The 26.3 "modern" feature layer of a random dimension: the 2–4 draw, the registry resolution and
 * the merge into {@link RandomFeatureFactory#settingsFor(int, BiomeGenerationSettings,
 * BiomeGenerationSettings, List)}.
 *
 * <p>Everything here is a pure function of the seed / biome id plus a local
 * {@code MappedRegistry<PlacedFeature>} as a stand-in for the server's data-pack registry, so no
 * running server is needed — only the vanilla bootstrap for {@code Blocks} and the feature palette.
 */
class ModernFeaturesTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    // ---------------------------------------------------------------------------------------
    // The curated table and the steps it declares
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the curated list is exactly the reviewed twenty-three 26.3 placed features")
    void curatedListIsTheReviewedOne() {
        assertEquals(List.of(
                "rooted_sulfur_spring",
                "sulfur_pool",
                "amethyst_geode",
                "large_dripstone",
                "dripstone_cluster",
                "pointed_dripstone",
                "sulfur_spike_cluster",
                "sculk_vein",
                "pale_moss_patch",
                "lush_caves_vegetation",
                "crimson_forest_vegetation",
                "warped_forest_vegetation",
                "basalt_pillar",
                "large_basalt_columns",
                // M65: high-version content (docs/research/65-modern-world.md)
                "cave_vines",
                "spore_blossom",
                "glow_lichen",
                "rooted_azalea_tree",
                "trees_cherry",
                "trees_mangrove",
                "pale_garden_vegetation",
                "flower_pale_garden",
                "ore_copper"), ModernFeatures.IDS);
        // The ids are bare because that is how the dimension logs them; both forms resolve.
        for (String id : ModernFeatures.IDS) {
            assertTrue(ModernFeatures.isCurated(id), id);
            assertTrue(ModernFeatures.isCurated("minecraft:" + id), "namespaced form of " + id);
            assertFalse(id.contains(":"), "curated ids stay bare: " + id);
        }
        assertFalse(ModernFeatures.isCurated("sulfur_spring"),
                "sulfur_spring has no placed_feature in 26.3; it is only reachable through"
                        + " rooted_sulfur_spring");
        // Rejected on purpose: too heavy / redundant / needing a substrate the port cannot paint.
        assertFalse(ModernFeatures.isCurated("sculk_patch_deep_dark"), "rejected as too heavy");
        assertFalse(ModernFeatures.isCurated("sulfur_spike"), "rejected as redundant with the cluster");
        assertFalse(ModernFeatures.isCurated("lush_caves_ceiling_vegetation"),
                "rejected as redundant with lush_caves_vegetation");
        assertFalse(ModernFeatures.isCurated("pale_garden_flowers"),
                "rejected: 96 placements/chunk for the same closed eyeblossom as flower_pale_garden");
        assertFalse(ModernFeatures.isCurated("flower_cherry"),
                "not curated: pink petals need a dirt surface, trees_cherry already covers cherry");
        assertFalse(ModernFeatures.isCurated("ore_copper_large"),
                "rejected: same copper theme as ore_copper at twice the placement cost");
        assertFalse(ModernFeatures.isCurated("patch_bush"),
                "rejected: bush needs a dirt surface and adds nothing to the modern themes");
    }

    @Test
    @DisplayName("each modern feature is attached at the step vanilla 26.3 uses for it")
    void curatedStepsMatchVanilla() {
        Map<String, GenerationStep.Decoration> expected = new LinkedHashMap<>();
        expected.put("rooted_sulfur_spring", GenerationStep.Decoration.LAKES);
        expected.put("sulfur_pool", GenerationStep.Decoration.LAKES);
        expected.put("amethyst_geode", GenerationStep.Decoration.LOCAL_MODIFICATIONS);
        expected.put("large_dripstone", GenerationStep.Decoration.LOCAL_MODIFICATIONS);
        expected.put("dripstone_cluster", GenerationStep.Decoration.UNDERGROUND_DECORATION);
        expected.put("pointed_dripstone", GenerationStep.Decoration.UNDERGROUND_DECORATION);
        expected.put("sulfur_spike_cluster", GenerationStep.Decoration.UNDERGROUND_DECORATION);
        expected.put("sculk_vein", GenerationStep.Decoration.UNDERGROUND_DECORATION);
        expected.put("pale_moss_patch", GenerationStep.Decoration.VEGETAL_DECORATION);
        expected.put("lush_caves_vegetation", GenerationStep.Decoration.VEGETAL_DECORATION);
        expected.put("crimson_forest_vegetation", GenerationStep.Decoration.VEGETAL_DECORATION);
        expected.put("warped_forest_vegetation", GenerationStep.Decoration.VEGETAL_DECORATION);
        // Vanilla steps read from data/minecraft/worldgen/biome/soul_sand_valley.json and
        // basalt_deltas.json: LOCAL_MODIFICATIONS and SURFACE_STRUCTURES respectively.
        expected.put("basalt_pillar", GenerationStep.Decoration.LOCAL_MODIFICATIONS);
        expected.put("large_basalt_columns", GenerationStep.Decoration.SURFACE_STRUCTURES);
        // M65: steps read from cherry_grove / mangrove_swamp / pale_garden / lush_caves /
        // deep_dark / every overworld biome (ore_copper is UNDERGROUND_ORES there).
        expected.put("cave_vines", GenerationStep.Decoration.VEGETAL_DECORATION);
        expected.put("spore_blossom", GenerationStep.Decoration.VEGETAL_DECORATION);
        expected.put("glow_lichen", GenerationStep.Decoration.VEGETAL_DECORATION);
        expected.put("rooted_azalea_tree", GenerationStep.Decoration.VEGETAL_DECORATION);
        expected.put("trees_cherry", GenerationStep.Decoration.VEGETAL_DECORATION);
        expected.put("trees_mangrove", GenerationStep.Decoration.VEGETAL_DECORATION);
        expected.put("pale_garden_vegetation", GenerationStep.Decoration.VEGETAL_DECORATION);
        expected.put("flower_pale_garden", GenerationStep.Decoration.VEGETAL_DECORATION);
        expected.put("ore_copper", GenerationStep.Decoration.UNDERGROUND_ORES);

        assertEquals(expected, ModernFeatures.curated());
        for (Map.Entry<String, GenerationStep.Decoration> entry : expected.entrySet()) {
            assertEquals(entry.getValue(), ModernFeatures.stepOf(entry.getKey()));
            assertEquals(entry.getValue(), ModernFeatures.stepOf("minecraft:" + entry.getKey()),
                    "the namespaced form must resolve to the same step");
        }
        assertEquals(ModernFeatures.FALLBACK_STEP, ModernFeatures.stepOf("not_in_the_table"));
        assertEquals(ModernFeatures.FALLBACK_STEP, ModernFeatures.stepOf((String) null));
    }

    // ---------------------------------------------------------------------------------------
    // pickIds: determinism, distinctness, distribution
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("pickIds is a pure 2-4 distinct-id function of the seed")
    void pickIdsIsDeterministicAndDistinct() {
        for (int seed = -500; seed < 1500; seed++) {
            List<String> first = ModernFeatures.pickIds(seed);
            assertEquals(first, ModernFeatures.pickIds(seed), "pickIds must be stable: " + seed);
            assertTrue(first.size() >= ModernFeatures.MIN_PICKS
                            && first.size() <= ModernFeatures.MAX_PICKS,
                    "seed " + seed + " drew " + first.size() + " ids: " + first);
            assertEquals(first.size(), new HashSet<>(first).size(),
                    "seed " + seed + " drew duplicates: " + first);
            for (String id : first) {
                assertTrue(ModernFeatures.IDS.contains(id), "seed " + seed + " drew " + id);
            }
            // Sorted by canonical table order, so the log line is stable and readable.
            List<String> sorted = new ArrayList<>(first);
            sorted.sort(java.util.Comparator.comparingInt(ModernFeatures.IDS::indexOf));
            assertEquals(sorted, first, "seed " + seed + " is not in canonical order: " + first);
        }

        // The real usage path: the dimension's generatorSeed, not the dimension id.
        for (int id = 1; id <= 300; id++) {
            int generatorSeed = DimensionSpec.from(id).generatorSeed();
            assertEquals(ModernFeatures.pickIds(generatorSeed),
                    ModernFeatures.pickIds(DimensionSpec.from(id).generatorSeed()),
                    "dimension " + id + " must keep its modern list");
        }
        // M65 golden: 23 ids and 2-4 picks re-shuffle every dimension (see 65-modern-world.md §4).
        assertEquals(List.of("pointed_dripstone", "basalt_pillar"), ModernFeatures.pickIds(4242),
                "the frozen M65 seed: two ids, sorted by canonical table order");
        assertEquals(23, ModernFeatures.IDS.size());
        assertEquals(2, ModernFeatures.MIN_PICKS);
        assertEquals(4, ModernFeatures.MAX_PICKS);
    }

    @Test
    @DisplayName("1000 seeds use every curated feature, not always the same two or four")
    void pickIdsSpreadsOverSeeds() {
        Map<String, Integer> frequency = new LinkedHashMap<>();
        for (String id : ModernFeatures.IDS) {
            frequency.put(id, 0);
        }
        int[] sizes = new int[ModernFeatures.MAX_PICKS + 1];
        for (int seed = 0; seed < 1000; seed++) {
            List<String> picks = ModernFeatures.pickIds(seed);
            sizes[picks.size()]++;
            for (String id : picks) {
                frequency.merge(id, 1, Integer::sum);
            }
        }
        System.out.println("[modern-test] sizes=" + java.util.Arrays.toString(sizes)
                + " frequency=" + frequency);

        // Every count 2..4 really occurs (roughly a third each; the M65 measurement is 352/322/326).
        for (int size = ModernFeatures.MIN_PICKS; size <= ModernFeatures.MAX_PICKS; size++) {
            assertTrue(sizes[size] >= 240,
                    "count " + size + " should be ~1/3 of 1000 seeds, was " + sizes[size]);
        }
        assertEquals(1000, sizes[2] + sizes[3] + sizes[4]);

        // Every curated feature is drawn, and no feature dominates the list: with 2-4 picks out of
        // twenty-three, each id is expected on ~13 % of the dimensions (measured 112..147 / 1000).
        int seen = 0;
        for (Map.Entry<String, Integer> entry : frequency.entrySet()) {
            int draws = entry.getValue();
            if (draws > 0) {
                seen++;
            }
            assertTrue(draws >= 60 && draws <= 220,
                    entry.getKey() + " was drawn " + draws + "/1000 times; frequency=" + frequency);
        }
        assertEquals(ModernFeatures.IDS.size(), seen,
                "all curated features must be reachable; frequency=" + frequency);
    }

    // ---------------------------------------------------------------------------------------
    // resolve: registry lookup, missing ids are skipped
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("resolve maps curated ids to server holders and skips missing ones")
    void resolveSkipsMissingFeatures() {
        FakePlacedFeatures fake = fakePlacedFeatures();
        List<ModernFeatures.Pick> picks = ModernFeatures.resolve(fake.registry(),
                List.of("amethyst_geode", "definitely_not_a_26_3_feature",
                        "minecraft:amethyst_geode", "sulfur_pool"));
        assertEquals(2, picks.size(), "missing ids are skipped and duplicates collapse: " + picks);
        assertEquals(List.of("amethyst_geode", "sulfur_pool"), ModernFeatures.ids(picks));
        assertEquals(GenerationStep.Decoration.LOCAL_MODIFICATIONS, picks.get(0).step());
        assertEquals(GenerationStep.Decoration.LAKES, picks.get(1).step());
        assertEquals(fake.holders().get("amethyst_geode"), picks.get(0).feature(),
                "resolve must hand back the registry holder, not a copy");
        assertEquals("minecraft:amethyst_geode",
                picks.get(0).feature().unwrapKey().orElseThrow().identifier().toString());
        assertEquals("amethyst_geode, sulfur_pool", ModernFeatures.describe(picks));

        assertEquals(List.of(), ModernFeatures.resolve(fake.registry(), List.of()));
        assertEquals(List.of(), ModernFeatures.resolve(fake.registry(), null));
        assertEquals(List.of(), ModernFeatures.resolve(fake.registry(), List.of("nope", "nada")),
                "an unresolvable list is empty, never an exception");

        // All twenty-three resolve with their curated step, in the given order.
        List<ModernFeatures.Pick> all = ModernFeatures.resolve(fake.registry(), ModernFeatures.IDS);
        assertEquals(ModernFeatures.IDS.size(), all.size());
        for (int i = 0; i < all.size(); i++) {
            assertEquals(ModernFeatures.IDS.get(i), all.get(i).id());
            assertEquals(ModernFeatures.curated().get(all.get(i).id()), all.get(i).step());
            assertNotNull(all.get(i).feature().value(), "the holder must be bound");
        }
    }

    @Test
    @DisplayName("a keyless/direct holder falls back to UNDERGROUND_DECORATION")
    void directHoldersUseTheFallbackStep() {
        Holder<PlacedFeature> direct = Holder.direct(stub(0));
        assertEquals(ModernFeatures.FALLBACK_STEP, ModernFeatures.stepOf(direct));
        assertEquals(ModernFeatures.FALLBACK_STEP,
                ModernFeatures.stepOf((Holder<PlacedFeature>) null));
        // A registry holder is matched by key, so the curated step wins over the fallback.
        FakePlacedFeatures fake = fakePlacedFeatures();
        assertEquals(GenerationStep.Decoration.VEGETAL_DECORATION,
                ModernFeatures.stepOf(fake.holders().get("pale_moss_patch")));
    }

    // ---------------------------------------------------------------------------------------
    // settingsFor: modern features at their step, before the 32 random ones, synthetic only
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("settingsFor adds modern features at their step and keeps the 32 random features")
    void settingsForAddsModernFeatures() {
        int oldId = 4242;
        FakePlacedFeatures fake = fakePlacedFeatures();
        List<Holder<PlacedFeature>> modern = List.of(
                fake.holders().get("amethyst_geode"),
                fake.holders().get("dripstone_cluster"));

        BiomeGenerationSettings withModern = RandomFeatureFactory.settingsFor(oldId,
                BiomeGenerationSettings.EMPTY, null, modern);
        assertEquals(RandomFeatureFactory.FEATURE_COUNT + 2, featureCount(withModern));
        assertEquals(featureCount(RandomFeatureFactory.settingsFor(oldId,
                        BiomeGenerationSettings.EMPTY)) + 2, featureCount(withModern),
                "modern features are additive on top of the 32 random ones");

        assertTrue(containsSameContent(
                        holderList(withModern.features().get(
                                GenerationStep.Decoration.LOCAL_MODIFICATIONS.ordinal())),
                        fake.holders().get("amethyst_geode")),
                "the geode must be in LOCAL_MODIFICATIONS, like vanilla");
        assertTrue(containsSameContent(
                        holderList(withModern.features().get(
                                GenerationStep.Decoration.UNDERGROUND_DECORATION.ordinal())),
                        fake.holders().get("dripstone_cluster")),
                "the dripstone cluster must be in UNDERGROUND_DECORATION, like vanilla");

        // The 32 random features are all still there, in their own steps.
        for (RandomFeatureFactory.Prepared prepared : RandomFeatureFactory.plan(oldId)) {
            assertTrue(withModern.hasFeature(prepared.feature()),
                    "random feature at step " + prepared.step() + " vanished: " + prepared.feature());
        }

        // Empty modern list == the old 3-arg value, step by step.
        assertSameSteps(RandomFeatureFactory.settingsFor(oldId, BiomeGenerationSettings.EMPTY, null),
                RandomFeatureFactory.settingsFor(oldId, BiomeGenerationSettings.EMPTY, null,
                        List.of()));
        assertEquals(RandomFeatureFactory.FEATURE_COUNT,
                featureCount(RandomFeatureFactory.settingsFor(oldId, BiomeGenerationSettings.EMPTY,
                        null, List.of())));
        assertEquals(RandomFeatureFactory.FEATURE_COUNT,
                featureCount(RandomFeatureFactory.settingsFor(oldId, BiomeGenerationSettings.EMPTY,
                        null, null)), "null behaves like empty");
    }

    @Test
    @DisplayName("modern features come after the lush decoration and before the 32 random ones")
    void modernFeaturesFollowTheLushDecoration() {
        int oldId = 123456789;
        FakePlacedFeatures fake = fakePlacedFeatures();
        List<Holder<PlacedFeature>> modern = List.of(
                fake.holders().get("rooted_sulfur_spring"),
                fake.holders().get("sulfur_pool"));
        PlacedFeature lushFeature = RandomFeatureFactory.plan(3).get(0).feature();
        Holder<PlacedFeature> lushHolder = Holder.direct(lushFeature);
        BiomeGenerationSettings lushDecoration = new BiomeGenerationSettings.PlainBuilder()
                .addFeature(GenerationStep.Decoration.LAKES, lushHolder)
                .build();

        BiomeGenerationSettings merged = RandomFeatureFactory.settingsFor(oldId,
                BiomeGenerationSettings.EMPTY, lushDecoration, modern);
        assertEquals(RandomFeatureFactory.FEATURE_COUNT + 1 + 2, featureCount(merged));

        List<Holder<PlacedFeature>> lakes = holderList(merged.features().get(
                GenerationStep.Decoration.LAKES.ordinal()));
        assertEquals(lushHolder, lakes.get(0), "the lush/vanilla decoration comes first");
        // M36.1: the generated biome receives a private copy of each modern feature, so the holder
        // is a direct one wrapping an equal-content PlacedFeature rather than the curated holder.
        // Identity must differ (that is what keeps FeatureSorter from building cross-biome edges),
        // while feature + placement must be unchanged.
        assertSameContent(fake.holders().get("rooted_sulfur_spring"), lakes.get(1));
        assertSameContent(fake.holders().get("sulfur_pool"), lakes.get(2));
        // ... and the 20w14 random features still have the last word in that step.
        Set<PlacedFeature> random = new HashSet<>(RandomFeatureFactory.featuresFor(oldId));
        for (int i = 3; i < lakes.size(); i++) {
            assertTrue(random.contains(lakes.get(i).value()),
                    "the trailing LAKES entries must be the 20w14 random features: " + lakes.get(i));
        }
    }

    @Test
    @DisplayName("featurePool=legacy drops the modern additions and keeps the 32 random features")
    void legacyFeaturePoolDropsModernFeatures() {
        int oldId = 4242;
        FakePlacedFeatures fake = fakePlacedFeatures();
        List<Holder<PlacedFeature>> modern = List.of(
                fake.holders().get("amethyst_geode"),
                fake.holders().get("dripstone_cluster"));

        BiomeGenerationSettings withModern = RandomFeatureFactory.settingsFor(oldId,
                BiomeGenerationSettings.EMPTY, null, modern, true);
        BiomeGenerationSettings withoutModern = RandomFeatureFactory.settingsFor(oldId,
                BiomeGenerationSettings.EMPTY, null, modern, false);

        assertEquals(RandomFeatureFactory.FEATURE_COUNT + 2, featureCount(withModern));
        assertEquals(RandomFeatureFactory.FEATURE_COUNT, featureCount(withoutModern),
                "featurePool=legacy must keep exactly the 32 random 20w14 features");
        // The 32 random features are untouched in both modes.
        for (RandomFeatureFactory.Prepared prepared : RandomFeatureFactory.plan(oldId)) {
            assertTrue(withoutModern.hasFeature(prepared.feature()),
                    "random feature vanished in legacy mode: " + prepared.feature());
        }
        // Same content as the pre-M65 4-arg call with an empty modern list.
        assertSameSteps(RandomFeatureFactory.settingsFor(oldId, BiomeGenerationSettings.EMPTY,
                null, List.of()), withoutModern);
    }

    @Test
    @DisplayName("modern features only go to synthetic generated biomes")
    void modernFeaturesSkipVanillaBiomes() {
        int oldId = 4242;
        FakePlacedFeatures fake = fakePlacedFeatures();
        List<Holder<PlacedFeature>> modern = List.of(fake.holders().get("amethyst_geode"));

        // A biome that carries vanilla features is not synthetic: same predicate as the random
        // carvers, so the modern list must not touch it.
        PlacedFeature vanillaFeature = RandomFeatureFactory.plan(4).get(0).feature();
        BiomeGenerationSettings vanilla = new BiomeGenerationSettings.PlainBuilder()
                .addFeature(GenerationStep.Decoration.RAW_GENERATION, Holder.direct(vanillaFeature))
                .build();
        BiomeGenerationSettings decorated = RandomFeatureFactory.settingsFor(oldId, vanilla, null,
                modern);
        assertEquals(1 + RandomFeatureFactory.FEATURE_COUNT, featureCount(decorated));
        assertFalse(holderList(decorated.features().get(
                        GenerationStep.Decoration.LOCAL_MODIFICATIONS.ordinal()))
                        .contains(fake.holders().get("amethyst_geode")),
                "a non-synthetic biome must not get modern features");
    }

    @Test
    @DisplayName("the generator's settings function forwards the modern list to generated biomes only")
    void generatorForwardsModernFeatures() {
        FakePlacedFeatures fake = fakePlacedFeatures();
        List<Holder<PlacedFeature>> modern = List.of(
                fake.holders().get("amethyst_geode"),
                fake.holders().get("sculk_vein"));

        MappedRegistry<Biome> biomes = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        ResourceKey<Biome> generatedKey = RandomBiomeRegistry.keyFor(4242);
        Holder.Reference<Biome> generated = RegistryBridge.register(biomes, generatedKey,
                RandomBiomeFactory.create(4242));
        assertEquals(RandomFeatureFactory.FEATURE_COUNT + 2,
                featureCount(RandomNoiseChunkGenerator.settingsFor(generated, null, modern)));
        assertEquals(RandomFeatureFactory.FEATURE_COUNT,
                featureCount(RandomNoiseChunkGenerator.settingsFor(generated)),
                "the plain overload stays 32 features");
        assertEquals(RandomFeatureFactory.FEATURE_COUNT,
                featureCount(RandomNoiseChunkGenerator.settingsFor(generated, null)),
                "the lush overload stays 32 features without a modern list");

        // A vanilla-keyed biome keeps exactly its own settings object, modern list or not.
        ResourceKey<Biome> vanillaKey = ResourceKey.create(Registries.BIOME,
                Identifier.fromNamespaceAndPath("minecraft", "test_modern_plains"));
        Holder.Reference<Biome> vanilla = RegistryBridge.register(biomes, vanillaKey,
                RandomBiomeFactory.create(1));
        assertSame(vanilla.value().getGenerationSettings(),
                RandomNoiseChunkGenerator.settingsFor(vanilla, null, modern));
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    /** A {@code MappedRegistry<PlacedFeature>} with one bound stub holder per curated id. */
    private record FakePlacedFeatures(MappedRegistry<PlacedFeature> registry,
                                      Map<String, Holder.Reference<PlacedFeature>> holders) {}

    private static FakePlacedFeatures fakePlacedFeatures() {
        MappedRegistry<PlacedFeature> registry =
                new MappedRegistry<>(Registries.PLACED_FEATURE, Lifecycle.stable());
        Map<String, Holder.Reference<PlacedFeature>> holders = new LinkedHashMap<>();
        int index = 0;
        for (String id : ModernFeatures.IDS) {
            Holder.Reference<PlacedFeature> holder = registry.register(
                    ResourceKey.create(Registries.PLACED_FEATURE,
                            Identifier.withDefaultNamespace(id)),
                    stub(index++), RegistrationInfo.BUILT_IN);
            holders.put(id, holder);
        }
        registry.freeze();
        return new FakePlacedFeatures(registry, holders);
    }

    /** A real 26.3 {@link PlacedFeature} from the port's own 20w14 palette, as a stand-in value. */
    private static PlacedFeature stub(int index) {
        List<RandomFeatureFactory.Prepared> plan = RandomFeatureFactory.plan(1000 + index);
        return plan.get(index % plan.size()).feature();
    }

    private static int featureCount(BiomeGenerationSettings settings) {
        return (int) settings.features().stream().mapToLong(HolderSet::size).sum();
    }

    /** True when the step contains a holder with the same content (but possibly a copy). */
    private static boolean containsSameContent(List<Holder<PlacedFeature>> holders,
                                               Holder<PlacedFeature> expected) {
        for (Holder<PlacedFeature> holder : holders) {
            if (sameContent(holder, expected)) {
                return true;
            }
        }
        return false;
    }

    /** Content equality: same configured feature and same placement modifiers. */
    private static boolean sameContent(Holder<PlacedFeature> actual, Holder<PlacedFeature> expected) {
        PlacedFeature a = actual.value();
        PlacedFeature e = expected.value();
        return a == e || (a.feature().equals(e.feature()) && a.placement().equals(e.placement()));
    }

    /**
     * Asserts {@code actual} carries the content of {@code expected} but is a <b>different</b>
     * instance.
     *
     * <p>Since M36.1 a generated biome gets a private {@code PlacedFeature} copy of every modern
     * feature: 26.3's {@code FeatureSorter} keys by instance, and sharing one with a vanilla biome of
     * the same dimension is what produced "Feature order cycle found"
     * (see {@code FeatureOrderCycleTest}).
     */
    private static void assertSameContent(Holder<PlacedFeature> expected,
                                          Holder<PlacedFeature> actual) {
        assertSameContent(expected, actual, "the modern feature");
    }

    private static void assertSameContent(Holder<PlacedFeature> expected, Holder<PlacedFeature> actual,
                                          String what) {
        assertEquals(expected.value().feature(), actual.value().feature(),
                what + " keeps the configured feature");
        assertEquals(expected.value().placement(), actual.value().placement(),
                what + " keeps the placement modifiers");
        assertNotSame(expected.value(), actual.value(),
                what + " must be a private copy for FeatureSorter identity");
    }

    private static List<Holder<PlacedFeature>> holderList(HolderSet<PlacedFeature> set) {
        List<Holder<PlacedFeature>> holders = new ArrayList<>(set.size());
        for (Holder<PlacedFeature> holder : set) {
            holders.add(holder);
        }
        return holders;
    }

    /** Asserts two settings are value-identical per step (holder lists, in order). */
    private static void assertSameSteps(BiomeGenerationSettings expected,
                                        BiomeGenerationSettings actual) {
        assertEquals(expected.features().size(), actual.features().size());
        for (int step = 0; step < expected.features().size(); step++) {
            assertEquals(holderList(expected.features().get(step)),
                    holderList(actual.features().get(step)),
                    "step " + step + " differs");
        }
    }
}
