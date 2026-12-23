package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TrialComparatorReadTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void coversBothProbeDistancesOnEveryFaceOfPositiveAndNegativeChunks() {
        for (var source : List.of(Blocks.TRIAL_SPAWNER, Blocks.VAULT)) {
            for (int x = -33; x <= 33; x++) {
                for (int z = -33; z <= 33; z++) {
                    var origin = new BlockPos(x, 64, z);
                    for (var dir : Direction.Plane.HORIZONTAL) {
                        for (int step = 1; step <= 2; step++) {
                            var target = origin.relative(dir, step);
                            boolean crossed = Math.floorDiv(x, 16) != Math.floorDiv(target.getX(), 16)
                                    || Math.floorDiv(z, 16) != Math.floorDiv(target.getZ(), 16);
                            assertEquals(crossed, WorldgenUpdateFreeze.trialScanCrossesChunk(source, origin, target));
                        }
                    }
                }
            }
        }
    }

    @Test
    void ordinaryComparatorSourcesStayVanillaAtTheBorder() {
        var edge = new BlockPos(-1, 45, 15);
        assertTrue(WorldgenUpdateFreeze.trialScanCrossesChunk(Blocks.VAULT, edge, edge.east()));
        for (var source : List.of(Blocks.CHEST, Blocks.HOPPER, Blocks.COMPOSTER, Blocks.SPAWNER,
                Blocks.REDSTONE_BLOCK, Blocks.COMPARATOR, Blocks.BARREL)) {
            assertFalse(WorldgenUpdateFreeze.trialScanCrossesChunk(source, edge, edge.east()));
            assertFalse(WorldgenUpdateFreeze.trialScanCrossesChunk(source, edge, edge.south(2)));
        }
    }
}
