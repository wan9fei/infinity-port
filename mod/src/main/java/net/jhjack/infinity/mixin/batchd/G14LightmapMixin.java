package net.jhjack.infinity.mixin.batchd;

import net.jhjack.infinity.client.batchd.G14TintState;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies 20w14's {@code G14#modifyLightmapColor} to 26.3's lightmap: multiplies the lightmap
 * uniforms by the current channel selector.
 *
 * <p>The original multiplied every one of the 16×16 lightmap texels by the selector
 * ({@code vector3f.mul(selector)}), which tints <b>all</b> lightmapped geometry — terrain, entities,
 * particles, fluid, the held item — in one place. 26.3 builds the lightmap on the GPU from four
 * {@code LightmapRenderState} colours ({@code core/lightmap.fsh}), so multiplying those uniforms at
 * the head of {@code Lightmap#render} is the exact equivalent of the original per-texel multiply. The
 * M5c {@code LightmapMixin} only takes over the same method for dimensions that have
 * {@code lightmapNoise}; special dimensions such as G14 are explicitly left alone there, so the two
 * hooks do not overlap.
 */
@Environment(EnvType.CLIENT)
@Mixin(Lightmap.class)
public abstract class G14LightmapMixin {

    @Inject(method = "render", at = @At("HEAD"), require = 0)
    private void infinity$g14Lightmap(LightmapRenderState state, CallbackInfo ci) {
        float[] selector = G14TintState.selector();
        if (selector == null) {
            return;
        }
        state.blockLightTint = multiply(state.blockLightTint, selector);
        state.skyLightColor = multiply(state.skyLightColor, selector);
        state.ambientColor = multiply(state.ambientColor, selector);
        state.nightVisionColor = multiply(state.nightVisionColor, selector);
    }

    /** Per-channel multiply that tolerates a {@code null} vanilla colour. */
    private static Vector3fc multiply(Vector3fc colour, float[] selector) {
        if (colour == null) {
            return new Vector3f(selector[0], selector[1], selector[2]);
        }
        return new Vector3f(colour.x() * selector[0], colour.y() * selector[1],
                colour.z() * selector[2]);
    }
}
