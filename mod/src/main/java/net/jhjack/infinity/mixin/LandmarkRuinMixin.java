package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.jhjack.infinity.worldgen.structure.LandmarkPlacement;
import net.minecraft.world.level.levelgen.structure.structures.OceanRuinPieces;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(OceanRuinPieces.OceanRuinPiece.class)
abstract class LandmarkRuinMixin {
    // The drowned marker would otherwise introduce a water source in every dry underground ruin.
    @ModifyExpressionValue(method = "handleDataMarker", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/ServerLevelAccessor;getSeaLevel()I"))
    private int infinity$dryMarker(int vanilla) {
        return LandmarkPlacement.active() ? Integer.MIN_VALUE : vanilla;
    }
}
