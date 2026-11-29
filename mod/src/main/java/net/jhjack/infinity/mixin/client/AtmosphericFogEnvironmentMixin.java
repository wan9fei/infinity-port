package net.jhjack.infinity.mixin.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.client.CachedSpec;
import net.jhjack.infinity.client.ClientSpecCache;
import net.jhjack.infinity.client.FogFormula;
import net.minecraft.client.renderer.fog.environment.AtmosphericFogEnvironment;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Applies the 20w14 brightness-dependent fog colour to 26.3's atmospheric fog.
 *
 * <p>26.3 reads the fog colour from an environment attribute:
 *
 * <pre>
 * Vector3fc fogColor = camera.attributeProbe().getValue(EnvironmentAttributes.FOG_COLOR, partialTicks);
 * </pre>
 *
 * <p>That attribute is constant per dimension (plus the day/night multiplier from the timeline), so
 * it cannot express 20w14's {@code base * (brightness * fogA + fogB)}. This mixin redirects the
 * first {@code getValue} call of {@code getBaseColor} (the {@code FOG_COLOR} read) and replaces the
 * colour for {@code infinity:dim_<id>} dimensions.
 *
 * <p>The brightness is the original one: 1.16's
 * {@code clamp(cos(timeOfDay * 2*PI) * 2 + 0.5, 0, 1)} is equivalent to
 * {@code clamp(cos(sunAngle) * 2 + 0.5, 0, 1)} because 26.3's {@code visual/sun_angle} is 0 degrees
 * with the sun overhead; see {@link FogFormula}. Values are clamped to {@code 0..1} per channel.
 *
 * <p>Redirecting the attribute read (instead of the returned value) matches the original ordering:
 * 20w14 modulated the biome fog colour <i>before</i> the sunrise/sunset tint was applied. The mixin
 * returns the vanilla colour untouched when {@link ClientSpecCache#fogSpec()} is {@code null}
 * (non-infinity dimension, malformed key, or {@code -Dinfinity.render.fog=false}).
 */
@Environment(EnvType.CLIENT)
@Mixin(AtmosphericFogEnvironment.class)
public abstract class AtmosphericFogEnvironmentMixin {

    /** {@code EnvironmentAttributeProbe#getValue(EnvironmentAttribute, float)}. */
    private static final String GET_VALUE =
            "Lnet/minecraft/world/attribute/EnvironmentAttributeProbe;"
                    + "getValue(Lnet/minecraft/world/attribute/EnvironmentAttribute;F)"
                    + "Ljava/lang/Object;";

    @Redirect(
            method = "getBaseColor",
            at = @At(value = "INVOKE", target = GET_VALUE, ordinal = 0))
    private Object infinity$brightnessDependentFogColor(
            EnvironmentAttributeProbe probe, EnvironmentAttribute<?> attribute, float partialTicks) {
        Object vanilla = probe.getValue(attribute, partialTicks);
        CachedSpec spec = ClientSpecCache.fogSpec();
        if (spec == null || !(vanilla instanceof Vector3fc base)) {
            return vanilla;
        }
        // The same angle 1.16's FogRenderer used, expressed with 26.3's sun attribute.
        float sunAngle = probe.getValue(EnvironmentAttributes.SUN_ANGLE, partialTicks);
        float brightness = FogFormula.brightness(sunAngle);
        float[] out = FogFormula.apply(
                new float[] {base.x(), base.y(), base.z()},
                spec.fogA(),
                spec.fogB(),
                brightness);
        return new Vector3f(out[0], out[1], out[2]);
    }
}
