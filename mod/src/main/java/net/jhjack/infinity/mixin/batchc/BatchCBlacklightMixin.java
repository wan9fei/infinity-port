package net.jhjack.infinity.mixin.batchc;

import net.jhjack.infinity.client.batchc.BatchCState;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.client.LightmapColors;
import net.jhjack.infinity.client.LightmapNoise;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.g10.G10Blacklight;
import net.minecraft.client.Minecraft;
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
 * G10 ({@code /warp blacklight}): inverts the finished 16x16 lightmap texture.
 *
 * <h2>Original</h2>
 * 20w14's {@code G10.modifyLightmapColor(int blockLight, int skyLight, Vector3f color)} did
 * {@code color.set(1 - c)} for every texel after the CPU lightmap had been built. Daylight therefore
 * becomes black, caves and night become bright, and torches make their surroundings darker instead of
 * lighter; the sky keeps following the world clock because it is drawn by the sky renderer, not by
 * the lightmap.
 *
 * <h2>26.3</h2>
 * The lightmap is a GPU pass ({@code core/lightmap.fsh}) fed by ten uniforms, so — exactly like the
 * M5b noise hook — this mixin rebuilds the texture on the CPU for G10 only:
 *
 * <ol>
 *   <li>{@link LightmapColors#buildTexture} reproduces the shader from the frame's
 *       {@link LightmapRenderState} (the existing Java port of the shader, reused read-only);</li>
 *   <li>{@link G10Blacklight#invertArgb(int)} is applied to every texel (the original's
 *       {@code 1 - c});</li>
 *   <li>the result is uploaded into a private {@link DynamicTexture} and handed to the renderer via
 *       {@code getTextureView}, while the vanilla GPU pass is cancelled.</li>
 * </ol>
 *
 * <p>Everything is gated on {@link BatchCState#isBlacklight()} (i.e. the level is
 * {@code infinity:dim_1174283440}); in every other dimension these injections return immediately and
 * 26.3's own lightmap is untouched. The existing {@code LightmapMixin} (noise dimensions) is not
 * modified and cannot conflict: it only activates for random {@code GeneratedDimension}s, which by
 * construction are never hard-coded G-series dimensions.
 *
 * <p>The {@code render} hook also refreshes {@link BatchCState} from {@code Minecraft#level} once per
 * frame; {@code GameRenderer#render} calls {@code Lightmap#render} unconditionally every frame, which
 * makes this the cheapest render-thread place to keep the dimension id current.
 */
@Environment(EnvType.CLIENT)
@Mixin(Lightmap.class)
public abstract class BatchCBlacklightMixin {

    /** The CPU-owned inverted lightmap; created lazily on the first G10 frame. */
    @Unique
    private DynamicTexture infinity$blacklightTexture;

    /** Reused 16x16 ARGB staging buffer. */
    @Unique
    private int[] infinity$blacklightPixels;

    /** Reused all-zero noise table: {@code LightmapColors.buildTexture} expects a full table. */
    @Unique
    private float[] infinity$zeroNoise;

    /** Dimension id the current {@link #infinity$blacklightTexture} was built for. */
    @Unique
    private int infinity$blacklightBuiltFor = Integer.MIN_VALUE;

    /** One-shot evidence line per session. */
    @Unique
    private boolean infinity$blacklightLogged;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void infinity$invertedLightmap(LightmapRenderState state, CallbackInfo ci) {
        // Once per frame, on the render thread: keep the positional-tint state current even if a
        // dimension change ever happens without Minecraft#setLevel (see BatchCLevelMixin).
        BatchCState.setLevel(Minecraft.getInstance() == null ? null : Minecraft.getInstance().level);

        if (!BatchCState.isBlacklight()) {
            return;
        }
        if (state.needsUpdate || this.infinity$blacklightBuiltFor != SpecialDimensionIds.G10
                || this.infinity$blacklightTexture == null) {
            infinity$rebuild(state);
        }
        // The vanilla pass would overwrite the texture we just uploaded; skip it entirely.
        ci.cancel();
    }

    @Inject(method = "getTextureView", at = @At("HEAD"), cancellable = true)
    private void infinity$invertedTextureView(CallbackInfoReturnable<GpuTextureView> cir) {
        DynamicTexture texture = this.infinity$blacklightTexture;
        if (texture != null && BatchCState.isBlacklight()) {
            cir.setReturnValue(texture.getTextureView());
        }
    }

    @Inject(method = "close", at = @At("TAIL"))
    private void infinity$closeInvertedTexture(CallbackInfo ci) {
        if (this.infinity$blacklightTexture != null) {
            this.infinity$blacklightTexture.close();
            this.infinity$blacklightTexture = null;
        }
    }

    /** Rebuilds and uploads the inverted 16x16 lightmap for this frame. */
    @Unique
    private void infinity$rebuild(LightmapRenderState state) {
        if (this.infinity$blacklightTexture == null) {
            this.infinity$blacklightTexture = new DynamicTexture(
                    "Infinity blacklight lightmap", LightmapColors.SIZE, LightmapColors.SIZE, true);
        }
        if (this.infinity$blacklightPixels == null) {
            this.infinity$blacklightPixels = new int[LightmapColors.SIZE * LightmapColors.SIZE];
        }
        if (this.infinity$zeroNoise == null) {
            this.infinity$zeroNoise = new float[LightmapNoise.TABLE_LENGTH];
        }

        LightmapColors.Input input = infinity$input(state);
        LightmapColors.buildTexture(input, this.infinity$zeroNoise, this.infinity$blacklightPixels);

        int min = 255;
        int max = 0;
        NativeImage pixels = this.infinity$blacklightTexture.getPixels();
        for (int sky = 0; sky < LightmapColors.SIZE; sky++) {
            for (int block = 0; block < LightmapColors.SIZE; block++) {
                int index = sky * LightmapColors.SIZE + block;
                int argb = G10Blacklight.invertArgb(this.infinity$blacklightPixels[index]);
                this.infinity$blacklightPixels[index] = argb;
                pixels.setPixel(block, sky, argb);
                int red = argb >> 16 & 0xFF;
                int green = argb >> 8 & 0xFF;
                int blue = argb & 0xFF;
                min = Math.min(min, Math.min(red, Math.min(green, blue)));
                max = Math.max(max, Math.max(red, Math.max(green, blue)));
            }
        }
        this.infinity$blacklightTexture.upload();
        this.infinity$blacklightBuiltFor = SpecialDimensionIds.G10;

        if (!this.infinity$blacklightLogged) {
            this.infinity$blacklightLogged = true;
            InfinityMod.LOGGER.info(
                    "[batch-c] blacklight: built inverted 16x16 lightmap for dim_{} "
                            + "(vanilla GPU pass bypassed, channel bytes {}-{})",
                    SpecialDimensionIds.G10, min, max);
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
