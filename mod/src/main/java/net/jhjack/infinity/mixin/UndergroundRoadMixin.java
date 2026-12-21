package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.jhjack.infinity.worldgen.structure.UndergroundLandmark;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.templatesystem.GravityProcessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GravityProcessor.class)
abstract class UndergroundRoadMixin {
    @WrapOperation(method = "processBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/LevelReader;getHeight(Lnet/minecraft/world/level/levelgen/Heightmap$Types;II)I"))
    private int infinity$roadHeight(LevelReader level, Heightmap.Types map, int x, int z, Operation<Integer> vanilla) {
        return UndergroundLandmark.FLOOR.isBound() ? UndergroundLandmark.FLOOR.get() : vanilla.call(level, map, x, z);
    }
}
