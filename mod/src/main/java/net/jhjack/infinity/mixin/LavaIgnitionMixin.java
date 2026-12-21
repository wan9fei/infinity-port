package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.FireSpreadBudget;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.LavaFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LavaFluid.class)
public abstract class LavaIgnitionMixin {
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$preventDistantIgnition(ServerLevel level, BlockPos pos, FluidState state,
                                                  RandomSource random, CallbackInfo ci) {
        if (FireSpreadBudget.skipLavaIgnition(level, pos)) ci.cancel();
    }
}
