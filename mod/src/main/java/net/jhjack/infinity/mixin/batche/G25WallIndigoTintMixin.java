package net.jhjack.infinity.mixin.batche;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView;
import net.jhjack.infinity.client.batche.G25WallTint;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * G25 {@code wall}'s red/blue half tint on Fabric's Indigo chunk renderer.
 *
 * <p>{@link G25WallBlockTintMixin} covers the vanilla {@code ModelBlockRenderer}; Indigo's
 * {@code AltModelBlockRendererImpl} is the renderer actually used on a normal Fabric client, so
 * without this hook the wall's two colour halves never appear on terrain (same gap as batch C's
 * positional tint).
 */
@Environment(EnvType.CLIENT)
@Mixin(targets = "net.fabricmc.fabric.impl.client.indigo.renderer.render.AltModelBlockRendererImpl")
public abstract class G25WallIndigoTintMixin {

    /** The block being meshed, set by {@code tesselateBlock}. Thread-confined to a meshing worker. */
    @Shadow
    private BlockPos pos;

    @Inject(
            method = "transform",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/fabricmc/fabric/impl/client/indigo/renderer/render/"
                            + "AltModelBlockRendererImpl;"
                            + "tintQuad(Lnet/fabricmc/fabric/api/client/renderer/v1/mesh/MutableQuadView;)V",
                    shift = At.Shift.AFTER))
    private void infinity$wallTint(MutableQuadView quad, CallbackInfoReturnable<Boolean> cir) {
        BlockPos blockPos = this.pos;
        if (blockPos == null || !G25WallTint.active()) {
            return;
        }
        int tint = G25WallTint.tintFor(blockPos.getX());
        if (G25WallTint.isTinted(tint)) {
            quad.multiplyColor(tint);
        }
    }
}
