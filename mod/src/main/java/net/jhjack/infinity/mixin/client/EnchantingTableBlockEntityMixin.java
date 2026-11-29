package net.jhjack.infinity.mixin.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.client.EnchantTableBookBudget;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.EnchantingTableBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Skips the enchanting table's per-tick book animation for tables whose book is not rendered
 * (client only): "distance &gt; radius -&gt; no page-flip animation".
 *
 * <h2>Why this is a separate hook</h2>
 *
 * <p>26.3 registers the book animation ticker <b>only on the client</b>:
 *
 * <pre>
 * EnchantingTableBlock#getTicker:
 *   return level.isClientSide()
 *       ? createTickerHelper(type, BlockEntityTypes.ENCHANTING_TABLE,
 *                            EnchantingTableBlockEntity::bookAnimationTick)
 *       : null;
 * </pre>
 *
 * <p>so a dedicated server has no per-table animation cost, but a client level (integrated server,
 * or any multiplayer client) ticks one {@code TickingBlockEntity} per enchanting table. Each tick
 * calls {@code EnchantingTableBlockEntity#bookAnimationTick}, which starts with
 * {@code level.getNearestPlayer(centerX, centerY, centerZ, 3.0, false)}; that is an
 * {@code EntityGetter} default method which iterates every player of the level and computes a
 * bounding-box distance for each. With 32768 tables that is 32768 calls × 20 ticks/s, and it is
 * pure waste for tables whose book is outside the render radius anyway.
 *
 * <p>Cancelling at HEAD keeps the whole tick body skipped ({@code oOpen}/{@code flip} bookkeeping,
 * the {@code RANDOM} draws, the angle normalisation loops). When the player walks back into the
 * radius the animation resumes from its last state (the book may open/rotate from a stale angle for
 * one animation, which happens at the exact moment the book becomes visible again and is the
 * accepted trade-off of not ticking unrendered tables).
 *
 * <p>The handler is {@code static} because the target method is static; the descriptor is spelled
 * out so a change of the fourth parameter type cannot silently target the wrong method.
 */
@Environment(EnvType.CLIENT)
@Mixin(EnchantingTableBlockEntity.class)
public abstract class EnchantingTableBlockEntityMixin {

    /** {@code bookAnimationTick(Level, BlockPos, BlockState, EnchantingTableBlockEntity)}. */
    private static final String BOOK_ANIMATION_TICK =
            "bookAnimationTick(Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/block/entity/EnchantingTableBlockEntity;)V";

    @Inject(method = BOOK_ANIMATION_TICK, at = @At("HEAD"), cancellable = true)
    private static void infinity$skipDistantBookAnimation(Level level, BlockPos pos, BlockState state,
                                                          EnchantingTableBlockEntity entity,
                                                          CallbackInfo ci) {
        if (EnchantTableBookBudget.skipAnimationTick(pos)) {
            ci.cancel();
        }
    }
}
