package net.jhjack.infinity.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.client.ClientSpecCache;
import net.jhjack.infinity.client.TintTable;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies 20w14's per-living-entity extra tint ({@code getEntityExtraTint}) to 26.3 entities.
 *
 * <p>20w14 passed {@code tintVariants[ENTITY_TYPE.getId(entity.getType()) % length]} as the model
 * colour in {@code LivingEntityRenderer}. 26.3 funnels that exact value through
 * {@code LivingEntityRenderer#submit}:
 *
 * <pre>{@code
 * int tintedColor = ARGB.multiply(baseColor, this.getModelTint(state));
 * }</pre>
 *
 * <p>so modifying argument 1 of that {@code ARGB.multiply} is the direct equivalent: it covers the
 * default {@code getModelTint} <i>and</i> the renderer overrides ({@code WolfRenderer},
 * {@code TropicalFishRenderer}), which a hook on {@code getModelTint} itself would miss. The entity
 * type is taken from the render state captured at {@code submit} HEAD; the registry id comes from
 * 26.3's {@code BuiltInRegistries.ENTITY_TYPE} (same registry as 20w14, different ordering - see
 * {@link TintTable}).
 *
 * <p>Everything is left untouched when {@link ClientSpecCache#tintVariants()} is {@code null}
 * (non-infinity dimension, dimension without {@code tintVariants}, or
 * {@code -Dinfinity.render.tint=false}). Non-living entities (items, arrows, boats, ...) are not
 * routed through {@code LivingEntityRenderer} and are outside 20w14's {@code LivingEntity} type
 * bound anyway.
 */
@Environment(EnvType.CLIENT)
@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin {

    /** The state of the entity currently being submitted (render thread only). */
    @Unique
    private EntityRenderState infinity$currentState;

    @Inject(method = "submit", at = @At("HEAD"))
    private void infinity$captureState(
            LivingEntityRenderState state,
            PoseStack poseStack,
            SubmitNodeCollector submitNodeCollector,
            CameraRenderState camera,
            CallbackInfo ci) {
        this.infinity$currentState = state;
    }

    @ModifyArg(
            method = "submit",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ARGB;multiply(II)I"),
            index = 1)
    private int infinity$entityExtraTint(int modelTint) {
        float[] variants = ClientSpecCache.tintVariants();
        EntityRenderState state = this.infinity$currentState;
        if (variants == null || state == null || state.entityType == null) {
            return modelTint;
        }
        int registryId = BuiltInRegistries.ENTITY_TYPE.getId(state.entityType);
        if (registryId < 0) {
            return modelTint;
        }
        return TintTable.apply(modelTint, variants, registryId);
    }
}
