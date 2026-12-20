package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.WorldgenUpdateFreeze;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.SpreadingSnowyBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A random dimension can use mycelium or grass as its entire stone layer.
 * Buried blocks then spend every random tick converting to dirt and notifying
 * six neighbours. Keep only the unobserved interior of a solid layer static.
 * Surface spread and all random ticks near a player stay vanilla.
 */
@Mixin(SpreadingSnowyBlock.class)
public abstract class SpreadingSnowyBlockMixin {
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$preserveBuriedGround(BlockState state, ServerLevel level, BlockPos pos,
                                              RandomSource random, CallbackInfo ci) {
        if (WorldgenUpdateFreeze.unobserved(level, pos)
                && level.getBlockState(pos.above()).is(state.getBlock())) {
            ci.cancel();
        }
    }
}
