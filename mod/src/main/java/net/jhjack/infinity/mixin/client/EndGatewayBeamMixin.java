package net.jhjack.infinity.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.InfinityConfig;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.TheEndGatewayRenderer;
import net.minecraft.client.renderer.blockentity.state.EndGatewayRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Makes the end gateway purple beam switchable, and off by default.
 *
 * <h2>Why</h2>
 *
 * <p>20w14's feature palette contains {@code EndGatewayFeature}, so a random dimension can hold
 * dozens of gateways. 26.3 renders every gateway with a translucent {@code RenderType.endPortal} pass
 * per frame, and each one is a full block-entity render submission with a 256-block view distance
 * ({@link TheEndGatewayRenderer#getViewDistance()}). The user asked for a way to turn the beams off
 * because a gateway-heavy dimension is unplayable; {@code endGatewayBeam} defaults to {@code false}
 * and {@code -Dinfinity.render.endGatewayBeam=true} brings the beams back.
 *
 * <p>Cancelling {@code submit} keeps the gateway block itself fully functional (it teleports, it has
 * collision, it can be right-clicked) — it is simply invisible, which is the accepted trade-off.
 *
 * <h2>Signature check</h2>
 *
 * <p>{@code javap net.minecraft.client.renderer.blockentity.TheEndGatewayRenderer} in 26.3 reports:
 *
 * <pre>
 * public void submit(EndGatewayRenderState, PoseStack, SubmitNodeCollector, CameraRenderState)
 * </pre>
 *
 * <p>which is the concrete override of {@code BlockEntityRenderer#submit} for this block entity
 * (there is also a bridge method with {@code BlockEntityRenderState}; the explicit descriptor below
 * selects the gateway one). Extracting the render state is left alone on purpose: it only copies a
 * few fields, the expensive part is the beam submission, and skipping extract as well would change
 * the state machine for no measurable gain.
 */
@Environment(EnvType.CLIENT)
@Mixin(TheEndGatewayRenderer.class)
public abstract class EndGatewayBeamMixin {

    /** {@code submit(EndGatewayRenderState, PoseStack, SubmitNodeCollector, CameraRenderState)}. */
    private static final String SUBMIT =
            "submit(Lnet/minecraft/client/renderer/blockentity/state/EndGatewayRenderState;"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/SubmitNodeCollector;"
                    + "Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V";

    @Inject(method = SUBMIT, at = @At("HEAD"), cancellable = true)
    private void infinity$skipBeam(EndGatewayRenderState state, PoseStack poseStack,
                                   SubmitNodeCollector collector, CameraRenderState camera,
                                   CallbackInfo ci) {
        if (!InfinityConfig.renderEndGatewayBeam()) {
            ci.cancel();
        }
    }
}
