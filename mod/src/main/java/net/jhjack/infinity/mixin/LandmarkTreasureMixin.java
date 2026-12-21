package net.jhjack.infinity.mixin;

import net.jhjack.infinity.worldgen.structure.LandmarkPlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.levelgen.structure.structures.BuriedTreasurePieces;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BuriedTreasurePieces.BuriedTreasurePiece.class)
abstract class LandmarkTreasureMixin extends StructurePiece {
    private LandmarkTreasureMixin(StructurePieceType type, int depth, BoundingBox box) { super(type, depth, box); }

    @Inject(method = "postProcess", at = @At("HEAD"), cancellable = true)
    private void infinity$buryAtAnchor(WorldGenLevel level, StructureManager structures, ChunkGenerator generator,
                                       RandomSource random, BoundingBox clip, ChunkPos chunk, BlockPos anchor,
                                       CallbackInfo ci) {
        if (!LandmarkPlacement.active()) return;
        ci.cancel();
        // Vanilla searches down to one of five overworld stones. None need exist here.
        var box = getBoundingBox();
        var chest = new BlockPos(box.minX(), box.minY(), box.minZ());
        if (!clip.isInside(chest)) return;
        var previous = level.getBlockState(chest);
        if (previous.hasBlockEntity() || previous.getDestroySpeed(level, chest) < 0) return;
        for (Direction face : Direction.values()) {
            var side = chest.relative(face);
            if (!clip.isInside(side)) continue;
            var block = level.getBlockState(side);
            if (!block.isAir() && !block.liquid()) continue;
            level.setBlock(side, (face == Direction.UP ? Blocks.SAND : Blocks.SANDSTONE).defaultBlockState(), 2);
        }
        // A fixed orientation avoids looking into adjacent chunks merely to choose a facing.
        createChest(level, clip, random, chest, BuiltInLootTables.BURIED_TREASURE, Blocks.CHEST.defaultBlockState());
    }
}
