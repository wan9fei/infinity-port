package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import java.util.List;
import net.jhjack.infinity.worldgen.structure.LandmarkPlacement;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(OceanMonumentPieces.MonumentBuilding.class)
abstract class LandmarkMonumentMixin implements LandmarkPlacement.Rooms {
    @Shadow @Final private List<? extends StructurePiece> childPieces;
    // MonumentBuilding's constructor always builds the graph relative to a shell starting at Y=39.
    @Unique private int infinity$roomBase = 39;

    @Override
    public void infinity$alignRooms(int floor) {
        int dy = floor - infinity$roomBase;
        if (dy == 0) return;
        for (var room : childPieces) room.move(0, dy, 0);
        infinity$roomBase = floor;
    }

    // Vanilla clears from the base through max(64, sea level), sometimes hundreds of blocks.
    @ModifyExpressionValue(method = "postProcess", at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(II)I"))
    private int infinity$limitClearing(int original) {
        return LandmarkPlacement.active() ? ((StructurePiece) (Object) this).getBoundingBox().minY() + 25 : original;
    }
}
