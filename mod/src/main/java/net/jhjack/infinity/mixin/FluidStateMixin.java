package net.jhjack.infinity.mixin;

import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.server.PostProcessGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cancels a direct {@code FluidState#tick} that {@code LevelChunk#postProcessGeneration} performs on
 * a random dimension's promo-time post-process position.
 *
 * <p>This is the vanilla path: no other mod replaced the call, so {@code postProcessGeneration} calls
 * {@code fluidState.tick(level, pos, state)} itself. {@link PostProcessGuard} says whether the call is
 * inside that method for the same level; outside the scope every normal fluid tick and every cave
 * spring tick is untouched.
 *
 * <p>The C2ME path never reaches this method: C2ME's {@code fluid_postprocessing} redirect turns the
 * same call into {@code ServerLevel#scheduleTick(pos, fluid, 1)}, which is dropped by the schedule
 * filter in {@link FluidTickDebugMixin}. Keeping the two paths separate is what makes the mod
 * compatible with C2ME - the previous single {@code @Redirect} on the call site could not coexist
 * with C2ME's redirect and crashed at bootstrap.
 */
@Mixin(FluidState.class)
public abstract class FluidStateMixin {

    /** {@code public void tick(ServerLevel, BlockPos, BlockState)}. */
    private static final String TICK =
            "tick(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;)V";

    @Inject(method = TICK, at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$skipPostProcessFluidTick(ServerLevel level, BlockPos pos,
                                                   BlockState blockState, CallbackInfo ci) {
        if (InfinityConfig.worldgenSilentFluidTicks() && PostProcessGuard.active(level)) {
            ci.cancel();
            return;
        }
        // M38: generated water/lava of a random dimension does not spread while nobody is near. The
        // 2026-11-23 stress test found water still flowing in generated dimensions even though the
        // generation-time fluid filter was on, i.e. a live-level path scheduled the tick outside the
        // generation scope. This is the positional backstop on the same funnel.
        if (net.jhjack.infinity.server.WorldgenUpdateFreeze.freezeFluid(level, pos)) {
            ci.cancel();
        }
    }
}
