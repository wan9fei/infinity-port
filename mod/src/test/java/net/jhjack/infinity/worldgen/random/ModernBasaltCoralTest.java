package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.worldgen.ContentTuning;
import net.jhjack.infinity.worldgen.RandomFeatureFactory;
import net.jhjack.infinity.worldgen.RandomFeatureFactory.Prepared;
import net.jhjack.infinity.worldgen.feature.BasaltFeatureTrees;
import net.jhjack.infinity.worldgen.feature.RandomPaletteProvider;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.random.Weighted;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.CoralClawFeature;
import net.minecraft.world.level.levelgen.feature.CoralTreeFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.OverlayFeature;
import net.minecraft.world.level.levelgen.feature.ProjectedRandomPatchySquare;
import net.minecraft.world.level.levelgen.feature.SimpleBlockFeature;
import net.minecraft.world.level.levelgen.feature.SingleBlockPillarFeature;
import net.minecraft.world.level.levelgen.feature.SteppedColumnClusterFeature;
import net.minecraft.world.level.levelgen.feature.WeightedRandomSelectorFeature;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.RuleBasedStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M39: the two vanilla basalt features resolve into rebuilt copies with a random block provider, and
 * the 20w14 coral palette (legacy feature indices 53/54/55) places random blocks instead of one of the
 * five vanilla coral blocks.
 *
 * <p>Everything here is pure JVM: the resolve path is exercised with a local
 * {@code MappedRegistry<PlacedFeature>} (the same stand-in {@code ModernFeaturesTest} uses), and the
 * coral palette is inspected through {@link RandomFeatureFactory#plan(int)} — no server, no level.
 */
class ModernBasaltCoralTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    @AfterEach
    void clearTuning() {
        TuningSupport.clearOverrides();
    }

    // ---------------------------------------------------------------------------------------
    // Config defaults and switches
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the content tuning defaults are the documented M39 values")
    void tuningDefaults() {
        assertTrue(ContentTuning.basaltRandom(), "decor.basaltRandom must default on");
        assertEquals(ContentTuning.DecorMode.SINGLE, ContentTuning.basaltMode());
        assertEquals(0.8, ContentTuning.basaltChance(), 1e-9);
        assertEquals(8, ContentTuning.poolSize());
        assertEquals(0.25, ContentTuning.dyedChance(), 1e-9);
        assertTrue(ContentTuning.coralRandom(), "decor.coralRandom must default on");
        assertEquals(ContentTuning.DecorMode.SINGLE, ContentTuning.coralMode());
        assertEquals(0.8, ContentTuning.coralChance(), 1e-9);
        assertFalse(ContentTuning.zombieNautilus(), "randomMobs.zombieNautilus must default off");
        assertFalse(ContentTuning.zombieNautilusVariant(),
                "randomMobs.zombieNautilusVariant must default off");
        assertFalse(ContentTuning.waterModernEntities(),
                "randomMobs.waterModernEntities must default off");
        assertRange(1, 3, ContentTuning.modernTypesCount());
        assertEquals(1, ContentTuning.DEFAULT_MODERN_TYPES_MIN);
        assertEquals(3, ContentTuning.DEFAULT_MODERN_TYPES_MAX);
    }

    @Test
    @DisplayName("every content tuning key can be overridden and read back")
    void tuningOverrides() {
        TuningSupport.override(ContentTuning.BASALT_RANDOM, false);
        TuningSupport.override(ContentTuning.BASALT_MODE, "multi");
        TuningSupport.override(ContentTuning.RANDOM_CHANCE, 0.5);
        TuningSupport.override(ContentTuning.POOL_SIZE, 4);
        TuningSupport.override(ContentTuning.DYED_CHANCE, 0.75);
        TuningSupport.override(ContentTuning.CORAL_RANDOM, false);
        TuningSupport.override(ContentTuning.CORAL_MODE, "dyed");
        TuningSupport.override(ContentTuning.CORAL_CHANCE, 0.3);
        TuningSupport.override(ContentTuning.ZOMBIE_NAUTILUS, true);
        TuningSupport.override(ContentTuning.ZOMBIE_NAUTILUS_VARIANT, true);
        TuningSupport.override(ContentTuning.WATER_MODERN_ENTITIES, true);
        TuningSupport.override(ContentTuning.MODERN_TYPES_COUNT_MIN, 2);
        TuningSupport.override(ContentTuning.MODERN_TYPES_COUNT_MAX, 2);

        assertFalse(ContentTuning.basaltRandom());
        assertEquals(ContentTuning.DecorMode.MULTI, ContentTuning.basaltMode());
        assertEquals(0.5, ContentTuning.basaltChance(), 1e-9);
        assertEquals(4, ContentTuning.poolSize());
        assertEquals(0.75, ContentTuning.dyedChance(), 1e-9);
        assertFalse(ContentTuning.coralRandom());
        assertEquals(ContentTuning.DecorMode.DYED, ContentTuning.coralMode());
        assertEquals(0.3, ContentTuning.coralChance(), 1e-9);
        assertTrue(ContentTuning.zombieNautilus());
        assertTrue(ContentTuning.zombieNautilusVariant());
        assertTrue(ContentTuning.waterModernEntities());
        assertRange(2, 2, ContentTuning.modernTypesCount());

        // An unknown mode string falls back to the documented default instead of throwing.
        TuningSupport.override(ContentTuning.BASALT_MODE, "nonsense");
        assertEquals(ContentTuning.DecorMode.SINGLE, ContentTuning.basaltMode());
    }

    // ---------------------------------------------------------------------------------------
    // Basalt rebuild via ModernFeatures.resolve
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("resolve rebuilds the basalt pair and keeps every other id's registry holder")
    void resolveRebuildsOnlyTheBasaltPair() {
        FakePlacedFeatures fake = fakePlacedFeatures();
        List<ModernFeatures.Pick> picks = ModernFeatures.resolve(fake.registry(),
                List.of("basalt_pillar", "large_basalt_columns", "amethyst_geode", "sulfur_pool"),
                0x0BADF00DL);

        assertEquals(List.of("basalt_pillar", "large_basalt_columns", "amethyst_geode", "sulfur_pool"),
                ModernFeatures.ids(picks));

        for (int i = 0; i < 2; i++) {
            ModernFeatures.Pick pick = picks.get(i);
            assertTrue(pick.feature().unwrapKey().isEmpty(),
                    "the basalt pick must be a rebuilt direct holder: " + pick.id());
            assertNotSame(fake.holders().get(pick.id()).value(), pick.feature().value(),
                    "the rebuilt placed feature must be a different instance");
            assertEquals(pick.step(), ModernFeatures.stepOf(pick.feature()),
                    "the rebuilt tree must keep its curated step (" + pick.id() + ")");
            assertEquals(fake.holders().get(pick.id()).value().placement(),
                    pick.feature().value().placement(),
                    "the vanilla placement modifiers must be copied (" + pick.id() + ")");
            assertEquals(1, collectProviders(pick.feature().value()).size(),
                    "the rebuilt tree should share exactly one provider instance (" + pick.id() + ")");
            assertInstanceOf(RandomPaletteProvider.class,
                    collectProviders(pick.feature().value()).get(0), pick.id());
        }
        assertInstanceOf(OverlayFeature.class,
                picks.get(0).feature().value().feature().value(), "basalt_pillar root");
        assertInstanceOf(WeightedRandomSelectorFeature.class,
                picks.get(1).feature().value().feature().value(), "large_basalt_columns root");

        for (int i = 2; i < picks.size(); i++) {
            ModernFeatures.Pick pick = picks.get(i);
            assertSame(fake.holders().get(pick.id()), pick.feature(),
                    "non-basalt picks must hand back the registry holder: " + pick.id());
            assertEquals(pick.step(), ModernFeatures.stepOf(pick.feature()));
        }
    }

    @Test
    @DisplayName("basalt_pillar is the full overlay tree with one shared random provider")
    void basaltPillarTreeShape() {
        FakePlacedFeatures fake = fakePlacedFeatures();
        ModernFeatures.Pick pick = ModernFeatures.resolve(fake.registry(),
                List.of("basalt_pillar"), 42L).get(0);
        OverlayFeature root = assertInstanceOf(OverlayFeature.class,
                pick.feature().value().feature().value(), "basalt_pillar root");
        assertEquals(5, root.features().size(), "one central pillar + four side pillars");

        SingleBlockPillarFeature central = assertInstanceOf(SingleBlockPillarFeature.class,
                root.features().get(0).value().feature().value(), "the central child");
        assertTrue(central.capFeature().isPresent(), "the central pillar needs its cap feature");
        assertInstanceOf(RandomPaletteProvider.class, central.block().value());

        OverlayFeature cap = assertInstanceOf(OverlayFeature.class,
                central.capFeature().orElseThrow().value().feature().value(), "the cap");
        assertEquals(5, cap.features().size());
        ProjectedRandomPatchySquare patchy = assertInstanceOf(ProjectedRandomPatchySquare.class,
                cap.features().get(0).value().feature().value(), "the project patch");
        RuleBasedStateProvider rule = assertInstanceOf(RuleBasedStateProvider.class,
                patchy.block().value(), "the vanilla rule_based provider is kept");
        assertEquals(1, rule.rules().size());
        assertInstanceOf(RandomPaletteProvider.class, rule.rules().get(0).then().value());

        for (int i = 1; i < cap.features().size(); i++) {
            SimpleBlockFeature simple = assertInstanceOf(SimpleBlockFeature.class,
                    cap.features().get(i).value().feature().value(), "simple_block cap child " + i);
            assertSame(central.block().value(), simple.toPlace().value(),
                    "the cap children must share the palette provider");
        }
        for (int i = 1; i < root.features().size(); i++) {
            SingleBlockPillarFeature side = assertInstanceOf(SingleBlockPillarFeature.class,
                    root.features().get(i).value().feature().value(), "side pillar " + i);
            assertSame(central.block().value(), side.block().value(),
                    "one provider instance = one material for the whole feature");
            assertFalse(side.capFeature().isPresent(), "only the central pillar has the cap");
        }
    }

    @Test
    @DisplayName("large_basalt_columns is the weighted selector of two stepped clusters")
    void largeBasaltColumnsTreeShape() {
        FakePlacedFeatures fake = fakePlacedFeatures();
        ModernFeatures.Pick pick = ModernFeatures.resolve(fake.registry(),
                List.of("large_basalt_columns"), 77L).get(0);
        WeightedRandomSelectorFeature root = assertInstanceOf(WeightedRandomSelectorFeature.class,
                pick.feature().value().feature().value());
        List<Weighted<Holder<PlacedFeature>>> children = root.features().unwrap();
        assertEquals(2, children.size(), "two vanilla cluster variants");
        assertEquals(9, children.get(0).weight(), "the wide cluster has weight 9 in vanilla");
        assertEquals(1, children.get(1).weight(), "the narrow cluster has weight 1 in vanilla");
        BlockStateProvider provider = null;
        for (Weighted<Holder<PlacedFeature>> child : children) {
            SteppedColumnClusterFeature cluster = assertInstanceOf(SteppedColumnClusterFeature.class,
                    child.value().value().feature().value());
            assertNotNull(cluster.canReplace());
            assertFalse(cluster.cannotPlaceOn().size() == 0,
                    "the cannot_place_on set must not be empty");
            if (provider == null) {
                provider = cluster.block().value();
            } else {
                assertSame(provider, cluster.block().value(),
                        "both cluster variants must share the palette provider");
            }
        }
        assertInstanceOf(RandomPaletteProvider.class, provider);
    }

    @Test
    @DisplayName("the rebuild is a pure function of the dimension seed")
    void rebuildIsDeterministic() {
        FakePlacedFeatures fake = fakePlacedFeatures();
        for (long seed : new long[] {0L, 1L, 4242L, -1L}) {
            List<ModernFeatures.Pick> first = ModernFeatures.resolve(fake.registry(),
                    ModernFeatures.IDS, seed);
            List<ModernFeatures.Pick> second = ModernFeatures.resolve(fake.registry(),
                    ModernFeatures.IDS, seed);
            assertEquals(ModernFeatures.ids(first), ModernFeatures.ids(second));
            for (int i = 0; i < first.size(); i++) {
                assertEquals(first.get(i).id(), second.get(i).id());
                assertEquals(first.get(i).step(), second.get(i).step());
                assertEquals(first.get(i).feature().value().feature().value().getClass(),
                        second.get(i).feature().value().feature().value().getClass(),
                        "seed " + seed + " pick " + first.get(i).id());
                if (first.get(i).feature().unwrapKey().isEmpty()) {
                    assertSameProviderState(first.get(i).feature().value(),
                            second.get(i).feature().value());
                }
            }
        }

        // The palette really moves with the salt: collect the baked block over a few seeds.
        Set<Object> blocks = Collections.newSetFromMap(new IdentityHashMap<>());
        for (long seed = 0; seed < 12; seed++) {
            RandomPaletteProvider provider = (RandomPaletteProvider) collectProviders(
                    ModernFeatures.resolve(fake.registry(), List.of("basalt_pillar"), seed)
                            .get(0).feature().value()).get(0);
            if (provider.singleState() != null) {
                blocks.add(provider.singleState());
            }
        }
        assertTrue(blocks.size() >= 2,
                "different dimension salts should pick different blocks: " + blocks.size());
    }

    /** Compares the deterministic fields of two rebuilt trees that must be identical. */
    private static void assertSameProviderState(PlacedFeature expected, PlacedFeature actual) {
        RandomPaletteProvider a = (RandomPaletteProvider) collectProviders(expected).get(0);
        RandomPaletteProvider b = (RandomPaletteProvider) collectProviders(actual).get(0);
        assertEquals(a.mode(), b.mode());
        assertEquals(a.singleState(), b.singleState());
        assertEquals(a.plainPool(), b.plainPool());
        assertEquals(a.chance(), b.chance());
        assertEquals(a.dyedOnly(), b.dyedOnly());
        assertEquals(a.fixedFamily(), b.fixedFamily());
        assertEquals(a.vanillaState(), b.vanillaState());
    }

    @Test
    @DisplayName("rebuilt picks keep their curated decoration step")
    void rebuiltPicksKeepTheirStep() {
        assertEquals(GenerationStep.Decoration.LOCAL_MODIFICATIONS,
                ModernFeatures.stepOf("basalt_pillar"));
        assertEquals(GenerationStep.Decoration.SURFACE_STRUCTURES,
                ModernFeatures.stepOf("large_basalt_columns"));

        FakePlacedFeatures fake = fakePlacedFeatures();
        for (ModernFeatures.Pick pick : ModernFeatures.resolve(fake.registry(),
                ModernFeatures.IDS, 4242L)) {
            assertEquals(pick.step(), ModernFeatures.stepOf(pick.feature()), "step lost: " + pick.id());
        }
        assertTrue(ModernFeatures.isRebuilt("basalt_pillar"));
        assertTrue(ModernFeatures.isRebuilt("minecraft:large_basalt_columns"));
        assertFalse(ModernFeatures.isRebuilt("amethyst_geode"));
        assertEquals(List.of("basalt_pillar", "large_basalt_columns"), ModernFeatures.rebuiltIds());
        assertEquals(ModernFeatures.rebuiltIds(), BasaltFeatureTrees.IDS);
    }

    @Test
    @DisplayName("basaltRandom=false keeps the vanilla registry holders")
    void basaltSwitchOffKeepsVanilla() {
        TuningSupport.override(ContentTuning.BASALT_RANDOM, false);
        FakePlacedFeatures fake = fakePlacedFeatures();
        for (ModernFeatures.Pick pick : ModernFeatures.resolve(fake.registry(),
                List.of("basalt_pillar", "large_basalt_columns"), 42L)) {
            assertSame(fake.holders().get(pick.id()), pick.feature(),
                    "decor.basaltRandom=false must resolve the registry holder: " + pick.id());
        }
    }

    @Test
    @DisplayName("the tuning keys reach the rebuilt basalt provider")
    void tuningReachesTheRebuiltProvider() {
        TuningSupport.override(ContentTuning.BASALT_MODE, "dyed");
        TuningSupport.override(ContentTuning.POOL_SIZE, 4);
        TuningSupport.override(ContentTuning.RANDOM_CHANCE, 0.9);
        FakePlacedFeatures fake = fakePlacedFeatures();
        RandomPaletteProvider provider = (RandomPaletteProvider) collectProviders(
                ModernFeatures.resolve(fake.registry(), List.of("basalt_pillar"), 42L)
                        .get(0).feature().value()).get(0);
        assertNotNull(provider.fixedFamily(), "dyed mode must bake one family");
        assertTrue(provider.dyedOnly());
        assertEquals(0.9F, provider.chance(), 1e-6F);
        assertTrue(provider.plainPool().size() <= 4, "the pool size key must bound the pool");
        assertEquals(16, provider.fixedFamily().size(), "one full 16-colour family");
    }

    // ---------------------------------------------------------------------------------------
    // Coral palette (legacy 20w14 indices 53/54/55)
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the 20w14 coral palette places random blocks by default")
    void coralPaletteUsesRandomProvider() {
        boolean sawRandom = false;
        for (int oldId = 0; oldId < 400 && !sawRandom; oldId++) {
            for (Prepared prepared : RandomFeatureFactory.plan(oldId)) {
                if (prepared.featureIndex() != 53 && prepared.featureIndex() != 54
                        && prepared.featureIndex() != 55) {
                    continue;
                }
                RandomPaletteProvider provider = coralProvider(prepared.feature());
                if (provider != null) {
                    sawRandom = true;
                    assertEquals(RandomPaletteProvider.Mode.SINGLE_STATE, provider.mode(),
                            "default coral mode is single (one material per tree)");
                }
            }
        }
        assertTrue(sawRandom, "the default coral palette must use RandomPaletteProvider");
    }

    @Test
    @DisplayName("coral single mode is one material, ~80% replaced and ~20% vanilla")
    void coralSingleModeIsOneMaterial() {
        int replaced = 0;
        int vanilla = 0;
        for (int oldId = 0; oldId < 600; oldId++) {
            for (Prepared prepared : RandomFeatureFactory.plan(oldId)) {
                if (prepared.featureIndex() != 53 && prepared.featureIndex() != 54
                        && prepared.featureIndex() != 55) {
                    continue;
                }
                RandomPaletteProvider provider = coralProvider(prepared.feature());
                if (provider == null) {
                    continue;
                }
                if (provider.singleState() == null) {
                    vanilla++;
                } else {
                    replaced++;
                }
            }
        }
        assertTrue(replaced > 0, "coral replacement must be visible");
        assertTrue(replaced > vanilla, "default chance 0.8 should replace most draws: "
                + replaced + " vs " + vanilla);
        assertTrue(vanilla > 0, "chance 0.8 must keep ~20% vanilla coral draws");
    }

    @Test
    @DisplayName("coralRandom=false restores the pre-M39 random vanilla coral block")
    void coralSwitchOffRestoresVanilla() {
        TuningSupport.override(ContentTuning.CORAL_RANDOM, false);
        // A biome id no other test builds (the palette cache is per biome id, not invalidated).
        boolean sawLegacy = false;
        for (int oldId = 2_000_000; oldId < 2_000_400 && !sawLegacy; oldId++) {
            for (Prepared prepared : RandomFeatureFactory.plan(oldId)) {
                if (prepared.featureIndex() != 53 && prepared.featureIndex() != 54
                        && prepared.featureIndex() != 55) {
                    continue;
                }
                SimpleBlockFeature child = assertInstanceOf(SimpleBlockFeature.class,
                        childFeature(prepared.feature()));
                assertInstanceOf(SimpleStateProvider.class, child.toPlace().value(),
                        "decor.coralRandom=false must place a vanilla coral state");
                sawLegacy = true;
            }
        }
        assertTrue(sawLegacy, "some fresh biome must draw a coral feature");
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    /** The random provider of one coral palette draw, or {@code null} for a legacy entry. */
    private static RandomPaletteProvider coralProvider(PlacedFeature placed) {
        Object child = childFeature(placed);
        if (child instanceof SimpleBlockFeature simple
                && simple.toPlace().value() instanceof RandomPaletteProvider provider) {
            return provider;
        }
        return null;
    }

    /** The child configured feature of a coral tree/claw, or the feature itself for index 54. */
    private static Object childFeature(PlacedFeature placed) {
        Feature feature = placed.feature().value();
        if (feature instanceof CoralTreeFeature tree) {
            return tree.feature().value().feature().value();
        }
        if (feature instanceof CoralClawFeature claw) {
            return claw.feature().value().feature().value();
        }
        return feature;
    }

    /** All distinct (by instance) block state providers reachable from a rebuilt feature tree. */
    private static List<BlockStateProvider> collectProviders(PlacedFeature placed) {
        Set<BlockStateProvider> providers = Collections.newSetFromMap(new IdentityHashMap<>());
        collectProviders(placed.feature().value(), providers, 0);
        return List.copyOf(providers);
    }

    private static void collectProviders(Feature feature, Set<BlockStateProvider> into, int depth) {
        if (depth > 8 || feature == null) {
            return;
        }
        if (feature instanceof SingleBlockPillarFeature pillar) {
            into.add(pillar.block().value());
            pillar.capFeature().ifPresent(cap ->
                    collectProviders(cap.value().feature().value(), into, depth + 1));
        } else if (feature instanceof SimpleBlockFeature simple) {
            into.add(simple.toPlace().value());
        } else if (feature instanceof ProjectedRandomPatchySquare patchy) {
            collectProviders(patchy.block().value(), into, depth + 1);
        } else if (feature instanceof OverlayFeature overlay) {
            for (Holder<PlacedFeature> child : overlay.features()) {
                collectProviders(child.value().feature().value(), into, depth + 1);
            }
        } else if (feature instanceof WeightedRandomSelectorFeature selector) {
            for (Weighted<Holder<PlacedFeature>> child : selector.features().unwrap()) {
                collectProviders(child.value().value().feature().value(), into, depth + 1);
            }
        } else if (feature instanceof SteppedColumnClusterFeature cluster) {
            into.add(cluster.block().value());
        }
    }

    private static void collectProviders(BlockStateProvider provider, Set<BlockStateProvider> into,
                                         int depth) {
        if (provider instanceof RandomPaletteProvider) {
            into.add(provider);
        } else if (provider instanceof RuleBasedStateProvider rule) {
            for (RuleBasedStateProvider.Rule entry : rule.rules()) {
                collectProviders(entry.then().value(), into, depth + 1);
            }
        }
    }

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

    private static PlacedFeature stub(int index) {
        List<Prepared> plan = RandomFeatureFactory.plan(1000 + index);
        return plan.get(index % plan.size()).feature();
    }

    private static void assertRange(int expectedMin, int expectedMax, int[] actual) {
        assertEquals(expectedMin, actual[0], "range minimum");
        assertEquals(expectedMax, actual[1], "range maximum");
    }
}
