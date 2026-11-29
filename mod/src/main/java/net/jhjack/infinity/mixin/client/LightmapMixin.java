package net.jhjack.infinity.mixin.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.client.CachedSpec;
import net.jhjack.infinity.client.ClientDiagnostics;
import net.jhjack.infinity.client.ClientSpecCache;
import net.jhjack.infinity.client.LightmapColors;
import net.jhjack.infinity.client.LightmapNoise;
import net.jhjack.infinity.client.RenderDiagnostics;
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Adds 20w14's 16x16 lightmap noise ({@code modifyLightmapColor}) to 26.3's lightmap.
 *
 * <p>26.3 no longer builds the lightmap on the CPU: {@code Lightmap#render} writes one UBO and
 * draws {@code core/lightmap.fsh} into a 16x16 texture, which means every texel is derived from the
 * same ten uniforms and there is no per-texel colour to modify. A {@code @ModifyArg} on the uniform
 * block therefore cannot express the original hook. The fallback documented in the M5b brief is
 * used here: for dimensions whose spec has {@code lightmapNoise}, the whole 16x16 texture is
 * rebuilt in Java by {@link LightmapColors} (a line-by-line port of the shader), the cached noise
 * table is added per texel, and the result is uploaded into a private {@link DynamicTexture}.
 * {@code getTextureView()} then hands that view to the renderer, and the vanilla GPU pass is
 * cancelled for those dimensions only.
 *
 * <h2>Sampling coordinates (M5c)</h2>
 *
 * <p>Every texel is addressed exactly as 20w14 did - by its <b>lightmap texture coordinate</b>, not
 * by block position: {@code u = block light level (0..15)}, {@code v = sky light level (0..15)},
 * noise entry {@code [v * 16 + u]} (see {@link LightmapNoise#index}). This matches
 * {@code sample_lightmap.glsl}, which turns a packed {@code UV2} (16x level) into
 * {@code (level + 0.5) / 16}. The table itself is 16x16 and smooth (two value-noise octaves,
 * 2x2 + 4x4 lattices, smoothstep-interpolated), because 20w14's perlin field is spatially coherent:
 * white per-texel hash noise made one-level light differences jump to unrelated colours and showed
 * up as a hard checkerboard on the ground.
 *
 * <p>Per rebuild (once per lightmap tick, not per frame) the mixin reuses one {@code int[256]}
 * buffer and one scratch triple inside {@link LightmapColors#buildTexture}; no large object is
 * allocated per tick.
 *
 * <p>Everything else is untouched: {@link ClientSpecCache#lightmapSpec()} returns {@code null} for
 * non-infinity dimensions, for {@code lightmapNoise=false} dimensions and when
 * {@code -Dinfinity.render.lightmap=false}; the vanilla GPU lightmap is used in all those cases.
 */
@Environment(EnvType.CLIENT)
@Mixin(Lightmap.class)
public abstract class LightmapMixin {

    /** The CPU-owned replacement texture; created lazily on the first noise dimension. */
    @Unique
    private DynamicTexture infinity$noiseTexture;

    /** Reused 16x16 ARGB staging buffer ({@code sky * 16 + block}). */
    @Unique
    private int[] infinity$pixels;

    /** The dimension id the current {@link #infinity$noiseTexture} content was built for. */
    @Unique
    private int infinity$builtSpecId = Integer.MIN_VALUE;

    /** One-shot evidence line per session. */
    @Unique
    private boolean infinity$logged;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void infinity$noiseLightmap(LightmapRenderState state, CallbackInfo ci) {
        // Counter only (debug): -Dinfinity.debug.client=true. Vanilla calls render() once per frame
        // and returns immediately unless the state is dirty, so renders vs rebuilds is what tells a
        // legitimate once-per-tick rebuild apart from a per-frame rebuild bug.
        ClientDiagnostics.noteLightmapRender();
        CachedSpec spec = ClientSpecCache.lightmapSpec();
        if (spec == null) {
            // Vanilla path: render the GPU lightmap exactly as 26.3 does.
            return;
        }
        float[] noise = ClientSpecCache.lightmapNoise();
        if (noise == null) {
            return;
        }

        if (state.needsUpdate || spec.id() != this.infinity$builtSpecId) {
            DynamicTexture texture = this.infinity$noiseTexture;
            if (texture == null) {
                texture = new DynamicTexture("Infinity lightmap noise",
                        LightmapColors.SIZE, LightmapColors.SIZE, true);
                this.infinity$noiseTexture = texture;
            }
            if (this.infinity$pixels == null) {
                this.infinity$pixels = new int[LightmapColors.SIZE * LightmapColors.SIZE];
            }

            LightmapColors.Input input = infinity$input(state);
            LightmapColors.buildTexture(input, noise, this.infinity$pixels);

            NativeImage pixels = texture.getPixels();
            int min = 255;
            int max = 0;
            for (int sky = 0; sky < LightmapColors.SIZE; sky++) {
                for (int block = 0; block < LightmapColors.SIZE; block++) {
                    int argb = this.infinity$pixels[sky * LightmapColors.SIZE + block];
                    pixels.setPixel(block, sky, argb);
                    min = Math.min(min, Math.min(argb >> 16 & 0xFF, Math.min(argb >> 8 & 0xFF, argb & 0xFF)));
                    max = Math.max(max, Math.max(argb >> 16 & 0xFF, Math.max(argb >> 8 & 0xFF, argb & 0xFF)));
                }
            }
            texture.upload();
            this.infinity$builtSpecId = spec.id();
            ClientDiagnostics.noteLightmapRebuild(state.needsUpdate);

            if (RenderDiagnostics.ENABLED) {
                RenderDiagnostics.oncePerDimension(spec.id(), "lightmap-build",
                        "[render-debug] lightmap noise built: dim={} id={} texture={}x{} noise={} floats "
                                + "channelBytes={}-{} needsUpdate={}",
                        ClientSpecCache.currentDimensionName(), spec.id(),
                        LightmapColors.SIZE, LightmapColors.SIZE, noise.length, min, max,
                        state.needsUpdate);
            }

            if (!this.infinity$logged) {
                this.infinity$logged = true;
                InfinityMod.LOGGER.info(
                        "[client] lightmap noise: built 16x16 RGBA lightmap for dim_{} "
                                + "(u=block light, v=sky light, smooth +/-{} noise, channel bytes {}-{}), "
                                + "vanilla GPU lightmap bypassed",
                        spec.id(), LightmapNoise.AMPLITUDE, min, max);
            }
        }

        // The vanilla pass would overwrite the texture we just uploaded; skip it entirely.
        ci.cancel();
    }

    @Inject(method = "getTextureView", at = @At("HEAD"), cancellable = true)
    private void infinity$noiseTextureView(CallbackInfoReturnable<GpuTextureView> cir) {
        DynamicTexture texture = this.infinity$noiseTexture;
        if (texture != null && ClientSpecCache.lightmapSpec() != null) {
            if (RenderDiagnostics.ENABLED) {
                RenderDiagnostics.oncePerDimension(ClientSpecCache.currentSpecId(), "lightmap-view",
                        "[render-debug] lightmap view replaced: dim={} id={}; GameRenderer binds the "
                                + "16x16 noise texture instead of the vanilla one",
                        ClientSpecCache.currentDimensionName(), ClientSpecCache.currentSpecId());
            }
            cir.setReturnValue(texture.getTextureView());
        }
    }

    @Inject(method = "close", at = @At("TAIL"))
    private void infinity$closeNoiseTexture(CallbackInfo ci) {
        if (this.infinity$noiseTexture != null) {
            this.infinity$noiseTexture.close();
            this.infinity$noiseTexture = null;
        }
    }

    @Unique
    private static LightmapColors.Input infinity$input(LightmapRenderState state) {
        return new LightmapColors.Input(
                state.blockFactor,
                state.skyFactor,
                state.nightVisionEffectIntensity,
                state.darknessEffectScale,
                state.bossOverlayWorldDarkening,
                state.brightness,
                infinity$rgb(state.blockLightTint),
                infinity$rgb(state.skyLightColor),
                infinity$rgb(state.ambientColor),
                infinity$rgb(state.nightVisionColor));
    }

    @Unique
    private static float[] infinity$rgb(Vector3fc color) {
        return new float[] {color.x(), color.y(), color.z()};
    }
}
