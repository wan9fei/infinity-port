package net.jhjack.infinity.content;

import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Exposes {@link StairBlock}'s protected constructor so {@link ModBlocks} can create
 * {@code infinity:netherite_stairs} outside of {@code net.minecraft.world.level.block}.
 */
public class ModStairBlock extends StairBlock {

    public ModStairBlock(BlockState baseState, BlockBehaviour.Properties properties) {
        super(baseState, properties);
    }
}
