package net.jhjack.infinity.worldgen.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * M36.10: a shape material that carries a block entity falls back to an opaque full block.
 *
 * <p>Regression guard for the 2026-11-22 live server, where a dense shape of bells left 996,781
 * {@code BellBlockEntity} instances (and 158,932 beehives / 33,166 jukeboxes / 32,768 enchanting
 * tables) in loaded chunks and {@code Level#tickBlockEntities} walked them every tick.
 */
class ShapeMaterialBlockEntityFallbackTest {

    @Test
    void workstationsAndWaterloggedBlockEntitiesCannotFillTerrain() {
        for (var block : new net.minecraft.world.level.block.Block[]{
                Blocks.FLETCHING_TABLE, Blocks.CARTOGRAPHY_TABLE, Blocks.LOOM, Blocks.SMITHING_TABLE,
                Blocks.CAULDRON, Blocks.CONDUIT, Blocks.CALIBRATED_SCULK_SENSOR, Blocks.PALE_OAK_HANGING_SIGN}) {
            var state = block.defaultBlockState();
            var fallback = ShapeMaterial.terrainOrGlassFallback(state);
            assertNotEquals(state, fallback, block.toString());
            assertFalse(fallback.hasBlockEntity());
            assertFalse(net.minecraft.world.entity.ai.village.poi.PoiTypes.hasPoi(fallback));
            assertSame(fallback, ShapeMaterial.solidFallback(state));
            assertSame(fallback, ShapeMaterial.foliageFallback(state));
        }
        assertTrue(net.minecraft.world.entity.ai.village.poi.PoiTypes.hasPoi(
                Blocks.FLETCHING_TABLE.defaultBlockState()));
    }

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void blockEntityMaterialsBecomePlainFullBlocks() {
        BlockState bell = Blocks.BELL.defaultBlockState();
        assertTrue(bell.hasBlockEntity(), "the test needs a block-entity block");

        BlockState fallback = ShapeMaterial.solidFallback(bell);

        assertNotEquals(Blocks.BELL, fallback.getBlock(), "a bell must not stay a block entity");
        assertFalse(fallback.hasBlockEntity(), "the fallback must not carry a block entity");
        assertTrue(fallback.canOcclude(), "the fallback must be an opaque full block");
        assertTrue(fallback.getFluidState().isEmpty(), "the fallback must not be a fluid");
    }

    @Test
    void enchantingTablesAndJukeboxesAlsoFallBack() {
        for (BlockState state : new BlockState[]{
                Blocks.ENCHANTING_TABLE.defaultBlockState(),
                Blocks.JUKEBOX.defaultBlockState(),
                Blocks.BEEHIVE.defaultBlockState(),
                Blocks.CHEST.defaultBlockState()}) {
            BlockState fallback = ShapeMaterial.solidFallback(state);
            assertFalse(fallback.hasBlockEntity(),
                    state.getBlock() + " must not stay a block entity");
            assertTrue(fallback.canOcclude(), state.getBlock() + " fallback must occlude");
        }
    }

    @Test
    void ordinaryOpaqueAndFluidStatesAreUnchanged() {
        BlockState stone = Blocks.STONE.defaultBlockState();
        assertSame(stone, ShapeMaterial.solidFallback(stone), "stone is already cheap");

        BlockState water = Blocks.WATER.defaultBlockState();
        assertSame(water, ShapeMaterial.solidFallback(water), "fluids keep their own culling");

        BlockState air = Blocks.AIR.defaultBlockState();
        assertSame(air, ShapeMaterial.solidFallback(air), "air is a deliberate carve");
    }

    @Test
    void modelHeavyBlocksStillFallBack() {
        BlockState pane = Blocks.GLASS_PANE.defaultBlockState();
        assertFalse(ShapeMaterial.solidFallback(pane).getBlock() == Blocks.GLASS_PANE,
                "the existing model-heavy fallback must keep working");
    }

    @Test
    void theSwitchDefaultsOn() {
        assertTrue(net.jhjack.infinity.InfinityConfig.shapeBlockEntityFallback(),
                "shapeBlockEntityFallback must default to true");
        assertTrue(net.jhjack.infinity.InfinityConfig.cactusIgnoresSupportChecks(),
                "cactusIgnoresSupportChecks must default to true");
        assertTrue(net.jhjack.infinity.InfinityConfig.idleRandomDimensionFreeze(),
                "idleRandomDimensionFreeze must default to true");
        assertTrue(net.jhjack.infinity.InfinityConfig.cleanupQuarantinedItems(),
                "cleanupQuarantinedItems must default to true");
    }
}
