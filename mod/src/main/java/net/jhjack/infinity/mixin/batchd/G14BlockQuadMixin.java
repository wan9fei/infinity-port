package net.jhjack.infinity.mixin.batchd;

import net.jhjack.infinity.client.batchd.G14TintState;

import com.mojang.blaze3d.vertex.QuadInstance;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.world.special.g14.G14ChannelFilter;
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
 * Applies 20w14's {@code G14#getExtraTint} to 26.3 block rendering: multiplies every block quad's
 * vertex colour by the current channel selector.
 *
 * <p>This is the same hook the M5c {@code ModelBlockRendererMixin} uses for the random dimensions'
 * {@code tintVariants}: by the time {@code putQuadWithTint} runs, the vanilla AO/grey light and the
 * biome tint are already in the shared {@link QuadInstance}, so multiplying here tints every quad of
 * every block. The two mixins do not interfere: the M5c one is a no-op in the hard-coded G14
 * dimensions ({@code ClientSpecCache} returns {@code null} for them) and this one is a no-op
 * everywhere else. Because the selector is {@code 0}/{@code 1} per channel, applying both would still
 * be idempotent.
 *
 * <p>Runs on chunk-meshing worker threads, hence the volatile snapshot in {@link G14TintState}.
 * {@code require = 0}: a renamed method disables the tint instead of crashing the client.
 */
@Environment(EnvType.CLIENT)
@Mixin(ModelBlockRenderer.class)
public abstract class G14BlockQuadMixin {

    /** The shared per-quad vertex colour buffer of the renderer. */
    @Shadow
    @Final
    private QuadInstance quadInstance;

    @Inject(method = "putQuadWithTint", at = @At("HEAD"), require = 0)
    private void infinity$g14BlockTint(BlockQuadOutput output, float x, float y, float z,
                                       BlockAndTintGetter level, BlockState state, BlockPos pos,
                                       BakedQuad quad, CallbackInfo ci) {
        float[] selector = G14TintState.selector();
        if (selector == null) {
            return;
        }
        this.quadInstance.multiplyColor(G14ChannelFilter.argb(selector));
    }
}
