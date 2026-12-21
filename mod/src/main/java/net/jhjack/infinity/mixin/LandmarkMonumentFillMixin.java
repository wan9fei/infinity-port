package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.jhjack.infinity.worldgen.structure.LandmarkPlacement;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Carve dry rooms above or below ground. Keep the block comparison for ceilings in sync
 * with the cavity fill, so the roof still exists without introducing flowing water. */
@Mixin(targets = "net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces$OceanMonumentPiece")
abstract class LandmarkMonumentFillMixin {
    @ModifyExpressionValue(method = {"generateWaterBox", "generateBoxOnFillOnly"},
            at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/levelgen/structure/structures/"
                    + "OceanMonumentPieces$OceanMonumentPiece;FILL_BLOCK:Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState infinity$dryRooms(BlockState vanilla) {
        return LandmarkPlacement.active() ? Blocks.AIR.defaultBlockState() : vanilla;
    }
}
