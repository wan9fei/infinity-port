package net.jhjack.infinity.worldgen.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.server.FeatureIntegration;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The wiring of the new ore pass: which feature {@link FeatureIntegration} attaches, the model
 * fallback, the tuned placement band and the diagnostic counters.
 *
 * <p>Also a regression guard for the old {@link RandomOreFeature} counters and for the fact that the
 * pre-change behaviour is still reachable ({@code ore.veinModel=legacy}).
 */
class VanillaOreIntegrationTest {

    @BeforeAll
    static void bootstrap() {
        OreTestSupport.bootstrap();
    }

    @BeforeEach
    @AfterEach
    void clearTuningOverrides() {
        TuningSupport.clearOverrides();
    }

    @Test
    @DisplayName("the default model attaches infinity:vanilla_ore's feature, not the old squashed sphere")
    void theDefaultModelAttachesTheVanillaShapeFeature() {
        assertEquals(OreTuning.VeinModel.VANILLA, OreTuning.veinModel());
        assertInstanceOf(VanillaShapeOreFeature.class, FeatureIntegration.oreFeature(),
                "the default ore feature must be the vanilla-shaped one");
        List<net.jhjack.infinity.worldgen.RandomFeatureFactory.Extra> extras =
                FeatureIntegration.extras(true, false);
        assertEquals(1, extras.size());
        assertEquals(GenerationStep.Decoration.UNDERGROUND_ORES, extras.get(0).step());
        assertInstanceOf(VanillaShapeOreFeature.class,
                extras.get(0).feature().feature().value());
        assertTrue(FeatureIntegration.extras(false, false).isEmpty(),
                "the ore switch still guards the pass");
    }

    @Test
    @DisplayName("ore.veinModel=legacy still attaches the pre-change RandomOreFeature")
    void theLegacyModelIsStillReachable() {
        TuningSupport.override(OreTuning.VEIN_MODEL_KEY, "legacy");
        assertEquals(OreTuning.VeinModel.LEGACY, OreTuning.veinModel());
        assertInstanceOf(RandomOreFeature.class, FeatureIntegration.oreFeature(),
                "the documented fallback must restore the old feature");
        List<PlacedFeature> placed = List.of(
                FeatureIntegration.extras(true, true).get(0).feature());
        assertInstanceOf(RandomOreFeature.class, placed.get(0).feature().value());
    }

    @Test
    @DisplayName("the ore placement is surface-relative and uses ore.depth/ore.placements")
    void thePlacementUsesTheTunedBand() {
        SurfaceRelativeY band = (SurfaceRelativeY) OrePalette.orePlacement().get(2);
        int[] depths = OreTuning.depths();
        assertEquals(depths[0], band.minDepth());
        assertEquals(depths[1], band.maxDepth());
        assertEquals(12, band.minDepth(), "the default depth band starts deeper than the old 4");
        assertEquals(60, band.maxDepth());

        TuningSupport.override(OreTuning.DEPTH_MIN_KEY, "20");
        TuningSupport.override(OreTuning.DEPTH_MAX_KEY, "30");
        TuningSupport.override(OreTuning.PLACEMENTS_MIN_KEY, "3");
        TuningSupport.override(OreTuning.PLACEMENTS_MAX_KEY, "5");
        SurfaceRelativeY tuned = (SurfaceRelativeY) OrePalette.orePlacement().get(2);
        assertEquals(20, tuned.minDepth());
        assertEquals(30, tuned.maxDepth());
        assertEquals(4, OrePalette.orePlacement().size(),
                "count + in-square + surface-relative + biome filter must stay in that order");
    }

    @Test
    @DisplayName("the old RandomOreFeature counters still work and the new ones are separate")
    void bothCounterSetsAreUsable() {
        RandomOreFeature.resetCounters();
        assertEquals("placements=0 blocksWritten=0 rejectedNotUnderground=0 rejectedNoHost=0",
                RandomOreFeature.describeCounters(),
                "the legacy counter line must not be broken by the new pass");
        VanillaShapeOreFeature.resetCounters();
        assertTrue(VanillaShapeOreFeature.describeCounters().contains("perChunkCapHit="));
        assertFalse(VanillaShapeOreFeature.describeCounters().contains("rejectedNoHost="),
                "the new pass has its own counter vocabulary");
    }
}
