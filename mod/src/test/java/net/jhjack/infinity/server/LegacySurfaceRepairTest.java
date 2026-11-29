package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Decision half of the legacy-surface repair (M27.2 follow-up): which block states must be replaced
 * when an already-generated random-dimension chunk loads, and which must stay untouched.
 */
class LegacySurfaceRepairTest {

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
    void modelHeavySurfacesAreReplacedByAnOpaqueFullBlock() {
        for (BlockState state : new BlockState[] {
                Blocks.GLASS_PANE.defaultBlockState(),
                Blocks.FLOWER_POT.defaultBlockState(),
                Blocks.STONE_STAIRS.defaultBlockState(),
                Blocks.RED_NETHER_BRICK_WALL.defaultBlockState(),
                Blocks.OAK_FENCE.defaultBlockState(),
        }) {
            BlockState repaired = LegacySurfaceRepair.repairTarget(state);
            assertNotNull(repaired, "a model-heavy surface block must be repaired: " + state);
            assertFalse(net.jhjack.infinity.worldgen.shape.ShapeMaterial.isModelHeavy(repaired),
                    "the repair target must not itself be model-heavy: " + repaired);
        }
    }

    @Test
    void normalGroundBuildsAndFluidsAreUntouched() {
        assertNull(LegacySurfaceRepair.repairTarget(Blocks.STONE.defaultBlockState()));
        assertNull(LegacySurfaceRepair.repairTarget(Blocks.GRASS_BLOCK.defaultBlockState()));
        assertNull(LegacySurfaceRepair.repairTarget(Blocks.SNOW_BLOCK.defaultBlockState()));
        assertNull(LegacySurfaceRepair.repairTarget(Blocks.AIR.defaultBlockState()));
        assertNull(LegacySurfaceRepair.repairTarget(Blocks.WATER.defaultBlockState()));
        assertNull(LegacySurfaceRepair.repairTarget(Blocks.LAVA.defaultBlockState()));
    }

    @Test
    void blockEntityBlocksAreNeverRepaired() {
        // A sign is model-heavy but carries a block entity; rewriting it would leave a stale DUMMY
        // block entity in the saved chunk, so it is deliberately skipped.
        assertNull(LegacySurfaceRepair.repairTarget(Blocks.OAK_SIGN.defaultBlockState()));
        assertTrue(Blocks.OAK_SIGN.defaultBlockState().hasBlockEntity());
    }
}
