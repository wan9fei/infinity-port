package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.UnobservedDrops;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Skips the item entity of a block that destroys itself through {@code Level#destroyBlock(pos, true)}
 * when no player of that dimension can observe it.
 *
 * <p>Examples are {@code BambooStalkBlock#tick} and {@code CactusBlock#tick} failing their
 * {@code canSurvive} check. Near a player those still drop their item; this injection re-runs the
 * call with {@code drop = false} only when {@link UnobservedDrops} says the position is outside every
 * player's range. The block still disappears, still plays its effects and still updates its
 * neighbours. Explosions do their own loot handling and do not pass through this branch; player
 * mining calls {@code destroyBlock(pos, false, player)} and is untouched.
 */
@Mixin(Level.class)
public abstract class LevelDestroyBlockMixin {

    /** {@code public boolean destroyBlock(BlockPos, boolean, Entity, int)}. */
    private static final String DESTROY_BLOCK =
            "destroyBlock(Lnet/minecraft/core/BlockPos;Z"
                    + "Lnet/minecraft/world/entity/Entity;I)Z";

    @Inject(method = DESTROY_BLOCK, at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$unobservedSelfDestructDrops(BlockPos pos, boolean drop, Entity entity,
                                                     int recursionLeft,
                                                     CallbackInfoReturnable<Boolean> cir) {
        if (!drop || !((Object) this instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!UnobservedDrops.shouldSuppress(serverLevel, pos)) {
            return;
        }
        // Same removal, same effects, same neighbour updates - only the loot table is skipped.
        cir.setReturnValue(((Level) (Object) this).destroyBlock(pos, false, entity, recursionLeft));
    }
}
