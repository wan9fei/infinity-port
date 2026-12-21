package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.WorldgenUpdateFreeze;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.ChangeOverTimeBlock;
import net.minecraft.world.level.block.WeatheringCopper;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only pay for the player check after the vanilla probability roll, before the 4-block scan. */
@Mixin(ChangeOverTimeBlock.class)
public interface CopperWeatheringMixin {
    @Inject(method = "changeOverTime", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/block/ChangeOverTimeBlock;getNextState(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)Ljava/util/Optional;"),
            cancellable = true, require = 1)
    private void infinity$skipRemoteCopperScan(BlockState state, ServerLevel level, BlockPos pos,
            RandomSource random, CallbackInfo ci) {
        if (this instanceof WeatheringCopper && WorldgenUpdateFreeze.freezeCopper(level, pos)) ci.cancel();
    }
}
