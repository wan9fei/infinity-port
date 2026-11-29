package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.UnobservedDrops;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Skips the item entity of a failed-support pop when no player of that dimension can observe it.
 *
 * <p>{@code Block#updateOrDestroy} routes an air result through {@code Level#destroyBlock(pos, true)},
 * which runs the loot table. A population of bamboo/cacti/saplings whose support a <b>generation</b>
 * write removed no longer exists (M27's {@code WorldGenRegionMixin} makes those writes silent), so the
 * remaining pops are player-caused or self-destruct-tick caused. Near a player they drop normally;
 * this injection only replaces the {@code destroyBlock} branch with the same {@code setBlock} the
 * non-air branch uses when {@link UnobservedDrops} says nobody is within range. The block still
 * disappears and still notifies neighbours.
 *
 * <p>Player mining is unaffected: it goes through {@code Level#destroyBlock(pos, false, player)} and
 * {@code Block#playerDestroy}, never through {@code updateOrDestroy}.
 */
@Mixin(Block.class)
public abstract class BlockUpdateOrDestroyMixin {

    /** {@code public static void updateOrDestroy(BlockState, BlockState, LevelAccessor, BlockPos, int, int)}. */
    private static final String UPDATE_OR_DESTROY =
            "updateOrDestroy(Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/LevelAccessor;"
                    + "Lnet/minecraft/core/BlockPos;II)V";

    @Inject(method = UPDATE_OR_DESTROY, at = @At("HEAD"), cancellable = true, require = 1)
    private static void infinity$unobservedPop(BlockState oldState, BlockState newState,
                                               LevelAccessor level, BlockPos pos, int flags,
                                               int recursionLeft, CallbackInfo ci) {
        if (!newState.isAir() || level.isClientSide()
                || !UnobservedDrops.shouldSuppress(level, pos)) {
            return;
        }
        // Same result as the wood branch of updateOrDestroy, without destroyBlock()'s loot table.
        level.setBlock(pos, newState, flags & ~32, recursionLeft);
        ci.cancel();
    }
}
