package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.WorldgenUpdateFreeze;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.redstone.Orientation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A generated sheet of unsupported repeaters can destroy itself out to the edge of
 * the world, synchronously requesting the next chunk on each crossing. The normal
 * shape freeze does not see DiodeBlock's direct neighborChanged removal. Apply the
 * same observation boundary here, without suppressing supported circuits.
 */
@Mixin(DiodeBlock.class)
public abstract class DiodeBlockMixin {
    @Inject(method = "neighborChanged", at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$keepDistantDiode(BlockState state, Level level, BlockPos pos, Block source,
                                           Orientation orientation, boolean moving, CallbackInfo ci) {
        if (level instanceof ServerLevel server && WorldgenUpdateFreeze.unobserved(server, pos)
                && !state.canSurvive(level, pos)) {
            ci.cancel();
        }
    }
}
