package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.WorldgenUpdateFreeze;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.CoralBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The solid block only schedules dry-out and then returns the unchanged state. */
@Mixin(CoralBlock.class)
public abstract class CoralBlockMixin {
    @Inject(method = "updateShape", at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$avoidDistantDryCheck(BlockState state, LevelReader level, ScheduledTickAccess access,
                                               BlockPos pos, Direction side, BlockPos neighbor,
                                               BlockState adjacent, RandomSource random,
                                               CallbackInfoReturnable<BlockState> cir) {
        if (WorldgenUpdateFreeze.freezeCoral(level, pos)) cir.setReturnValue(state);
    }
}
