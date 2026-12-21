package net.jhjack.infinity.mixin.batchc;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.jhjack.infinity.client.batchc.BatchCState;
import net.jhjack.infinity.client.RenderDiagnostics;
import net.jhjack.infinity.client.batchc.BatchCTintDiagnostics;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Batch C's positional tint ({@code colors} quadrants, {@code chess} parity) on Fabric's Indigo
 * chunk renderer.
 *
 * <p>{@link BatchCBlockTintMixin} only covers the vanilla {@code ModelBlockRenderer}; a normal
 * Fabric install meshes chunks through Indigo's {@code AltModelBlockRendererImpl}, which does not
 * extend it (the first G08 screenshot showed grey terrain for exactly this reason). This mixin
 * mirrors the M5c Indigo hook: inject right after {@code tintQuad} and multiply the quad colour with
 * the per-block tint that {@link BatchCState#tintAt(int, int, int)} computes from the shadowed
 * {@code pos} field.
 *
 * <p>Three probes make a failed run diagnosable from the log alone (see
 * {@link BatchCTintDiagnostics}): the {@code tesselateBlock} entry point ("Indigo meshes blocks at
 * all"), the {@code transform} hook ("the quad transform runs"), and the vanilla
 * {@code putQuadWithTint} hook ("chunk meshing went through the vanilla renderer instead").
 */
@Environment(EnvType.CLIENT)
@Mixin(targets = "net.fabricmc.fabric.impl.client.indigo.renderer.render.AltModelBlockRendererImpl")
public abstract class BatchCIndigoTintMixin {

    /** The block being meshed, set by {@code tesselateBlock}. Thread-confined to a meshing worker. */
    @Shadow
    private BlockPos pos;

    /** The block state being meshed, set by {@code tesselateBlock} (never cleared). */
    @Shadow
    private BlockState blockState;

    /**
     * Probe: records that Indigo is the renderer meshing this chunk section. Fires before the quad
     * transform, so it separates "Indigo never runs" from "the transform stack is never reached".
     */
    @Inject(method = "tesselateBlock", at = @At("HEAD"))
    private void infinity$probeTesselate(
            QuadEmitter emitter,
            float x,
            float y,
            float z,
            BlockAndTintGetter level,
            BlockPos pos,
            BlockState state,
            BlockStateModel model,
            long seed,
            CallbackInfo ci) {
        if (RenderDiagnostics.ENABLED) BatchCTintDiagnostics.indigoTesselate(pos, state);
    }

    @Inject(
            method = "transform",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/fabricmc/fabric/impl/client/indigo/renderer/render/"
                            + "AltModelBlockRendererImpl;"
                            + "tintQuad(Lnet/fabricmc/fabric/api/client/renderer/v1/mesh/MutableQuadView;)V",
                    shift = At.Shift.AFTER))
    private void infinity$positionalTint(MutableQuadView quad, CallbackInfoReturnable<Boolean> cir) {
        BlockPos blockPos = this.pos;
        if (blockPos == null) {
            if (RenderDiagnostics.ENABLED) {
                BatchCTintDiagnostics.indigoQuad(null, this.blockState, quad.tintIndex(), quad.chunkLayer(),
                        BatchCState.NO_TINT, -1, -1);
            }
            return;
        }
        int before = RenderDiagnostics.ENABLED ? quad.color(0) : 0;
        int tint = BatchCState.tintAt(blockPos.getX(), blockPos.getY(), blockPos.getZ());
        if (tint != BatchCState.NO_TINT) {
            quad.multiplyColor(tint);
        }
        if (RenderDiagnostics.ENABLED) {
            BatchCTintDiagnostics.indigoQuad(blockPos, this.blockState, quad.tintIndex(), quad.chunkLayer(),
                    tint, before, quad.color(0));
        }
    }
}
