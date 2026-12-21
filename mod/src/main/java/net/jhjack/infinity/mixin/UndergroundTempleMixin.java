package net.jhjack.infinity.mixin;

import net.jhjack.infinity.worldgen.structure.UndergroundLandmark;
import net.minecraft.world.level.levelgen.structure.ScatteredFeaturePiece;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ScatteredFeaturePiece.class)
abstract class UndergroundTempleMixin {
    // Vanilla's heightPosition cache considers negative Y uninitialised. Skip re-anchoring
    // for these already positioned pieces even on a new chunk or after a world reload.
    @Inject(method = {"updateAverageGroundHeight", "updateHeightPositionToLowestGroundHeight"},
            at = @At("HEAD"), cancellable = true, require = 2)
    private void infinity$keepAnchor(CallbackInfoReturnable<Boolean> cir) {
        if (UndergroundLandmark.FLOOR.isBound()) cir.setReturnValue(true);
    }
}
