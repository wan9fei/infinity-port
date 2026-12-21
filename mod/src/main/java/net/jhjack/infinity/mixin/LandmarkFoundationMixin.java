package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.jhjack.infinity.worldgen.structure.LandmarkPlacement;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.structures.MineshaftPieces;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin({StructurePiece.class, MineshaftPieces.MineShaftCorridor.class})
abstract class LandmarkFoundationMixin {
    @ModifyExpressionValue(method = "fillColumnDown", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/WorldGenLevel;getMinY()I"))
    private int infinity$limitSupports(int vanilla) {
        return LandmarkPlacement.foundationLimit(vanilla);
    }
}
