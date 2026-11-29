package net.jhjack.infinity.mixin.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.client.EnchantTableBookBudget;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.world.level.block.entity.EnchantingTableBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Frame boundary + pre-allocation cull for dense enchanting-table books (client only).
 *
 * <h2>26.3 pipeline (source evidence)</h2>
 *
 * <pre>
 * LevelExtractor#extract
 *   LevelRenderer#blockEntityRenderDispatcher().prepare(cameraPos)      // once per frame
 *   LevelExtractor#extractVisibleBlockEntities
 *      for (BlockEntity be : section.getSectionMesh().getRenderableBlockEntities())
 *          dispatcher.tryExtractRenderState(be, ...)                   // shouldRender + create/extract
 *   ...
 * LevelRenderer#submitFeatures -> submitBlockEntities
 *      for (BlockEntityRenderState state : levelRenderState.blockEntityRenderStates)
 *          dispatcher.submit(state, ...)                               // renderer.submit
 * </pre>
 *
 * <p>Two injections:
 *
 * <ol>
 *   <li>{@code prepare} HEAD -&gt; {@link EnchantTableBookBudget#beginFrame}: resets the per-frame
 *       book budget and the {@code [clientperf]} statistics exactly once per frame, right before
 *       the extraction pass that consumes it. {@code prepare} is called from
 *       {@code LevelExtractor.extract} line 137; no other caller.</li>
 *   <li>{@code tryExtractRenderState} HEAD -&gt; {@link EnchantTableBookBudget#skipExtraction} for
 *       {@code EnchantingTableBlockEntity}: returns {@code null} <b>before</b>
 *       {@code createRenderState()} and {@code extractRenderState()}, so a culled table allocates
 *       no render state and does not pay {@code BlockEntityRenderState.extractBase}'s
 *       {@code LightCoordsUtil.getLightCoords} (two light-engine queries per table per frame).</li>
 * </ol>
 *
 * <p>The method descriptor uses the erased generic signature javap reports for 26.3:
 *
 * <pre>
 * tryExtractRenderState(BlockEntity, float, ModelFeatureRenderer$CrumblingOverlay, boolean)
 *     -&gt; BlockEntityRenderState
 * </pre>
 */
@Environment(EnvType.CLIENT)
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherMixin {

    /** {@code prepare(Vec3)} - called once per frame from the level extractor. */
    private static final String PREPARE = "prepare(Lnet/minecraft/world/phys/Vec3;)V";

    /**
     * {@code tryExtractRenderState(BlockEntity, float, CrumblingOverlay, boolean)}
     * (erased generic return type {@code BlockEntityRenderState}).
     */
    private static final String TRY_EXTRACT =
            "tryExtractRenderState(Lnet/minecraft/world/level/block/entity/BlockEntity;"
                    + "F"
                    + "Lnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;"
                    + "Z"
                    + ")Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;";

    /** The camera position of the current frame; the same value the vanilla shouldRender test uses. */
    @Shadow
    private Vec3 cameraPos;

    @Inject(method = PREPARE, at = @At("HEAD"))
    private void infinity$beginBookBudgetFrame(Vec3 cameraPosition, CallbackInfo ci) {
        EnchantTableBookBudget.beginFrame(cameraPosition);
    }

    @Inject(method = TRY_EXTRACT, at = @At("HEAD"), cancellable = true)
    private void infinity$cullDenseEnchantingTables(BlockEntity blockEntity, float partialTicks,
                                                    ModelFeatureRenderer.CrumblingOverlay breakProgress,
                                                    boolean isGloballyRendered,
                                                    CallbackInfoReturnable<BlockEntityRenderState> cir) {
        if (blockEntity instanceof EnchantingTableBlockEntity
                && EnchantTableBookBudget.skipExtraction(blockEntity.getBlockPos(), this.cameraPos)) {
            cir.setReturnValue(null);
        }
    }
}
