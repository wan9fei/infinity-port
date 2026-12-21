package net.jhjack.infinity.worldgen.random;

import net.jhjack.infinity.worldgen.SpawnFinder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;

/** A single safe foothold made from an actual block in the hanging terrain above the player. */
public final class InvertedSamplePlacement {
    private InvertedSamplePlacement() {}

    public static BlockPos arrival(ServerLevel level, int x, int z) {
        int bottom = level.getMinY();
        int top = level.getMaxY();
        var cursor = new BlockPos.MutableBlockPos();
        // An isolated entry block (including one left by an earlier visit) is not a ceiling.
        int roof = SampleDimensions.ceilingY(bottom, top, y ->
                !level.getBlockState(cursor.set(x, y, z)).isAir()
                && !level.getBlockState(cursor.set(x, y + 1, z)).isAir());
        int feet = SampleDimensions.platformY(bottom, top + 1, roof);
        var pos = new BlockPos(x, feet, z);
        if (SpawnFinder.isLandingSafe(level, pos)) return pos;
        BlockState material = null;
        for (int y = Math.max(roof, feet + 3); y <= top; y++) {
            var state = level.getBlockState(cursor.set(x, y, z));
            if (!steady(state, level, cursor)) continue;
            material = state;
            if (!state.is(Blocks.BEDROCK)) break;
        }
        if (material == null) {
            // A completely eroded column may have no terrain at all. Stay in the same loaded chunk.
            int minX = x & ~15, minZ = z & ~15;
            search: for (int dx = 0; dx < 16; dx += 3) for (int dz = 0; dz < 16; dz += 3) {
                for (int y = feet + 3; y <= top; y++) {
                    var state = level.getBlockState(cursor.set(minX + dx, y, minZ + dz));
                    if (steady(state, level, cursor)) {
                        material = state;
                        break search;
                    }
                }
            }
        }
        if (material == null) throw new IllegalStateException("No safe material in the inverted spawn chunk");
        // Do not propagate shape updates into an otherwise untouched terrain column.
        for (int dy = 0; dy < 3; dy++) {
            if (!level.getBlockState(pos.above(dy)).isAir()) level.setBlock(pos.above(dy), Blocks.AIR.defaultBlockState(), 2);
        }
        level.setBlock(pos.below(), material, 2);
        if (!SpawnFinder.isLandingSafe(level, pos)) throw new IllegalStateException("Unsafe foothold at " + pos);
        return pos;
    }

    private static boolean steady(BlockState state, ServerLevel level, BlockPos pos) {
        return !state.hasBlockEntity() && !(state.getBlock() instanceof FallingBlock)
                && !SpawnFinder.isHazard(state) && !SpawnFinder.isBrittleFloor(state)
                && SpawnFinder.isRealFloor(state, level, pos) && state.isCollisionShapeFullBlock(level, pos);
    }
}
