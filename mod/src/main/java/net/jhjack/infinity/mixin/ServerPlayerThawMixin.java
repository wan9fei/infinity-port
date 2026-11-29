package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.GravityTickGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Runs the gravity-block thaw scan around a <b>player-caused</b> block change (M36.8).
 *
 * <h2>Why a player-action hook and not {@code Level#setBlock}</h2>
 *
 * <p>{@code Level#setBlock} is used by world generation spilling into a live chunk, by
 * {@code LegacySurfaceRepair}, by the arrival platform builder and by every player edit. The thaw
 * must run only for the last one: running it for a generation/repair write would re-schedule exactly
 * the gravity blocks the freeze removed, which is the M36.7 avalanche again. The two interactions a
 * player has with a block are exactly the two methods hooked here:
 *
 * <ul>
 *   <li>{@code destroyBlock(BlockPos)} - both survival mining and creative "insta mine" funnel
 *       through it ({@code handleBlockBreakAction} -&gt; {@code destroyAndAck} -&gt; here);</li>
 *   <li>{@code useItemOn(ServerPlayer, Level, ItemStack, InteractionHand, BlockHitResult)} - every
 *       "use item on a block" interaction, i.e. block placement (including falling blocks held in
 *       hand), flint and steel, hoe, bone meal, buckets on a block, brushing;</li>
 *   <li>{@code useItem(...)} - item use in the air; a bucket emptied into the world comes through
 *       here or {@code useItemOn}, so the scan is run around the player's own position.</li>
 * </ul>
 *
 * <p>The scan itself is {@link GravityTickGuard#thawAround}: bounded by
 * {@code (2r+1)^3} positions (343 at the default {@code gravityThawRadius=3}), only in a random
 * dimension, only when the freeze switch is on. It replaces the frozen state of the nearby gravity
 * blocks with an ordinary live-level scheduled tick, which is what makes the vanilla "place one block
 * and the sand column collapses, leaving a canyon" behaviour observable again after generation froze
 * every column.
 *
 * <p>Compatibility: vanilla's own {@code Level#setBlock} shape update already reaches the six
 * directly adjacent blocks and schedules their ticks; this hook only widens the wake to the configured
 * radius. A radius of {@code 0} therefore means "vanilla wake only" (see
 * {@code gravityThawRadius}).
 */
@Mixin(ServerPlayerGameMode.class)
public abstract class ServerPlayerThawMixin {

    @Shadow
    protected ServerLevel level;

    /**
     * {@code destroyBlock} returns whether the block was actually removed; a failed destroy (wrong
     * tool, spawn protection, protected block) must not wake anything.
     */
    @Inject(method = "destroyBlock", at = @At("RETURN"), require = 1)
    private void infinity$thawAfterDestroy(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            GravityTickGuard.thawAround(this.level, pos);
        }
    }

    /** Any successful (or attempted) use on a block can have placed/removed one; the centre is the click. */
    @Inject(method = "useItemOn", at = @At("RETURN"), require = 1)
    private void infinity$thawAfterUseItemOn(ServerPlayer player, Level level, ItemStack itemStack,
                                             InteractionHand hand, BlockHitResult hitResult,
                                             CallbackInfoReturnable<InteractionResult> cir) {
        if (level instanceof ServerLevel serverLevel) {
            GravityTickGuard.thawAround(serverLevel, hitResult.getBlockPos());
        }
    }

    /** Item use in the air (bucket on water, etc.): wake the area around the player. */
    @Inject(method = "useItem", at = @At("RETURN"), require = 1)
    private void infinity$thawAfterUseItem(ServerPlayer player, Level level, ItemStack itemStack,
                                           InteractionHand hand,
                                           CallbackInfoReturnable<InteractionResult> cir) {
        if (level instanceof ServerLevel serverLevel) {
            GravityTickGuard.thawAround(serverLevel, player.blockPosition());
        }
    }
}
