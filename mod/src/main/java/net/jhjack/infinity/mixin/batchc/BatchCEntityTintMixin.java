package net.jhjack.infinity.mixin.batchc;

import net.jhjack.infinity.client.batchc.BatchCState;
import net.jhjack.infinity.client.RenderDiagnostics;
import net.jhjack.infinity.client.batchc.BatchCTintDiagnostics;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies batch C's per-position tint to living entities: G08's quadrant colour, G09's checkerboard
 * black and G11's radial darkness.
 *
 * <p>20w14 passed the tint as the model colour in {@code LivingEntityRenderer}, i.e. it was
 * multiplied into the entity's base colour. 26.3 computes that value as
 *
 * <pre>{@code int tintedColor = ARGB.multiply(baseColor, this.getModelTint(state)); }</pre>
 *
 * so modifying argument 1 of that {@code ARGB.multiply} covers the default tint <i>and</i> the
 * renderer overrides ({@code WolfRenderer}, {@code TropicalFishRenderer}), exactly like the M5c
 * entity hook. The entity position comes from {@link EntityRenderState#x}/{@code y}/{@code z}, which
 * 26.3 fills with the world-space (lerped) entity position, so the tint is stable while the entity
 * moves.
 *
 * <p>The existing M5c {@code LivingEntityRendererMixin} uses the same instruction for the random
 * dimensions' registry-id table; the two cannot both be active because
 * {@code ClientSpecCache#tintVariants()} is always {@code null} for hard-coded G-series dimensions
 * and {@link BatchCState#tintAt(int, int, int)} is {@link BatchCState#NO_TINT} everywhere outside
 * G08/G09/G11.
 */
@Environment(EnvType.CLIENT)
@Mixin(LivingEntityRenderer.class)
public abstract class BatchCEntityTintMixin {

    /** The state of the entity currently being submitted (render thread only). */
    @Unique
    private EntityRenderState infinity$batchCState;

    @Inject(method = "submit", at = @At("HEAD"))
    private void infinity$captureState(
            LivingEntityRenderState state,
            PoseStack poseStack,
            SubmitNodeCollector submitNodeCollector,
            CameraRenderState camera,
            CallbackInfo ci) {
        this.infinity$batchCState = state;
    }

    @ModifyArg(
            method = "submit",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ARGB;multiply(II)I"),
            index = 1)
    private int infinity$positionalEntityTint(int modelTint) {
        EntityRenderState state = this.infinity$batchCState;
        if (state == null) {
            return modelTint;
        }
        int x = Mth.floor(state.x);
        int y = Mth.floor(state.y);
        int z = Mth.floor(state.z);
        int tint = BatchCState.tintAt(x, y, z);
        if (tint == BatchCState.NO_TINT) {
            return modelTint;
        }
        if (RenderDiagnostics.ENABLED) BatchCTintDiagnostics.entitySubmission(tint);
        return ARGB.multiply(modelTint, tint);
    }
}
