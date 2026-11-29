package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.jhjack.infinity.worldgen.random.ModernFeatures;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.NoOpFeature;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Regression test for the "Feature order cycle found" crash reported on 2026-11-21
 * ({@code _generated:955707656} vs {@code minecraft:pale_garden}).
 *
 * <p>26.3's {@link FeatureSorter} keys placed features by <b>instance</b>, chains every consecutive
 * pair of a biome's feature list into an edge, and runs one depth-first search over every biome of
 * the dimension. Two biomes that share an instance therefore have to agree on its position; when
 * they do not, the sort raises {@code IllegalStateException: Feature order cycle found} and chunk
 * generation for that dimension aborts. A modern pick such as
 * {@code minecraft:pale_garden_vegetation} is shared with the vanilla {@code minecraft:pale_garden}
 * biome, and the curated order is not that biome's order.
 *
 * <p>The fix gives every modern pick a private {@link PlacedFeature} copy, so the generated biome
 * contributes only its own chain. The first test pins the failure mode itself, the second one pins
 * the invariant that makes it impossible.
 */
class FeatureOrderCycleTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    /** A fresh, placement-less placed feature; identity is what {@link FeatureSorter} keys on. */
    private static PlacedFeature feature() {
        return new PlacedFeature(Holder.direct(new NoOpFeature()), List.of());
    }

    /** One "biome": a single step holding the given instances, in order. */
    private static BiomeGenerationSettings settingsOf(PlacedFeature... features) {
        BiomeGenerationSettings.PlainBuilder builder = new BiomeGenerationSettings.PlainBuilder();
        for (PlacedFeature feature : features) {
            builder.addFeature(GenerationStep.Decoration.RAW_GENERATION, Holder.direct(feature));
        }
        return builder.build();
    }

    private static List<FeatureSorter.StepFeatureData> sort(List<BiomeGenerationSettings> biomes) {
        Function<BiomeGenerationSettings, List<HolderSet<PlacedFeature>>> getter =
                BiomeGenerationSettings::features;
        return FeatureSorter.buildFeaturesPerStep(new ArrayList<>(biomes), getter, false);
    }

    @Test
    @DisplayName("sharing an instance in the opposite order really is a FeatureSorter cycle")
    void sharedInstanceInOppositeOrderIsACycle() {
        PlacedFeature a = feature();
        PlacedFeature b = feature();
        // biome 1: a -> b, biome 2: b -> a. Same instances, contradictory order.
        assertThrows(IllegalStateException.class,
                () -> sort(List.of(settingsOf(a, b), settingsOf(b, a))),
                "the sorter must reject the contradictory order (this is the M36 crash)");
    }

    @Test
    @DisplayName("a private copy removes the shared node, so the same content sorts fine")
    void privateCopyAvoidsTheCycle() {
        PlacedFeature a = feature();
        PlacedFeature b = feature();
        // biome 2 now holds a *copy* of a: no node is shared, so the two chains are independent.
        PlacedFeature aCopy = new PlacedFeature(a.feature(), a.placement());
        assertNotSame(a, aCopy, "the copy must be a different instance");
        assertEquals(a.feature(), aCopy.feature(), "a copy keeps the configured feature");
        assertEquals(a.placement(), aCopy.placement(), "a copy keeps the placement modifiers");
        assertDoesNotThrow(() -> sort(List.of(settingsOf(a, b), settingsOf(b, aCopy))),
                "copies must not produce a cross-biome edge");
    }

    @Test
    @DisplayName("settingsFor hands the generated biome private copies of its modern features")
    void generatedBiomeGetsPrivateModernCopies() {
        // A distinctive placement so the entry can be located in the merged settings without
        // relying on NoOpFeature equality (the port's own plan features also wrap NoOpFeature).
        PlacedFeature modern = new PlacedFeature(Holder.direct(new NoOpFeature()),
                List.of(CountPlacement.of(37)));
        Holder<PlacedFeature> modernHolder = Holder.direct(modern);
        int oldBiomeId = 4242;

        BiomeGenerationSettings merged = RandomFeatureFactory.settingsFor(
                oldBiomeId, BiomeGenerationSettings.EMPTY, null, List.of(modernHolder));

        PlacedFeature inBiome = null;
        for (HolderSet<PlacedFeature> step : merged.features()) {
            for (Holder<PlacedFeature> holder : step) {
                if (holder.value().placement().equals(modern.placement())) {
                    inBiome = holder.value();
                }
            }
        }
        assertTrue(inBiome != null, "the modern feature must be present in the merged settings");
        assertNotSame(modern, inBiome,
                "the biome must get its own copy, or it shares a FeatureSorter node with every "
                        + "vanilla biome that runs the same placed feature");
        assertEquals(modern.feature(), inBiome.feature(), "same configured feature");
        assertEquals(modern.placement(), inBiome.placement(), "same placement modifiers");
        assertEquals(ModernFeatures.stepOf(modernHolder), stepOf(merged, inBiome),
                "the copy keeps the curated step");
    }

    @Test
    @DisplayName("two generated biome ids never share the 20w14 placed-feature instances")
    void planFeaturesAreNotSharedAcrossBiomeIds() {
        List<RandomFeatureFactory.Prepared> first = RandomFeatureFactory.plan(11);
        List<RandomFeatureFactory.Prepared> second = RandomFeatureFactory.plan(12);
        for (RandomFeatureFactory.Prepared a : first) {
            for (RandomFeatureFactory.Prepared b : second) {
                assertNotSame(a.feature(), b.feature(),
                        "biome 11 and biome 12 must not share a PlacedFeature instance");
            }
        }
    }

    private static GenerationStep.Decoration stepOf(BiomeGenerationSettings settings,
                                                    PlacedFeature feature) {
        List<HolderSet<PlacedFeature>> steps = settings.features();
        for (int step = 0; step < steps.size(); step++) {
            for (Holder<PlacedFeature> holder : steps.get(step)) {
                if (holder.value() == feature) {
                    return GenerationStep.Decoration.values()[step];
                }
            }
        }
        return null;
    }
}
