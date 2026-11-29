package net.jhjack.infinity.mixin;

import net.jhjack.infinity.core.DimensionIds;
import net.jhjack.infinity.portal.ReturnPortal;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.portal.TeleportTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes a plain nether portal inside a generated dimension lead back to the overworld.
 *
 * <h2>20w14</h2>
 * {@code Entity#handleNetherPortal} (reference source, {@code world/entity/Entity.java} lines
 * 1721-1731):
 * <pre>
 * if (this.portalDimension != 0) { changeDimension(registry.get(portalDimension)); }
 * else {
 *    boolean flag = Registry.DIMENSION_TYPE.getKey(level.dimension.getType()).getNamespace().equals("_generated");
 *    if (flag) changeDimension(DimensionType.OVERWORLD);
 *    else changeDimension(dimensionType == NETHER ? OVERWORLD : NETHER);
 * }
 * </pre>
 * A portal in a {@code _generated} dimension therefore returns the player to the overworld at the
 * same x/z (the coordinate scaling only applies to the overworld/nether pair).
 *
 * <h2>26.3</h2>
 * {@code NetherPortalBlock#getPortalDestination} collapsed that into
 * {@code level.dimension() == NETHER ? OVERWORLD : NETHER}, so a portal in an
 * {@code infinity:dim_<id>} level would send the player to the nether — with the custom
 * dimension's coordinates unchanged, i.e. thousands of blocks away from their overworld portal.
 * This mixin restores the 20w14 answer before the vanilla branch runs.
 *
 * <p>{@link ReturnPortal#toOverworld} also finds or builds the overworld-side portal, so the
 * round trip keeps working in both directions.
 */
@Mixin(NetherPortalBlock.class)
public abstract class NetherPortalBlockDestinationMixin {

    @Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
    private void infinity$returnToOverworld(ServerLevel level, Entity entity, BlockPos pos,
                                            CallbackInfoReturnable<TeleportTransition> cir) {
        if (level == null || DimensionIds.of(level.dimension()) == null) {
            return;
        }
        TeleportTransition transition = ReturnPortal.toOverworld(level, entity, pos);
        // null is a valid answer ("do not teleport this tick", e.g. a spectator without a portal);
        // it must still cancel, otherwise vanilla would send the entity to the nether.
        cir.setReturnValue(transition);
    }
}
