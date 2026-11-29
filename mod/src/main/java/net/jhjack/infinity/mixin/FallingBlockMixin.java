package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.FallingBlockGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Last-resort cap on falling-block starts per tick in a random dimension (M36.7).
 *
 * <p>Cancelling {@link FallingBlock#tick} before it calls {@code FallingBlockEntity.fall} is the
 * cheapest safe point: {@code fall} would first replace the block with air and then add an entity,
 * so cancelling later would have to undo both, and returning {@code null} from {@code fall} would
 * break {@code BrushableBlock} / {@code SpeleothemBlock}, which dereference the result. Leaving the
 * block untouched means <b>no entity is ever created</b>, which is exactly the thing that killed the
 * server (28,559 of them, see {@link FallingBlockGuard}).
 *
 * <h2>M36.8: this is now only the backstop</h2>
 *
 * <p>The root fix is {@code GravityTickGuard}: generation-time, chunk-promotion and loaded
 * gravity-block ticks are dropped <b>at schedule time</b>, so a sand dimension generated here has no
 * falling tick at all (vanilla's floating-sand behaviour) and an already saved sand dimension cannot
 * replay its pending ticks. The budget below stays armed as the last-resort bound for the cases the
 * freeze cannot classify: a cascade a player genuinely started, a foreign mod scheduling ticks, or a
 * future vanilla path. It is strictly cheaper than the freeze (one increment per potential start) and
 * only fires when something is already about to fall. See
 * {@code docs/research/69-gravity-blocks-nc-update.md}.
 */
@Mixin(FallingBlock.class)
public abstract class FallingBlockMixin {

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void infinity$fallingBlockBudget(BlockState state, ServerLevel level, BlockPos pos,
                                              RandomSource random, CallbackInfo info) {
        if (FallingBlockGuard.overBudget(level)) {
            info.cancel();
            return;
        }
        // M38: positional backstop. The schedule-time freeze has three hooks and the 2026-11-23
        // stress test proved a fourth path exists (6,253 / 16,203 falling entities with
        // generation=204,000 dropped and loaded=0). FallingBlock#tick is the one funnel every path
        // goes through, so the decision is made here too: a block far from every player stays put.
        if (net.jhjack.infinity.server.GravityFreezeRadius.freeze(level, pos)) {
            info.cancel();
        }
    }
}
