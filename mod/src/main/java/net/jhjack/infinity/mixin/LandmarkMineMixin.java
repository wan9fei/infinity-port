package net.jhjack.infinity.mixin;

import net.jhjack.infinity.worldgen.structure.LandmarkPlacement;
import net.minecraft.world.level.levelgen.structure.structures.MineshaftPieces;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MineshaftPieces.MineShaftCorridor.class)
abstract class LandmarkMineMixin {
    // An airborne corridor should not attach itself to an unrelated island overhead.
    @Inject(method = "fillPillarDownOrChainUp", at = @At("HEAD"), cancellable = true)
    private void infinity$freeStanding(CallbackInfo ci) {
        if (LandmarkPlacement.floating()) ci.cancel();
    }
}
