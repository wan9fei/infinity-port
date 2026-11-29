package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.worldgen.RandomFeatureFactory;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.core.HolderSet;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The M37 wiring: {@link FeatureIntegration} must actually add its passes to a generated biome's
 * feature list, at the documented steps, without disturbing the 32 random 20w14 features.
 *
 * <h2>Why this test exists</h2>
 * The 2026-11-23 live verification found <b>no ore</b> in a freshly generated random dimension even
 * though {@code [feature-integration] random-dimension ore veins enabled} was logged. The first
 * in-game "proof" (fill commands reporting {@code Successfully filled N block(s)}) was a false
 * positive: those hits came from 20w14's own legacy random-block "ore" features (palette indices 47
 * and 66, which replace <b>any</b> block with a <b>random</b> block state from the safe palette - a
 * {@code coal_ore} can therefore appear even when nothing of the M37 pass runs).
 *
 * <p>Counting the placed features of a generated biome's settings is the only way to tell the two
 * apart, so this test does exactly that: it builds the settings through the production entry point
 * and asserts on the resulting lists.
 */
class FeatureIntegrationWiringTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    /** Flattens every step of a settings object into one ordered list. */
    private static List<PlacedFeature> placedFeatures(BiomeGenerationSettings settings) {
        List<PlacedFeature> all = new java.util.ArrayList<>();
        for (HolderSet<PlacedFeature> step : settings.features()) {
            for (var holder : step) {
                all.add(holder.value());
            }
        }
        return all;
    }

    /** Counts the features in one decoration step. */
    private static int countIn(BiomeGenerationSettings settings, GenerationStep.Decoration step) {
        return settings.features().get(step.ordinal()).size();
    }

    @Test
    @DisplayName("the integration adds one ore pass and one chorus pass to a generated biome")
    void theIntegrationAddsBothPasses() {
        BiomeGenerationSettings vanilla = BiomeGenerationSettings.EMPTY;
        BiomeGenerationSettings plain = RandomFeatureFactory.settingsFor(1, vanilla);
        BiomeGenerationSettings withExtras = FeatureIntegration.withExtras(1, vanilla, null, List.of());

        assertEquals(RandomFeatureFactory.FEATURE_COUNT, placedFeatures(plain).size(),
                "the plain merge must keep exactly the 32 random 20w14 features");
        assertEquals(RandomFeatureFactory.FEATURE_COUNT + 2, placedFeatures(withExtras).size(),
                "the M37 merge must add exactly two placed features (ore + chorus); "
                        + "if this is 32 the wiring is broken and no ore will ever generate");

        // 20w14's own legacy "ore" features (palette indices 47 and 66) may already sit in that step,
        // so the assertion is "one more than before", not "exactly one".
        assertEquals(countIn(plain, FeatureIntegration.ORE_STEP) + 1,
                countIn(withExtras, FeatureIntegration.ORE_STEP),
                "the generated biome must gain exactly one placed feature at UNDERGROUND_ORES");
        assertTrue(countIn(withExtras, FeatureIntegration.CHORUS_STEP)
                        > countIn(plain, FeatureIntegration.CHORUS_STEP),
                "the generated biome must carry the chorus pass at VEGETAL_DECORATION");
    }

    @Test
    @DisplayName("the ore pass sits at UNDERGROUND_ORES and later 20w14 features may scatter it (intended)")
    void theOrePassRunsAtUndergroundOresAndMayBeScattered() {
        assertEquals(GenerationStep.Decoration.UNDERGROUND_ORES, FeatureIntegration.ORE_STEP,
                "the ore pass belongs where vanilla runs its own ores");

        // 20w14 draws a random step per feature, and palette indices 47/66 are "replace any block with
        // a random block" pseudo-ores. Some biome really does draw one into a step at or after
        // UNDERGROUND_ORES, so part of the veins is scattered into other random blocks again. That is
        // 20w14's own character and the user confirmed it on 2026-11-23, so this test only *documents*
        // that the hazard exists - it is not something to fix.
        boolean laterRandomBlockOre = false;
        GenerationStep.Decoration latest = GenerationStep.Decoration.RAW_GENERATION;
        for (int oldId = 0; oldId < 400; oldId++) {
            for (var prepared : RandomFeatureFactory.plan(oldId)) {
                if (prepared.featureIndex() == 47 || prepared.featureIndex() == 66) {
                    if (prepared.step().ordinal() >= latest.ordinal()) {
                        latest = prepared.step();
                    }
                    if (prepared.step().ordinal()
                            > GenerationStep.Decoration.UNDERGROUND_ORES.ordinal()) {
                        laterRandomBlockOre = true;
                    }
                }
            }
        }
        assertTrue(laterRandomBlockOre,
                "expected at least one biome whose palette-index 47/66 pseudo-ore is drawn into a "
                        + "step after UNDERGROUND_ORES (that is the documented, intended overlap); "
                        + "latest seen: " + latest);
    }

    @Test
    @DisplayName("switching the passes off reproduces the plain 32-feature list exactly")
    void switchingThePassesOffIsTheOldBehaviour() {
        BiomeGenerationSettings vanilla = BiomeGenerationSettings.EMPTY;
        BiomeGenerationSettings none = FeatureIntegration.withExtras(1, vanilla, null, List.of(),
                false, false);
        assertEquals(RandomFeatureFactory.FEATURE_COUNT, placedFeatures(none).size(),
                "both switches off must be byte-for-byte the old merge");
    }

    @Test
    @DisplayName("the ore pass is a fresh placed feature instance per biome (FeatureSorter identity)")
    void theOrePassIsAFreshInstance() {
        BiomeGenerationSettings a = FeatureIntegration.withExtras(1, BiomeGenerationSettings.EMPTY,
                null, List.of());
        BiomeGenerationSettings b = FeatureIntegration.withExtras(2, BiomeGenerationSettings.EMPTY,
                null, List.of());

        Set<PlacedFeature> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (PlacedFeature feature : placedFeatures(a)) {
            seen.add(feature);
        }
        int overlap = 0;
        for (PlacedFeature feature : placedFeatures(b)) {
            if (seen.contains(feature)) {
                overlap++;
            }
        }
        // Both biomes carry the same 32 *content* features but each has its own instances (that is
        // what RandomFeatureFactory#plan caches per biome); the M37 passes must behave the same, or
        // 26.3's FeatureSorter could chain them into a cross-biome cycle.
        assertEquals(0, overlap,
                "two biomes must not share a single PlacedFeature instance, otherwise the "
                        + "FeatureSorter can build a cross-biome order cycle");
    }

    @Test
    @DisplayName("the extras carry the feature that is actually registered as infinity:vanilla_ore")
    void theExtrasCarryTheRealOreFeature() {
        var extras = FeatureIntegration.extras(true, true);
        assertEquals(2, extras.size());
        assertNotNull(extras.get(0).feature().feature().value(),
                "the ore extra must hold a resolved feature");
        // M40: the default `ore.veinModel` is `vanilla`, so the extra is the vanilla-shaped pass.
        // `FeatureIntegration.extras(true, true)` reads the memoised (default) tuning keys, which is
        // the same object the production path builds.
        assertTrue(extras.get(0).feature().feature().value()
                        instanceof net.jhjack.infinity.worldgen.feature.VanillaShapeOreFeature,
                "the first extra (UNDERGROUND_ORES) must be VanillaShapeOreFeature by default, was "
                        + extras.get(0).feature().feature().value().getClass().getSimpleName());
        assertTrue(extras.get(1).feature().feature().value()
                        instanceof net.minecraft.world.level.levelgen.feature.ChorusPlantFeature,
                "the second extra (VEGETAL_DECORATION) must be the vanilla chorus feature, was "
                        + extras.get(1).feature().feature().value().getClass().getSimpleName());
        assertNotSame(extras.get(0).feature(), FeatureIntegration.extras(true, true).get(0).feature());
    }
}
