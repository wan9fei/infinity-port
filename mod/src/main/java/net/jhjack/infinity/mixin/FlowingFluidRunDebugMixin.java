package net.jhjack.infinity.mixin;

import java.util.concurrent.atomic.AtomicInteger;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.server.RandomDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Diagnostic only: logs the first source blocks whose fluid tick runs in a random dimension.
 *
 * <p>Enabled with {@code -Dinfinity.debug.fluidRuns=true}. A tick on a <b>source</b> is the start of
 * a flow or a cascade; logging its position together with the cheap "enclosed single source" test
 * shows whether the remaining water activity comes from the preserved cave springs or from a
 * scheduler the generation filters missed. Used by the M27 investigation into dim_74, whose water
 * flood was not reduced by the first two filters.
 */
@Mixin(FlowingFluid.class)
public abstract class FlowingFluidRunDebugMixin {

    private static final String TICK =
            "tick(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/material/FluidState;)V";

    private static final boolean DEBUG = Boolean.getBoolean("infinity.debug.fluidRuns");
    private static final AtomicInteger LOGGED = new AtomicInteger();

    @Inject(method = TICK, at = @At("HEAD"))
    private void infinity$logSourceTick(ServerLevel level, BlockPos pos, BlockState state,
                                        FluidState fluidState, CallbackInfo ci) {
        if (!DEBUG || LOGGED.get() > 40 || !fluidState.isSource()) {
            return;
        }
        if (!RandomDimensions.isRandomDimension(level)) {
            return;
        }
        boolean ceiling = level.getBlockState(pos.above()).isSolid();
        boolean isolated = true;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if (level.getFluidState(pos.relative(direction)).getType()
                    .isSame(fluidState.getType())) {
                isolated = false;
                break;
            }
        }
        if (LOGGED.incrementAndGet() <= 40) {
            InfinityMod.LOGGER.info("[fluid-run] source {} at {} in {} ceiling={} isolated={}",
                    fluidState.getType(), pos, level.dimension().identifier(), ceiling, isolated);
        }
    }
}
