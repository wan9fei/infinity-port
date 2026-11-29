package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.UnobservedDrops;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.WaterFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Skips the loot of a water-washed block when no player of that dimension can observe it.
 *
 * <h2>What changed since M16/M17</h2>
 *
 * <p>M27 no longer suppresses loot as a world rule: generation writes are silent, only single
 * enclosed cave sources are allowed to tick at generation time, and an ordinary player-caused flow
 * drops exactly what vanilla drops (a washed button still drops a button). What is left is the
 * unobservable part: a cave spring inside a forceloaded or spawn-loaded chunk with nobody within
 * {@link UnobservedDrops#DISTANCE} blocks can still wash a field of flower pots, and each pot would
 * spawn an item entity that despawns before any player can reach it. Those are the entities that
 * caused the M16 flood, so they are skipped. A player standing in the area is outside the
 * suppression and sees the vanilla drop.
 *
 * <p>Only the {@code dropResources} call is skipped; the water still replaces the block exactly as
 * vanilla ({@code spreadTo} continues with {@code setBlockAndUpdate}). Lava is untouched
 * ({@code LavaFluid#beforeDestroyingBlock} only plays the fizz sound).
 */
@Mixin(WaterFluid.class)
public abstract class WaterFluidMixin {

    /** {@code protected void beforeDestroyingBlock(LevelAccessor, BlockPos, BlockState)}. */
    private static final String BEFORE_DESTROYING_BLOCK =
            "beforeDestroyingBlock(Lnet/minecraft/world/level/LevelAccessor;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;)V";

    @Inject(method = BEFORE_DESTROYING_BLOCK, at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$unobservedWashDrops(LevelAccessor level, BlockPos pos, BlockState state,
                                              CallbackInfo ci) {
        if (UnobservedDrops.shouldSuppress(level, pos)) {
            // No dropResources(); the caller still replaces the block with water.
            ci.cancel();
        }
    }
}
