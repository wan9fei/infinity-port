package net.jhjack.infinity.mixin;

import net.jhjack.infinity.worldgen.structure.LandmarkPlacement;
import net.jhjack.infinity.worldgen.structure.UndergroundLandmark;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(StructureStart.class)
abstract class LandmarkStartMixin {
    // Generation and NBT restoration both finish moving the shell before the start is constructed.
    @Inject(method = "<init>", at = @At("RETURN"))
    private void infinity$moveRooms(Structure structure, ChunkPos pos, int references, PiecesContainer pieces,
                                    CallbackInfo ci) {
        if (structure instanceof UndergroundLandmark && !pieces.isEmpty()
                && pieces.pieces().getFirst() instanceof LandmarkPlacement.Rooms rooms) {
            rooms.infinity$alignRooms(pieces.pieces().getFirst().getBoundingBox().minY());
        }
    }

    @Inject(method = "loadStaticStart", at = @At("RETURN"), cancellable = true)
    private static void infinity$reloadRooms(StructurePieceSerializationContext context, CompoundTag tag, long seed,
                                             CallbackInfoReturnable<StructureStart> cir) {
        var start = cir.getReturnValue();
        if (start == null || !(start.getStructure() instanceof UndergroundLandmark)) return;
        var restored = LandmarkPlacement.restoreMonument(start, seed);
        if (restored != start) cir.setReturnValue(restored);
    }
}
