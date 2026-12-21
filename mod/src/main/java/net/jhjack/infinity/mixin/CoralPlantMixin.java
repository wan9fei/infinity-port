package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.WorldgenUpdateFreeze;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.BaseCoralPlantTypeBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Skip only the dry-out request. Plant support and waterlogging are independent. */
@Mixin(BaseCoralPlantTypeBlock.class)
public abstract class CoralPlantMixin {
    @Inject(method = "tryScheduleDieTick", at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$avoidDistantPlantDryCheck(BlockState state, BlockGetter level, ScheduledTickAccess access,
                                                   RandomSource random, BlockPos pos, CallbackInfo ci) {
        if (WorldgenUpdateFreeze.freezeCoral(level, pos)) ci.cancel();
    }
}
