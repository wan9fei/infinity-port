package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Contiguous sheets use occlusion-friendly cubes. Only single-depth flat windows get panes. */
final class MegastructureGlazing {
    private static final List<Block> FULL;
    private static final List<Block> FACADE;

    static {
        var blocks = new ArrayList<Block>();
        blocks.add(Blocks.GLASS);
        blocks.addAll(Blocks.STAINED_GLASS.asList());
        blocks.addAll(Blocks.COPPER_GRATE.asList());
        FULL = List.copyOf(blocks);

        blocks.add(Blocks.TINTED_GLASS);
        blocks.add(Blocks.ICE);
        blocks.add(Blocks.SLIME_BLOCK);
        blocks.add(Blocks.HONEY_BLOCK);
        blocks.add(Blocks.GLASS_PANE);
        blocks.addAll(Blocks.STAINED_GLASS_PANE.asList());
        blocks.add(Blocks.IRON_BARS);
        blocks.addAll(Blocks.COPPER_BARS.asList());
        FACADE = List.copyOf(blocks);
    }

    private MegastructureGlazing() {}

    static int fullCount() { return FULL.size(); }
    static int facadeCount() { return FACADE.size(); }
    static BlockState full(int index) { return FULL.get(index).defaultBlockState(); }

    // Terrain writes bypass vanilla placement. Extend a pane along the wall up to both block
    // boundaries, even when the other half of a window belongs to an unloaded chunk.
    static BlockState facade(int index, boolean eastWest) {
        var state = FACADE.get(index).defaultBlockState();
        if (!(state.getBlock() instanceof CrossCollisionBlock)) return state;
        return state.setValue(CrossCollisionBlock.WEST, eastWest)
                .setValue(CrossCollisionBlock.EAST, eastWest)
                .setValue(CrossCollisionBlock.NORTH, !eastWest)
                .setValue(CrossCollisionBlock.SOUTH, !eastWest);
    }
}
