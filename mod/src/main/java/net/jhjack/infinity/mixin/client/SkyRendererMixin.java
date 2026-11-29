package net.jhjack.infinity.mixin.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.client.CachedSpec;
import net.jhjack.infinity.client.ClientDiagnostics;
import net.jhjack.infinity.client.ClientSpecCache;
import net.jhjack.infinity.client.FogFormula;
import net.jhjack.infinity.core.SkyColor;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.dimension.DimensionType;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies the per-dimension 20w14 sun/moon size and tint to 26.3's {@link SkyRenderer}.
 *
 * <p>26.3 hard-codes the two celestial bodies in {@code SkyRenderer#renderSun/renderMoon}:
 *
 * <pre>
 * Matrix4f m = applyCelestialBodyTransform(poseStack, 100.0F, 30.0F);   // sun,  scale = 30
 * ... writeTransform(m, new Vector4f(1.0F, 1.0F, 1.0F, rainBrightness));
 * Matrix4f m = applyCelestialBodyTransform(poseStack, 100.0F, 20.0F);   // moon, scale = 20
 * </pre>
 *
 * <p>Two {@code @ModifyArg} hooks per body:
 *
 * <ol>
 *   <li>index 2 of {@code applyCelestialBodyTransform} - the scale, replaced with
 *       {@code spec.sunSize()} / {@code spec.moonSize()} (the {@code height = 100} argument is left
 *       alone: 20w14 randomises size and tint only);</li>
 *   <li>index 1 of {@code DynamicGpuData#writeTransform(Matrix4f, Vector4f)} - the colour
 *       modulator, whose RGB is multiplied by the spec tint and whose alpha (rain brightness) is
 *       preserved.</li>
 * </ol>
 *
 * <p>The second hook deliberately targets the {@code Vector4f} <i>argument</i> of
 * {@code writeTransform} instead of the {@code new Vector4f(FFFF)} constructor call. It has the
 * same effect (the vector is freshly allocated inside {@code renderSun/renderMoon} and immediately
 * serialised), but constructor-invocation argument injection is the less portable of the two; this
 * form only relies on an ordinary {@code INVOKEVIRTUAL} call. It is also the documented fallback
 * shape ("wrap writeTransform") in the M5a brief.
 *
 * <p>All handlers return the vanilla value untouched when {@link ClientSpecCache#current()} is
 * {@code null} (non-infinity dimension or feature disabled), so the Overworld/Nether/End sky is
 * bit-for-bit vanilla.
 *
 * <h2>Per-dimension sky colour</h2>
 * 26.3 assembles the sky once per frame in {@code SkyRenderer#extractRenderState}:
 *
 * <pre>
 * state.skyColor = camera.attributeProbe().getValue(EnvironmentAttributes.SKY_COLOR, partialTicks);
 * </pre>
 *
 * <p>That reads the <i>final</i> value of the environment-attribute stack, i.e. after the timeline's
 * day/night multiply, which ends in pure black at midnight.
 * {@link net.jhjack.infinity.registry.DimensionTypeFactory} writes the per-dimension colour into the
 * dimension type's {@code visual/sky_color}, but a biome layer (every {@code _generated} biome has
 * one) can shadow it. The tail injection below therefore rebuilds the visible colour from the
 * <b>dimension attribute</b> and applies 1.16's own sun-height factor
 * ({@link FogFormula#brightness(float)}) with a {@link SkyColor#NIGHT_FLOOR 15%} night floor: day
 * shows the random hue at full strength, night keeps the same hue at 15% instead of black.
 *
 * <p>The handler is a no-op for non-overworld skyboxes (the End sky texture must stay), for
 * non-infinity dimensions, and for the 43 hard-coded dimensions
 * ({@link ClientSpecCache#inGeneratedDimension()} is {@code false} for all of those).
 */
@Environment(EnvType.CLIENT)
@Mixin(SkyRenderer.class)
public abstract class SkyRendererMixin {

    /** {@code private Matrix4f applyCelestialBodyTransform(PoseStack, float height, float scale)}. */
    private static final String APPLY_CELESTIAL_BODY_TRANSFORM =
            "Lnet/minecraft/client/renderer/SkyRenderer;"
                    + "applyCelestialBodyTransform(Lcom/mojang/blaze3d/vertex/PoseStack;FF)"
                    + "Lorg/joml/Matrix4f;";

    /** {@code DynamicGpuData#writeTransform(Matrix4f, Vector4f)} - the two-arg overload. */
    private static final String WRITE_TRANSFORM =
            "Lnet/minecraft/client/renderer/DynamicGpuData;"
                    + "writeTransform(Lorg/joml/Matrix4f;Lorg/joml/Vector4f;)"
                    + "Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;";

    private static final String RENDER_SUN =
            "renderSun(Lcom/mojang/renderpearl/api/commands/RenderPass;FLcom/mojang/blaze3d/vertex/PoseStack;)V";

    private static final String RENDER_MOON =
            "renderMoon(Lcom/mojang/renderpearl/api/commands/RenderPass;"
                    + "Lnet/minecraft/world/level/MoonPhase;F"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;)V";

    private static final String EXTRACT_RENDER_STATE =
            "extractRenderState(Lnet/minecraft/client/multiplayer/ClientLevel;F"
                    + "Lnet/minecraft/client/Camera;"
                    + "Lnet/minecraft/client/renderer/state/level/SkyRenderState;)V";

    // ---------------------------------------------------------------------------------------
    // Size: replace the hard-coded scale (30 for the sun, 20 for the moon)
    // ---------------------------------------------------------------------------------------

    @ModifyArg(
            method = RENDER_SUN,
            at = @At(value = "INVOKE", target = APPLY_CELESTIAL_BODY_TRANSFORM),
            index = 2)
    private float infinity$sunSize(float vanillaScale) {
        CachedSpec spec = ClientSpecCache.current();
        return spec == null ? vanillaScale : spec.sunSize();
    }

    @ModifyArg(
            method = RENDER_MOON,
            at = @At(value = "INVOKE", target = APPLY_CELESTIAL_BODY_TRANSFORM),
            index = 2)
    private float infinity$moonSize(float vanillaScale) {
        CachedSpec spec = ClientSpecCache.current();
        return spec == null ? vanillaScale : spec.moonSize();
    }

    // ---------------------------------------------------------------------------------------
    // Tint: multiply the RGB of the colour modulator, keep the rain-brightness alpha
    // ---------------------------------------------------------------------------------------

    @ModifyArg(
            method = RENDER_SUN,
            at = @At(value = "INVOKE", target = WRITE_TRANSFORM),
            index = 1)
    private Vector4f infinity$sunTint(Vector4f color) {
        CachedSpec spec = ClientSpecCache.current();
        if (spec != null) {
            color.x *= spec.sunRed();
            color.y *= spec.sunGreen();
            color.z *= spec.sunBlue();
        }
        return color;
    }

    @ModifyArg(
            method = RENDER_MOON,
            at = @At(value = "INVOKE", target = WRITE_TRANSFORM),
            index = 1)
    private Vector4f infinity$moonTint(Vector4f color) {
        CachedSpec spec = ClientSpecCache.current();
        if (spec != null) {
            color.x *= spec.moonRed();
            color.y *= spec.moonGreen();
            color.z *= spec.moonBlue();
        }
        return color;
    }

    // ---------------------------------------------------------------------------------------
    // Sky colour: replace the final sky dome colour with the dimension's derived random tint
    // ---------------------------------------------------------------------------------------

    @Inject(method = EXTRACT_RENDER_STATE, at = @At("TAIL"), require = 1)
    private void infinity$dimensionSkyColor(ClientLevel level, float partialTick, Camera camera,
                                            SkyRenderState state, CallbackInfo ci) {
        // Counter only (debug): -Dinfinity.debug.client=true. extractRenderState runs once per
        // frame, so this value should track the FPS; it is how the log proves whether the sky hook
        // runs at all for the current dimension.
        ClientDiagnostics.noteSkyColourHook();
        // The End skybox is a texture and the NONE skybox has no dome; both must stay untouched.
        if (state.skybox != DimensionType.Skybox.OVERWORLD || state.skyColor == null) {
            return;
        }
        // Cached per dimension by ClientSpecCache.refresh: false outside infinity:dim_<id>, including
        // all 43 hard-coded dimensions, which must keep their constant look. (The spec id cannot be
        // used for this test: 20w14 ids may be negative.)
        if (!ClientSpecCache.inGeneratedDimension()) {
            return;
        }
        // Read the synced dimension attribute instead of re-deriving the spec: one source of truth
        // (DimensionTypeFactory) and no RNG work per frame. Without the entry (e.g. a data pack
        // replaced the type) leave vanilla alone rather than painting the default black.
        EnvironmentAttributeMap attributes = level.dimensionType().attributes();
        if (!attributes.contains(EnvironmentAttributes.SKY_COLOR)) {
            return;
        }
        Vector3fc base = attributes.applyModifier(
                EnvironmentAttributes.SKY_COLOR, EnvironmentAttributes.SKY_COLOR.defaultValue());
        if (base == null || base.x() + base.y() + base.z() <= 1.0e-4f) {
            return;
        }
        // state.sunAngle is radians (extractRenderState already converted the attribute); FogFormula
        // wants degrees. 0 = noon, PI = midnight, exactly 1.16's getSkyColor input.
        float brightness = FogFormula.brightness((float) Math.toDegrees(state.sunAngle));
        float[] colour = SkyColor.applyNight(
                new float[] {base.x(), base.y(), base.z()}, brightness);
        state.skyColor = new Vector3f(colour[0], colour[1], colour[2]);
    }
}
