package net.jhjack.infinity.mixin;

import net.jhjack.infinity.portal.PortalLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts book items entering a Nether Portal, exactly where 20w14✗ patched
 * {@code PortalBlock#entityInside}.
 *
 * <p>26.3 renamed {@code PortalBlock} to {@link NetherPortalBlock}; the injected method and its
 * signature are unchanged. On a non-empty book the whole connected portal plane is rewritten to
 * {@code infinity:neither_portal} with the hashed dimension id stored in each block entity, and the
 * item entity is consumed.
 */
@Mixin(NetherPortalBlock.class)
public abstract class PortalBlockMixin {

    @Inject(method = "entityInside", at = @At("HEAD"), cancellable = true)
    private void infinity$bookToPortal(BlockState state, Level level, BlockPos pos, Entity entity,
                                       InsideBlockEffectApplier effectApplier, boolean isPrecise,
                                       CallbackInfo ci) {
        if (level.isClientSide() || !(entity instanceof ItemEntity item)) {
            return;
        }
        if (!PortalLogic.isBook(item.getItem())) {
            return;
        }
        // Empty text is not converted (and is left to vanilla, like the original's early return).
        if (PortalLogic.joinPages(item.getItem()).isEmpty()) {
            return;
        }
        if (PortalLogic.tryConvert(item, (ServerLevel) level, pos, state)) {
            ci.cancel();
        }
    }
}
