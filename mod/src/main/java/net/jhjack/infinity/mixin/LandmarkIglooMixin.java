package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.jhjack.infinity.worldgen.structure.LandmarkPlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.structures.IglooPieces;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(IglooPieces.IglooPiece.class)
abstract class LandmarkIglooMixin {
    // Vanilla shifts each template by height - GENERATION_HEIGHT - 1. Preserve the exact
    // relative offsets of the already translated upper room, shaft and laboratory.
    @WrapOperation(method = "postProcess", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/WorldGenLevel;getHeight(Lnet/minecraft/world/level/levelgen/Heightmap$Types;II)I"))
    private int infinity$keepShaft(WorldGenLevel level, Heightmap.Types map, int x, int z, Operation<Integer> vanilla) {
        return LandmarkPlacement.active() ? IglooPieces.GENERATION_HEIGHT + 1 : vanilla.call(level, map, x, z);
    }

    // Only the chunk containing the shaft decides whether to cover its opening with snow.
    @WrapOperation(method = "postProcess", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/WorldGenLevel;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState infinity$localHatch(WorldGenLevel level, BlockPos pos, Operation<BlockState> vanilla,
                                            @Local(argsOnly = true) BoundingBox clip) {
        if (LandmarkPlacement.active() && !clip.isInside(pos)) return Blocks.AIR.defaultBlockState();
        return vanilla.call(level, pos);
    }
}
