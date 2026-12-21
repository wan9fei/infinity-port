package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.FireSpreadBudget;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FireBlock.class)
public abstract class FireSpreadMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$staggerSpread(BlockState state, ServerLevel level, BlockPos pos,
                                         RandomSource random, CallbackInfo ci) {
        int delay = FireSpreadBudget.delayFor(level, pos);
        if (delay > 0) {
            level.scheduleTick(pos, state.getBlock(), delay);
            ci.cancel();
        }
    }
}
