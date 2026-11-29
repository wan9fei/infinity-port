package net.jhjack.infinity.mixin.batche;

import net.jhjack.infinity.client.batche.G25WallTint;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.ARGB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 20w14inf {@code G25} ({@code /warp wall}): the per-entity red/blue half tint.
 *
 * <h2>Original</h2>
 * {@code G25.getEntityExtraTint(LivingEntity entity)} returns {@code RED} when the entity's block
 * position has {@code x > 0}, {@code BLUE} when it has {@code x < 0}, and the inherited vector on the
 * wall itself — so a mob walking through the iron door changes colour.
 *
 * <h2>26.3 hook</h2>
 * Identical shape to the M5c {@code mixin/client/LivingEntityRendererMixin}:
 * {@code LivingEntityRenderer#submit} computes {@code ARGB.multiply(baseColor, getModelTint(state))},
 * so {@code @ModifyArg} on argument 1 of that {@code ARGB.multiply} covers the default and the
 * renderer-specific model tints. The position comes from the render state captured at
 * {@code submit} HEAD ({@link net.minecraft.client.renderer.entity.state.EntityRenderState#x}), which
 * is the interpolated world position of the entity being drawn.
 *
 * <p>The tint is applied on top of whatever the model tint already is, so it composes with
 * {@code WolfRenderer}-style modifiers; in every dimension but {@code wall} the handler returns the
 * argument untouched.
 */
@Environment(EnvType.CLIENT)
@Mixin(LivingEntityRenderer.class)
public abstract class G25WallEntityTintMixin {

    /** The state of the entity currently being submitted (render thread only). */
    @Unique
    private LivingEntityRenderState infinity$wallState;

    @Inject(method = "submit", at = @At("HEAD"))
    private void infinity$captureWallState(
            LivingEntityRenderState state,
            PoseStack poseStack,
            SubmitNodeCollector submitNodeCollector,
            CameraRenderState camera,
            CallbackInfo ci) {
        this.infinity$wallState = state;
    }

    @ModifyArg(
            method = "submit",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ARGB;multiply(II)I"),
            index = 1)
    private int infinity$wallHalfTint(int modelTint) {
        LivingEntityRenderState state = this.infinity$wallState;
        if (state == null || !G25WallTint.active()) {
            return modelTint;
        }
        int tint = G25WallTint.tintFor((int) Math.floor(state.x));
        return G25WallTint.isTinted(tint) ? ARGB.multiply(modelTint, tint) : modelTint;
    }
}
