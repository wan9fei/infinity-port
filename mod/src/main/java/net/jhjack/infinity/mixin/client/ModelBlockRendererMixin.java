package net.jhjack.infinity.mixin.client;

import com.mojang.blaze3d.vertex.QuadInstance;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.client.ClientSpecCache;
import net.jhjack.infinity.client.RenderDiagnostics;
import net.jhjack.infinity.client.TintTable;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies 20w14's per-block extra tint ({@code getExtraTint}) to 26.3's block meshing.
 *
 * <p>20w14 multiplied every block vertex colour by
 * {@code tintVariants[Block.BLOCK_STATE_REGISTRY.getId(state) % tintVariants.length]} in
 * {@code ModelBlockRenderer}: the vanilla biome/block tint was computed first, then the extra tint
 * multiplied on top. 26.3's equivalent is {@code ModelBlockRenderer#putQuadWithTint}: by the time
 * it runs, {@link BlockModelLighter} has written the per-vertex AO/grey colours into the shared
 * {@link QuadInstance} and the vanilla {@code BlockColors} tint (if any) is applied inside the same
 * method. Injecting at {@code HEAD} and multiplying {@code QuadInstance} there therefore applies
 * the extra tint to every quad of every block - including flat (non-AO) and tint-index-less blocks,
 * which a {@code BlockColors#getColor} hook could not reach.
 *
 * <p>The registry id comes from 26.3's {@code Block.BLOCK_STATE_REGISTRY} (the same registry 20w14
 * used, but a different ordering - see {@link TintTable} for the fidelity note). The variant table
 * is a volatile snapshot owned by {@link ClientSpecCache#tintVariants()} because chunk meshing runs
 * on worker threads; when it is {@code null} (non-infinity dimension, dimension without
 * {@code tintVariants}, or {@code -Dinfinity.render.tint=false}) this injection is a single field
 * read and nothing is changed.
 *
 * <p>Compatibility: Sodium replaces {@code ModelBlockRenderer}, so this hook will not be visible
 * under Sodium/Iris. Fluids go through {@code FluidRenderer}, which 26.3 does not route through
 * this method; 20w14's water tint is therefore not reproduced (see the M5c report).
 */
@Environment(EnvType.CLIENT)
@Mixin(ModelBlockRenderer.class)
public abstract class ModelBlockRendererMixin {

    /** The shared per-quad vertex colour/light buffer. */
    @Shadow
    @Final
    private QuadInstance quadInstance;

    @Inject(method = "putQuadWithTint", at = @At("HEAD"))
    private void infinity$extraBlockTint(
            BlockQuadOutput output,
            float x,
            float y,
            float z,
            BlockAndTintGetter level,
            BlockState state,
            BlockPos pos,
            BakedQuad quad,
            CallbackInfo ci) {
        float[] variants = ClientSpecCache.tintVariants();
        if (variants == null) {
            return;
        }
        int tint = TintTable.argb(variants, Block.BLOCK_STATE_REGISTRY.getId(state));
        if (tint != TintTable.NO_TINT) {
            boolean debug = RenderDiagnostics.ENABLED;
            int before = debug ? this.quadInstance.getColor(0) : 0;
            this.quadInstance.multiplyColor(tint);
            if (debug) {
                int stateId = Block.BLOCK_STATE_REGISTRY.getId(state);
                int count = TintTable.variantCount(variants);
                RenderDiagnostics.oncePerDimension(ClientSpecCache.currentSpecId(), "vanilla",
                        "[render-debug] tint applied (vanilla ModelBlockRenderer): dim={} variants={} "
                                + "stateId={} variant={} tint={} color {} -> {}",
                        ClientSpecCache.currentDimensionName(), count, stateId,
                        TintTable.variantIndex(stateId, count), RenderDiagnostics.hex(tint),
                        RenderDiagnostics.hex(before),
                        RenderDiagnostics.hex(this.quadInstance.getColor(0)));
            }
        }
    }
}
