package net.jhjack.infinity.server;

import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/** TreeFeature computes leaf distances before its edge pass schedules the same work again. */
final class GeneratedLeafDistance {
    private static final Direction[] SIDES = Direction.values();

    private GeneratedLeafDistance() {}

    static boolean alreadyCurrent(WorldGenRegion region, BlockPos pos, Block type) {
        if (!(type instanceof LeavesBlock) || !insideChunk(pos)
                || !"minecraft".equals(BuiltInRegistries.BLOCK.getKey(type).getNamespace())
                || pos.getY() <= region.getMinY() || pos.getY() >= region.getMaxY()) return false;
        // Never read a neighbouring chunk, query players or acquire tickets from a generator thread.
        var chunk = region.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        var state = chunk.getBlockState(pos);
        return state.is(type) && stable(state, pos, chunk::getBlockState);
    }

    static boolean insideChunk(BlockPos pos) {
        int x = pos.getX() & 15, z = pos.getZ() & 15;
        return x > 0 && x < 15 && z > 0 && z < 15;
    }

    static boolean stable(BlockState state, BlockPos pos, Function<BlockPos, BlockState> get) {
        if (!state.hasProperty(LeavesBlock.DISTANCE)) return false;
        int distance = state.getValue(LeavesBlock.DISTANCE);
        int expected = LeavesBlock.DECAY_DISTANCE;
        var cursor = new BlockPos.MutableBlockPos();
        for (Direction direction : SIDES) {
            var neighbor = get.apply(cursor.setWithOffset(pos, direction));
            int d = LeavesBlock.getOptionalDistanceAt(neighbor).orElse(LeavesBlock.DECAY_DISTANCE);
            expected = Math.min(expected, d + 1);
            if (expected < distance) return false;
            if (expected == 1) break;
        }
        return distance == expected;
    }
}
