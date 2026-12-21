package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.ScheduledTick;
import net.minecraft.world.ticks.TickPriority;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class GeneratedBlockTickTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void playerCanRescheduleASavedFallingBlockAfterFreeze() {
        var pos = new BlockPos(14, 75, -17);
        var saved = List.of(new SavedTick<>(Blocks.SAND, pos, 2, TickPriority.NORMAL),
                new SavedTick<>(Blocks.REPEATER, pos.above(), 7, TickPriority.HIGH));
        var queue = GravityTickGuard.rebuiltBlockTicks(GravityTickContainer.filter(saved));
        queue.unpack(30);
        assertEquals(1, queue.count());
        assertFalse(queue.hasScheduledTick(pos, Blocks.SAND));
        assertTrue(queue.hasScheduledTick(pos.above(), Blocks.REPEATER));
        queue.schedule(new ScheduledTick<>(Blocks.SAND, pos, 32, 4));
        assertEquals(2, queue.count());
        assertEquals(Blocks.SAND, queue.poll().type());
        var retained = queue.poll();
        assertEquals(Blocks.REPEATER, retained.type());
        assertEquals(37, retained.triggerTick());
        assertEquals(TickPriority.HIGH, retained.priority());
        assertEquals(2, saved.size());
    }

    @Test
    void trialScansAreInertInEveryStateAndNoContainerIsAffected() {
        for (var trial : new Block[]{Blocks.TRIAL_SPAWNER, Blocks.VAULT}) {
            for (var state : trial.getStateDefinition().getPossibleStates()) {
                assertTrue(WorldgenUpdateFreeze.inertTrialBlock(state), state.toString());
            }
        }
        for (var other : new Block[]{Blocks.CHEST, Blocks.FURNACE, Blocks.SPAWNER,
                Blocks.LECTERN, Blocks.CHISELED_BOOKSHELF, Blocks.TRAPPED_CHEST, Blocks.STONE}) {
            assertFalse(WorldgenUpdateFreeze.inertTrialBlock(other.defaultBlockState()));
        }
    }

    @Test
    void targetOnlyTheEmptyLakeCallbackInRandomDimensions() {
        assertTrue(GravityTickGuard.isEmptyLakeTick(true, Blocks.CAVE_AIR));
        assertFalse(GravityTickGuard.isEmptyLakeTick(false, Blocks.CAVE_AIR));
        for (Block other : new Block[]{Blocks.OAK_LEAVES, Blocks.AIR, Blocks.VOID_AIR,
                Blocks.WATER, Blocks.LAVA, Blocks.REDSTONE_TORCH, Blocks.SAND}) {
            assertFalse(GravityTickGuard.isEmptyLakeTick(true, other));
        }
    }
}
