package net.jhjack.infinity.mixin.batchd;

import net.jhjack.infinity.client.batchd.G14TintState;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.environment.AtmosphericFogEnvironment;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies 20w14's {@code G14#getBrightnessDependentFogColor} to 26.3's atmospheric fog.
 *
 * <p>The original returns the selector <b>itself</b> as the fog colour:
 *
 * <pre>
 * public Vec3 getBrightnessDependentFogColor(Vec3 base, float brightness) {
 *     return this.fog;                 // = new Vec3(selector)
 * }
 * </pre>
 *
 * so in the red dimension the fog is pure {@code #FF0000} regardless of the biome or the time of day.
 * 26.3 computes the atmospheric colour in {@code AtmosphericFogEnvironment#getBaseColor}; replacing
 * its return value with the selector reproduces the original exactly.
 *
 * <p>{@code @Inject(at = RETURN)} rather than a redirect of the {@code FOG_COLOR} attribute read,
 * because the M5b {@code AtmosphericFogEnvironmentMixin} already redirects that read for the random
 * dimensions. An injector at the method return cannot conflict with it, and the M5b hook is a no-op
 * for special dimensions anyway. {@code require = 0}: a renamed method disables the fog tint instead
 * of crashing the client.
 */
@Environment(EnvType.CLIENT)
@Mixin(AtmosphericFogEnvironment.class)
public abstract class G14FogMixin {

    @Inject(method = "getBaseColor", at = @At("RETURN"), require = 0, cancellable = true)
    private void infinity$g14FogColour(ClientLevel level, Camera camera, int renderDistance,
                                       float partialTick,
                                       CallbackInfoReturnable<Vector3fc> cir) {
        float[] selector = G14TintState.selector();
        if (selector == null) {
            return;
        }
        cir.setReturnValue(new Vector3f(selector[0], selector[1], selector[2]));
    }
}
