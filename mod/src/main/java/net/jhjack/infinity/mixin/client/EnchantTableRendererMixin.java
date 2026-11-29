package net.jhjack.infinity.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.client.EnchantTableBookBudget;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.EnchantTableRenderer;
import net.minecraft.client.renderer.blockentity.state.EnchantTableRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distance cull for the 26.3 enchanting-table book renderer (client only).
 *
 * <h2>Target (26.3 javap signature)</h2>
 *
 * <pre>
 * {@code
 * public class net.minecraft.client.renderer.blockentity.EnchantTableRenderer
 *       implements BlockEntityRenderer<EnchantingTableBlockEntity, EnchantTableRenderState> {
 *    public void submit(EnchantTableRenderState, PoseStack, SubmitNodeCollector, CameraRenderState);
 * }}
 * </pre>
 *
 * <p>There is also a bridge method with the erased {@code BlockEntityRenderState} parameter; the
 * explicit descriptor below selects the concrete override, exactly like
 * {@code EndGatewayBeamMixin} does for {@code TheEndGatewayRenderer#submit}.
 *
 * <h2>Why this renderer needs a cull</h2>
 *
 * <p>{@code EnchantTableRenderer} inherits {@code BlockEntityRenderer}'s defaults:
 * {@code getViewDistance() == 64} and a {@code shouldRender} that only tests the block centre
 * against that distance ({@code BlockEntityRenderer.java} lines 31-37). It therefore has
 * <b>no</b> explicit view distance (compare {@code TheEndGatewayRenderer#getViewDistance() == 256},
 * {@code BeaconRenderer}, which also overrides {@code shouldRender} to ignore Y) and, more
 * importantly, a 64-block sphere is far too large for a book that is 168 vertices of uncached
 * geometry: 26.3 re-runs {@code BookModel#setupAnim} plus a full {@code ModelPart#render} for every
 * table every frame, through {@code SubmitNodeCollector#submitModel}. A random
 * {@code infinity:dim_<id>} dimension can put thousands of enchanting tables inside those 64
 * blocks.
 *
 * <p>This injection is the second line of defence: the extraction hook
 * ({@code BlockEntityRenderDispatcherMixin}) already drops distant tables before their render state
 * exists, so this HEAD check only fires if the state came from another path; it keeps the renderer
 * itself correct. Cancelling skips the whole {@code submit} (pose stack transforms, the floating
 * animation, the {@code BookModel.State} allocation and the 168-vertex model submission). The block
 * itself is drawn by {@code BlockRenderDispatcher} from the chunk mesh and is <b>not</b> affected:
 * the table stays visible, only the floating book disappears.
 */
@Environment(EnvType.CLIENT)
@Mixin(EnchantTableRenderer.class)
public abstract class EnchantTableRendererMixin {

    /**
     * {@code submit(EnchantTableRenderState, PoseStack, SubmitNodeCollector, CameraRenderState)}.
     */
    private static final String SUBMIT =
            "submit(Lnet/minecraft/client/renderer/blockentity/state/EnchantTableRenderState;"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/SubmitNodeCollector;"
                    + "Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V";

    @Inject(method = SUBMIT, at = @At("HEAD"), cancellable = true)
    private void infinity$skipDistantBook(EnchantTableRenderState state, PoseStack poseStack,
                                          SubmitNodeCollector submitNodeCollector,
                                          CameraRenderState camera,
                                          CallbackInfo ci) {
        if (EnchantTableBookBudget.skipSubmit(state.blockPos, camera.pos)) {
            ci.cancel();
        }
    }
}
