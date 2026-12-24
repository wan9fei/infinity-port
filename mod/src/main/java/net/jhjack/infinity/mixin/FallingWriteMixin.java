package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.jhjack.infinity.server.GravityWake;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Preserve all vanilla block writes and their non-gravity notifications. */
@Mixin(FallingBlockEntity.class)
abstract class FallingWriteMixin {
    @WrapOperation(method = "fall", require = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlockAndUpdate("
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private static boolean infinity$depart(Level level, BlockPos pos, BlockState state, Operation<Boolean> write) {
        return GravityWake.update(level, pos, true, () -> write.call(level, pos, state));
    }

    @WrapOperation(method = "tick", require = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlockAndUpdate("
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean infinity$land(Level level, BlockPos pos, BlockState state, Operation<Boolean> write) {
        return GravityWake.update(level, pos, false, () -> write.call(level, pos, state));
    }
}
