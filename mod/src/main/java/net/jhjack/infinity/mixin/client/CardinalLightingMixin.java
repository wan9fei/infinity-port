package net.jhjack.infinity.mixin.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.client.ClientSpecCache;
import net.jhjack.infinity.client.ShadeTable;
import net.minecraft.core.Direction;
import net.minecraft.world.level.CardinalLighting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies 20w14's per-face block shade ({@code getBlockShade}) to 26.3's cardinally lit blocks.
 *
 * <p>26.3 resolves the six constants through {@link CardinalLighting#byFace(Direction)}, which is
 * called by {@code BlockModelLighter#getDirectionalBrightness} for every rendered quad (and by
 * {@code FluidRenderer}). The original method is:
 *
 * <pre>{@code
 * public float getBlockShade(Direction direction, boolean flag) {
 *    return this.customShade != null && flag ? this.customShade.getFloat(direction)
 *                                            : super.getBlockShade(direction, flag);
 * }
 * }</pre>
 *
 * <p>so overriding {@code byFace} is the exact 26.3 equivalent: the table is indexed by
 * {@code Direction#get3DDataValue()} == {@code Direction.values()} order
 * (DOWN, UP, NORTH, SOUTH, WEST, EAST), which is also the order {@code DimensionSpec} generated
 * {@code customShade} in (see {@link ShadeTable}).
 *
 * <p>The value is read from a volatile snapshot ({@link ClientSpecCache#shadeOverride()}) because
 * chunk meshing runs on worker threads and this method is on the per-quad hot path. Everything is
 * left untouched when the snapshot is {@code null}: non-infinity dimensions, dimensions without a
 * {@code customShade} table, and {@code -Dinfinity.render.shade=false}.
 *
 * <p>Compatibility: Sodium replaces {@code BlockModelLighter}; if it also bypasses
 * {@code CardinalLighting#byFace} this hook will not be visible under Sodium.
 */
@Environment(EnvType.CLIENT)
@Mixin(CardinalLighting.class)
public abstract class CardinalLightingMixin {

    @Inject(method = "byFace", at = @At("HEAD"), cancellable = true)
    private void infinity$customShade(Direction direction, CallbackInfoReturnable<Float> cir) {
        float[] shade = ClientSpecCache.shadeOverride();
        if (shade != null) {
            cir.setReturnValue(shade[ShadeTable.indexFor(direction.get3DDataValue())]);
        }
    }
}
