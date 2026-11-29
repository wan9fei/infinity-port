package net.jhjack.infinity.mixin.batche;

import net.jhjack.infinity.client.batche.G25WallTint;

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
 * 20w14inf {@code G25} ({@code /warp wall}): the per-block red/blue half tint.
 *
 * <h2>Original</h2>
 * {@code G25.getExtraTint(BlockState state, BlockPos pos)} returns {@code (1,0,0)} for
 * {@code pos.getX() > 0}, {@code (0,0,1)} for {@code pos.getX() < 0} and the inherited vector
 * otherwise. 20w14 multiplied every block vertex colour by that vector in
 * {@code ModelBlockRenderer} — the same place the M5c per-block random tint hook already targets.
 *
 * <h2>26.3 hook</h2>
 * {@code ModelBlockRenderer#putQuadWithTint} runs after {@code BlockModelLighter} wrote the AO/light
 * colours into the shared {@link QuadInstance}, so multiplying the instance at {@code HEAD} tints
 * every quad of the block — including flat and tint-index-less ones, which a
 * {@code BlockColors#getColor} hook could not reach. This is the identical injection point and
 * signature as the existing {@code mixin/client/ModelBlockRendererMixin}; the two never overlap
 * because one is keyed on a random dimension's {@code tintVariants} and this one on the {@code wall}
 * id.
 *
 * <p>Only the tint is client side: the wall and the door are server terrain (see
 * {@code G25WallGenerator}). Known limitation: fluids are rendered by {@code FluidRenderer}, which
 * 26.3 does not route through this method, so the original's "the blue half turns water black" is not
 * reproduced (the M5c report lists the same limitation for fluid tints).
 */
@Environment(EnvType.CLIENT)
@Mixin(ModelBlockRenderer.class)
public abstract class G25WallBlockTintMixin {

    /** The shared per-quad vertex colour/light buffer (same field the M5c hook shadows). */
    @Shadow
    @Final
    private QuadInstance quadInstance;

    @Inject(method = "putQuadWithTint", at = @At("HEAD"))
    private void infinity$wallHalfTint(
            BlockQuadOutput output,
            float x,
            float y,
            float z,
            BlockAndTintGetter level,
            BlockState state,
            BlockPos pos,
            BakedQuad quad,
            CallbackInfo ci) {
        if (!G25WallTint.active()) {
            return;
        }
        int tint = G25WallTint.tintFor(pos.getX());
        if (G25WallTint.isTinted(tint)) {
            this.quadInstance.multiplyColor(tint);
        }
    }
}
