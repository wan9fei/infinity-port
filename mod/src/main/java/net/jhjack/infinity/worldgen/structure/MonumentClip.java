package net.jhjack.infinity.worldgen.structure;

import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Inverse of StructurePiece.getWorldX/Z for horizontal facings. The vanilla
 * water box can extend beyond the piece's own bounds, so intersect only with
 * the current processing clip. Keep the original vertical range.
 */
public record MonumentClip(int minX, int minZ, int maxX, int maxZ) {
    public static MonumentClip local(BoundingBox piece, Direction facing, BoundingBox clip) {
        return switch (facing) {
            case NORTH -> new MonumentClip(clip.minX() - piece.minX(), piece.maxZ() - clip.maxZ(),
                    clip.maxX() - piece.minX(), piece.maxZ() - clip.minZ());
            case SOUTH -> new MonumentClip(clip.minX() - piece.minX(), clip.minZ() - piece.minZ(),
                    clip.maxX() - piece.minX(), clip.maxZ() - piece.minZ());
            case WEST -> new MonumentClip(clip.minZ() - piece.minZ(), piece.maxX() - clip.maxX(),
                    clip.maxZ() - piece.minZ(), piece.maxX() - clip.minX());
            case EAST -> new MonumentClip(clip.minZ() - piece.minZ(), clip.minX() - piece.minX(),
                    clip.maxZ() - piece.minZ(), clip.maxX() - piece.minX());
            default -> throw new IllegalArgumentException("expected a horizontal monument");
        };
    }
}
