package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.jhjack.infinity.server.RandomDimensions;
import net.jhjack.infinity.worldgen.structure.MonumentClip;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(targets = "net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces$OceanMonumentPiece")
abstract class MonumentWaterMixin {
    // No random draws in this loop. Outside the clip vanilla getBlock returns air
    // and placeBlock returns immediately. Thousands of these iterations per chunk
    // are particularly expensive in packed dimensions containing many monuments.
    @WrapMethod(method = "generateWaterBox", require = 0)
    private void infinity$clipWater(WorldGenLevel level, BoundingBox bounds, int x0, int y0, int z0,
                                    int x1, int y1, int z1, Operation<Void> original) {
        StructurePiece piece = (StructurePiece) (Object) this;
        var facing = piece.getOrientation();
        if (facing != null && facing.getAxis().isHorizontal() && RandomDimensions.isRandomDimension(level)) {
            var clip = MonumentClip.local(piece.getBoundingBox(), facing, bounds);
            x0 = Math.max(clip.minX(), x0);
            z0 = Math.max(clip.minZ(), z0);
            x1 = Math.min(clip.maxX(), x1);
            z1 = Math.min(clip.maxZ(), z1);
            if (x0 > x1 || z0 > z1) return;
        }
        original.call(level, bounds, x0, y0, z0, x1, y1, z1);
    }
}
