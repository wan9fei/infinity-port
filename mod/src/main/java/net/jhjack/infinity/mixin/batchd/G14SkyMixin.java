package net.jhjack.infinity.mixin.batchd;

import net.jhjack.infinity.client.batchd.G14TintState;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies the G14 channel filter to 26.3's sky and refreshes the tint snapshot once per frame.
 *
 * <h2>Why the sky is filtered</h2>
 * 20w14's {@code G14} is a {@code NormalDimension}: the fog, the block/entity tint and the lightmap
 * are tinted, but the sky dome keeps the biome's sky colour. The wiki's "only the R/G/B channel
 * remains" is the net effect of the other hooks; in practice the blue (or night) sky is still visible
 * above the fog. Since the batch brief asks for a full-screen single-channel look, the sky colour and
 * the sunrise/sunset fan are multiplied here as well — the 26.3 equivalents of the original's
 * {@code getSunTint()}/{@code getMoonTint()} colour, applied to the whole dome. This is the one
 * deliberate extension over the original, and it is a no-op outside G14.
 *
 * <p>{@code extractRenderState} runs once per frame on the client thread and is where 26.3 assembles
 * the sky colours, so it doubles as the per-frame {@link G14TintState} refresh for the worker-thread
 * consumers (chunk meshing).
 */
@Environment(EnvType.CLIENT)
@Mixin(SkyRenderer.class)
public abstract class G14SkyMixin {

    @Inject(method = "extractRenderState", at = @At("TAIL"), require = 0)
    private void infinity$g14Sky(ClientLevel level, float partialTick, Camera camera,
                                 SkyRenderState state, CallbackInfo ci) {
        G14TintState.refresh(level);

        float[] selector = G14TintState.selector();
        if (selector == null) {
            return;
        }
        state.skyColor = multiply(state.skyColor, selector);
        state.sunriseAndSunsetColor = multiply(state.sunriseAndSunsetColor, selector);
    }

    /** Per-channel multiply of an RGB colour. */
    private static Vector3fc multiply(Vector3fc colour, float[] selector) {
        if (colour == null) {
            return new Vector3f(selector[0], selector[1], selector[2]);
        }
        return new Vector3f(colour.x() * selector[0], colour.y() * selector[1],
                colour.z() * selector[2]);
    }

    /** Per-channel multiply of an RGBA colour; alpha (the sunset intensity) is preserved. */
    private static Vector4fc multiply(Vector4fc colour, float[] selector) {
        if (colour == null) {
            return new Vector4f(selector[0], selector[1], selector[2], 1.0F);
        }
        return new Vector4f(colour.x() * selector[0], colour.y() * selector[1],
                colour.z() * selector[2], colour.w());
    }
}
