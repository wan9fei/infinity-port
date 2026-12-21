package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.jhjack.infinity.worldgen.structure.UndergroundChamber;
import net.jhjack.infinity.worldgen.structure.UndergroundLandmark;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.spongepowered.asm.mixin.Mixin;

/** Scope projection strictly to one underground structure, including its afterPlace hook. */
@Mixin(StructureStart.class)
abstract class UndergroundStartMixin {
    @WrapMethod(method = "placeInChunk")
    private void infinity$placeCavern(WorldGenLevel level, StructureManager structures, ChunkGenerator generator,
            RandomSource random, BoundingBox bounds, ChunkPos pos, Operation<Void> original) {
        StructureStart self = (StructureStart) (Object) this;
        if (self.getStructure() instanceof UndergroundLandmark landmark && !self.getPieces().isEmpty()
                && generator instanceof RandomNoiseChunkGenerator noise) {
            var pieces = self.getPieces();
            int floor = landmark.floor(pieces);
            UndergroundChamber.prepare(level, noise, pieces, floor, bounds, pos, landmark);
            ScopedValue.where(UndergroundLandmark.FLOOR, floor)
                    .where(UndergroundLandmark.PLACEMENT, landmark.mode()).run(
                    () -> original.call(level, structures, generator, random, bounds, pos));
        } else original.call(level, structures, generator, random, bounds, pos);
    }
}
