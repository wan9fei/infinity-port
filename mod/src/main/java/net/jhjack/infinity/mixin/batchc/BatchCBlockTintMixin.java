package net.jhjack.infinity.mixin.batchc;

import net.jhjack.infinity.client.batchc.BatchCState;
import net.jhjack.infinity.client.RenderDiagnostics;
import net.jhjack.infinity.client.batchc.BatchCTintDiagnostics;

import com.mojang.blaze3d.vertex.QuadInstance;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies batch C's <b>per-position</b> block tint: G08's four quadrants, G09's 3-D checkerboard and
 * G11's radial darkness.
 *
 * <p>Where the existing M5c {@code ModelBlockRendererMixin} multiplies a per-dimension table indexed
 * by block-state id, these three dimensions need the block <b>position</b>: the multiplier changes
 * every block (checkerboard), every quadrant (colors) or with distance from the origin (darkness).
 * The hook is the same one 20w14 used — {@code getExtraTint(BlockState, BlockPos)} in
 * {@code ModelBlockRenderer} — mapped onto 26.3's {@code ModelBlockRenderer#putQuadWithTint}, which
 * runs after the vanilla AO/light colours have been written into the shared {@link QuadInstance} and
 * before the quad is emitted, so multiplying there is exactly a vertex-colour multiplier.
 *
 * <p>{@link BatchCState#tintAt(int, int, int)} is a single volatile read plus one comparison outside
 * G08/G09/G11 ({@link BatchCState#NO_TINT}), so this injection costs nothing in other dimensions.
 * Chunk meshing is multi-threaded; {@link BatchCState} is written on the client thread only (see
 * {@code BatchCLevelMixin} / {@code BatchCBlacklightMixin}).
 *
 * <p><b>Compatibility.</b> Sodium replaces {@code ModelBlockRenderer}, so this hook is not visible
 * under Sodium/Iris; fluids are rendered by {@code FluidRenderer} (not routed through this method),
 * so G08's water/lava darkening in the green/blue quadrants is not reproduced. Both limitations are
 * recorded in {@code BATCH-C-REPORT.md}.
 */
@Environment(EnvType.CLIENT)
@Mixin(ModelBlockRenderer.class)
public abstract class BatchCBlockTintMixin {

    /** The shared per-quad vertex colour/light buffer. */
    @Shadow
    @Final
    private QuadInstance quadInstance;

    @Inject(method = "putQuadWithTint", at = @At("HEAD"))
    private void infinity$positionalBlockTint(
            BlockQuadOutput output,
            float x,
            float y,
            float z,
            BlockAndTintGetter level,
            BlockState state,
            BlockPos pos,
            BakedQuad quad,
            CallbackInfo ci) {
        int before = RenderDiagnostics.ENABLED ? this.quadInstance.getColor(0) : 0;
        int tint = BatchCState.tintAt(pos.getX(), pos.getY(), pos.getZ());
        if (tint != BatchCState.NO_TINT) {
            this.quadInstance.multiplyColor(tint);
        }
        if (RenderDiagnostics.ENABLED) {
            BatchCTintDiagnostics.vanillaQuad(pos, state, tint, before, this.quadInstance.getColor(0));
        }
    }
}
