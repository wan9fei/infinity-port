package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.jhjack.infinity.server.GravityWake;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BrushableBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Brushable sand has its own scheduler. Only filter the redundant gravity schedule,
 * leaving onPlace, brushing, powder hydration and the rest of updateShape alone.
 */
@Mixin({FallingBlock.class, BrushableBlock.class})
abstract class GravityShapeMixin {
    @WrapWithCondition(method = "updateShape", require = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/ScheduledTickAccess;scheduleTick("
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;I)V"))
    private boolean infinity$allowGravityWake(ScheduledTickAccess ticks, BlockPos target, Block block, int delay,
            BlockState state, LevelReader level, ScheduledTickAccess scheduler, BlockPos pos, Direction direction,
            BlockPos neighbourPos, BlockState neighbourState, RandomSource random) {
        return GravityWake.allow(level, neighbourPos, direction);
    }
}
