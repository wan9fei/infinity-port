package net.jhjack.infinity.mixin;

import net.jhjack.infinity.core.DimensionIds;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lets fire ignite a nether portal inside a generated 20w14 dimension.
 *
 * <h2>The 20w14 rule</h2>
 * 20w14✗ patched {@code BaseFireBlock#onPlace} (reference source,
 * {@code world/level/block/BaseFireBlock.java}) to call the portal spawn attempt only for the
 * overworld, the nether and dimensions whose registry <b>namespace</b> is {@code _generated}:
 * <pre>
 * if (level.dimension.getType() != DimensionType.OVERWORLD
 *       &amp;&amp; level.dimension.getType() != DimensionType.NETHER
 *       &amp;&amp; !Registry.DIMENSION_TYPE.getKey(level.dimension.getType()).getNamespace().equals("_generated")
 *    || !NetherPortalBlock.a(level, blockpos, Blocks.NETHER_PORTAL)) { ... }
 * </pre>
 * Because the {@code ||} short-circuits, the {@code trySpawnPortal} call on the right is never
 * reached outside those dimensions. Every 20w14 dimension is a {@code _generated} dimension, so
 * flint and steel worked there and nowhere else.
 *
 * <h2>26.3</h2>
 * {@code BaseFireBlock#onPlace} now gates the same {@code PortalShape.findEmptyPortalShape} +
 * {@code createPortalBlocks} call behind the private {@code inPortalDimension(Level)}, which only
 * accepts {@code Level.OVERWORLD} and {@code Level.NETHER}. That single boolean is the direct
 * cause of "the portal cannot be lit in other dimensions". This mixin answers {@code true} for
 * every {@code infinity:dim_<id>} level, which is the 26.3 spelling of the {@code _generated}
 * namespace check.
 *
 * <p>It also covers {@code BaseFireBlock#canBePlacedAt} → {@code isPortal}, so flint and steel
 * reports a successful placement inside a frame instead of dropping the fire block.
 */
@Mixin(BaseFireBlock.class)
public abstract class BaseFireBlockMixin {

    @Inject(method = "inPortalDimension", at = @At("HEAD"), cancellable = true)
    private static void infinity$allowPortalIgnitionInGeneratedDimensions(Level level,
                                                                          CallbackInfoReturnable<Boolean> cir) {
        if (level != null && DimensionIds.of(level.dimension()) != null) {
            cir.setReturnValue(true);
        }
    }
}
