package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.feature.LinePlaneFeature;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M39 material-pool tests at the {@link LinePlaneFeature} level (these need the vanilla block
 * registry, hence the bootstrap, exactly like {@code ShapeMaterialBlockEntityFallbackTest}).
 *
 * <p>Pins the user request "the blocks of every line/plane should come from a random pool of several
 * blocks": the palette is taken from the dimension's own {@code GeneratorSpec} pool (or the dyed
 * palette), deterministically shuffled, and every state is passed through
 * {@code ShapeMaterial.solidFallback} so a line/plane dimension can never generate a block entity
 * (M36.10: a dense block-entity shape once produced ~1M bells) or a non-occluding mesh block.
 */
class LinePlaneFeatureMaterialsTest {

    /** The dimension's ground block used by the fixture. */
    private static final String GROUND = "stone";

    /** A plain 20w14-style generator spec (the value of a line/plane dimension). */
    private static final GeneratorSpec SPEC =
            new GeneratorSpec(63, 4, 4, GROUND, "water", true);

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            net.minecraft.SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
        TuningSupport.clearOverrides();
    }

    @AfterEach
    void dropOverrides() {
        TuningSupport.clearOverrides();
    }

    private static List<BlockState> states(LinePlaneFeature feature) {
        return feature.paletteStates();
    }

    @Test
    @DisplayName("the ground-pool palette is deterministic, multi-block and block-entity free")
    void theGroundPoolPaletteIsUsable() {
        LinePlaneFeature feature = LinePlaneFeature.materials(52, SPEC, true);
        assertTrue(feature.paletteSize() >= 8 && feature.paletteSize() <= 12,
                "palette size " + feature.paletteSize() + " (default band is 8..12)");
        assertUsable(states(feature));
        // Same dimension id + same spec => the same palette; a different id gets a different one.
        LinePlaneFeature again = LinePlaneFeature.materials(52, SPEC, true);
        assertEquals(states(feature), states(again), "the palette must be deterministic");
        LinePlaneFeature other = LinePlaneFeature.materials(203, SPEC, true);
        assertNotEquals(states(feature), states(other),
                "different dimension ids must get a different shuffled palette");
    }

    @Test
    @DisplayName("the palette never contains a block entity, a fluid, air or a non-occluding block")
    void thePaletteNeverContainsATicker() {
        for (int id : List.of(52, 203, 229, 260)) {
            assertUsable(states(LinePlaneFeature.materials(id, SPEC, false)));
        }
    }

    @Test
    @DisplayName("single mode keeps the backwards-compatible one-material geometry")
    void singleModeUsesTheGroundBlock() {
        TuningSupport.override(LinePlaneTuning.MATERIAL_MODE, "single");
        LinePlaneFeature feature = LinePlaneFeature.materials(52, SPEC, false);
        assertEquals(LinePlaneMaterials.Mode.SINGLE, feature.materialMode());
        assertEquals(1, feature.paletteSize());
        assertEquals(Blocks.STONE.defaultBlockState(), feature.fallbackMaterial());
        assertEquals(Blocks.STONE.defaultBlockState(), states(feature).get(0));
        assertTrue(feature.materialSummary().contains("mode=single"), feature.materialSummary());
    }

    @Test
    @DisplayName("perRegion mode is selected from config and still uses the full palette")
    void perRegionModeIsSelectable() {
        TuningSupport.override(LinePlaneTuning.MATERIAL_MODE, "perRegion");
        LinePlaneFeature feature = LinePlaneFeature.materials(52, SPEC, true);
        assertEquals(LinePlaneMaterials.Mode.PER_REGION, feature.materialMode());
        assertTrue(feature.paletteSize() >= 8);
        assertUsable(states(feature));
    }

    @Test
    @DisplayName("dyed mode takes its palette from ColoredBlocks' 8 groups of 16 colours")
    void dyedModeUsesColoredBlocks() {
        TuningSupport.override(LinePlaneTuning.MATERIAL_POOL, "dyed");
        LinePlaneFeature feature = LinePlaneFeature.materials(52, SPEC, true);
        assertUsable(states(feature));
        // The dyed pool has 12+ full-block colours per group (wools/terracotta/concrete/powders);
        // the glass/carpet groups' states are mapped to opaque fallbacks by solidFallback.
        boolean anyDyedFullBlock = states(feature).stream().anyMatch(state -> {
            String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
            return path.endsWith("_wool") || path.endsWith("_concrete")
                    || path.endsWith("_terracotta") || path.endsWith("_concrete_powder");
        });
        assertTrue(anyDyedFullBlock, "the dyed palette must contain dyed full blocks: "
                + states(feature));
    }

    @Test
    @DisplayName("the dyed accent palette is 8 groups of 16 colours and shares the sameness rules")
    void accentPaletteIsEightGroupsOf16() {
        LinePlaneFeature feature = LinePlaneFeature.materials(52, SPEC, true);
        assertEquals(8 * 16, feature.accentStates().size(),
                "the accent palette must be exactly ColoredBlocks.GROUPS: 8 groups x 16 colours");
        assertUsable(feature.accentStates());
        assertTrue(feature.materialSummary().contains("accent=8x16"),
                feature.materialSummary());
        assertTrue(feature.materialSummary().contains("mode=perFamily"),
                feature.materialSummary());
        assertTrue(feature.materialSummary().contains("biomeMaterials=true"),
                feature.materialSummary());
    }

    @Test
    @DisplayName("the plan-layer biomeMaterials switch is carried by the feature")
    void biomeMaterialsSwitchIsCarried() {
        assertTrue(LinePlaneFeature.materials(52, SPEC, true).biomeMaterials());
        assertFalse(LinePlaneFeature.materials(52, SPEC, false).biomeMaterials());
    }

    @Test
    @DisplayName("the backwards-compatible constructor is single material and keeps working")
    void legacyConstructorStillCompiles() {
        LinePlaneFeature feature = new LinePlaneFeature(52, Blocks.STONE.defaultBlockState());
        assertEquals(LinePlaneMaterials.Mode.SINGLE, feature.materialMode());
        assertEquals(1, feature.paletteSize());
        assertEquals(Blocks.STONE.defaultBlockState(), feature.fallbackMaterial());
        assertEquals("minecraft:stone", feature.materialId());
        assertTrue(feature.accentStates().isEmpty());
    }

    /** Every state must be a solid, occluding, block-entity-free full block (the M36.10 rule). */
    private static void assertUsable(List<BlockState> palette) {
        assertFalse(palette.isEmpty(), "an empty palette would generate an air-only geometry");
        for (BlockState state : palette) {
            assertFalse(state.isAir(), "air in the palette: " + state);
            assertTrue(state.getFluidState().isEmpty(), "fluid in the palette: " + state);
            assertTrue(state.canOcclude(), "non-occluding block in the palette: " + state);
            assertFalse(state.hasBlockEntity(), "block entity in the palette: " + state);
        }
    }
}
