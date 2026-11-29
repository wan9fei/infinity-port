package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.feature.BlockColumnFeature;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import org.junit.jupiter.api.Test;

/**
 * The detection half of the M17 column cap: a column built from a model-heavy material must be
 * recognised, a stone/wool column must not, and non-column features must be ignored.
 */
class DrawContextModelHeavyColumnTest {

    private static BlockColumnFeature column(net.minecraft.world.level.block.state.BlockState state) {
        return new BlockColumnFeature(
                List.of(BlockColumnFeature.layer(ConstantInt.of(2), new SimpleStateProvider(state))),
                Direction.UP,
                BlockPredicate.replaceable(),
                false);
    }

    @Test
    void paneWallAndPotColumnsAreModelHeavy() {
        assertTrue(DrawContext.isModelHeavyColumn(column(Blocks.GLASS_PANE.defaultBlockState())));
        assertTrue(DrawContext.isModelHeavyColumn(column(Blocks.RED_NETHER_BRICK_WALL.defaultBlockState())));
        assertTrue(DrawContext.isModelHeavyColumn(column(Blocks.FLOWER_POT.defaultBlockState())));
        assertTrue(DrawContext.isModelHeavyColumn(column(Blocks.STONE_STAIRS.defaultBlockState())));
    }

    @Test
    void fullBlockColumnsAreNotModelHeavy() {
        assertFalse(DrawContext.isModelHeavyColumn(column(Blocks.STONE.defaultBlockState())));
        assertFalse(DrawContext.isModelHeavyColumn(column(Blocks.DIRT.defaultBlockState())));
        assertFalse(DrawContext.isModelHeavyColumn(new net.minecraft.world.level.levelgen.feature.NoOpFeature()));
    }
}
