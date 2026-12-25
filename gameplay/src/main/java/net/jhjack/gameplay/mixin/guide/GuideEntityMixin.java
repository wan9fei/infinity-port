package net.jhjack.gameplay.mixin.guide;

import net.jhjack.gameplay.speedrun.client.CollectionHighlight;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelExtractor.class)
abstract class GuideEntityMixin {
    @Inject(method = "extractEntity", at = @At("RETURN"))
    private void gameplay$highlightTarget(Entity entity, float partialTick,
                                          CallbackInfoReturnable<EntityRenderState> result) {
        var state = result.getReturnValue();
        if (state.outlineColor == 0 && CollectionHighlight.glow(entity))
            state.outlineColor = CollectionHighlight.GOLD;
    }
}
