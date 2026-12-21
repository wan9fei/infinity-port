package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class GeneratedLeafDistanceTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void noNeighbourReadCanCrossTheContainingChunk() {
        for (int x = -32; x < 32; x++) for (int z = -32; z < 32; z++) {
            var pos = new BlockPos(x, 70, z);
            boolean safe = true;
            for (Direction direction : Direction.values()) {
                var adjacent = pos.relative(direction);
                safe &= (x >> 4) == (adjacent.getX() >> 4) && (z >> 4) == (adjacent.getZ() >> 4);
            }
            assertEquals(safe, GeneratedLeafDistance.insideChunk(pos));
        }
    }

    @Test
    void bothShorterAndLongerDistancesStillGetATick() {
        var pos = new BlockPos(8, 98, 8);
        var air = Blocks.AIR.defaultBlockState();
        var persistent = Blocks.CHERRY_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        var leaf = Blocks.MANGROVE_LEAVES.defaultBlockState().setValue(LeavesBlock.WATERLOGGED, true);
        assertFalse(GeneratedLeafDistance.stable(air, pos, p -> air));
        for (Direction direction : Direction.values()) {
            var where = pos.relative(direction);
            for (int d = 1; d <= 7; d++) for (int target = 1; target <= 7; target++) {
                var neighbour = leaf.setValue(LeavesBlock.DISTANCE, d);
                var current = persistent.setValue(LeavesBlock.DISTANCE, target);
                assertEquals(target == Math.min(d + 1, 7), GeneratedLeafDistance.stable(
                        current, pos, p -> p.equals(where) ? neighbour : air));
            }
        }
        assertFalse(GeneratedLeafDistance.stable(leaf.setValue(LeavesBlock.DISTANCE, 6), pos, p -> air));
        assertTrue(GeneratedLeafDistance.stable(leaf.setValue(LeavesBlock.DISTANCE, 7), pos, p -> air));
    }
}
