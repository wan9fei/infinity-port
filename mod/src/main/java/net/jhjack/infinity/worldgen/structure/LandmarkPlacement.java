package net.jhjack.infinity.worldgen.structure;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentStructure;

/** Helpers shared by the narrowly scoped vanilla piece adapters. */
public final class LandmarkPlacement {
    private LandmarkPlacement() {}

    public static boolean active() {
        return UndergroundLandmark.PLACEMENT.isBound() && UndergroundLandmark.FLOOR.isBound();
    }

    public static boolean floating() {
        return active() && UndergroundLandmark.PLACEMENT.get() == LandmarkMode.FLOATING;
    }

    // Full-height supports can turn a floating fortress into a solid column.
    public static int foundationLimit(int vanilla) {
        return floating() ? Math.max(vanilla, UndergroundLandmark.FLOOR.get() - 5) : vanilla;
    }

    /** Implemented by the monument shell. Its children are absent from the structure's piece list. */
    public interface Rooms {
        void infinity$alignRooms(int floor);
    }

    /** Optional finishing pass on the same clipped template slice as the portal itself. */
    public interface PortalApron {
        void infinity$portalApron(WorldGenLevel level, RandomSource random, BoundingBox box, BoundingBox clip);
    }

    /**
     * Vanilla regenerates the room graph only for a direct OceanMonumentStructure. A wrapper
     * serializes the same empty shell. Reuse the original seed, chunk, orientation and XY
     * origin, then restore the saved vertical move before the new start publishes the rooms.
     */
    public static StructureStart restoreMonument(StructureStart start, long seed) {
        if (!(start.getStructure() instanceof UndergroundLandmark) || start.getPieces().size() != 1) return start;
        var first = start.getPieces().getFirst();
        if (!(first instanceof OceanMonumentPieces.MonumentBuilding)) return start;
        var chunk = start.getChunkPos();
        var pieces = OceanMonumentStructure.regeneratePiecesAfterLoad(chunk, seed,
                new PiecesContainer(start.getPieces()));
        StructurePiece building = pieces.pieces().getFirst();
        building.move(0, first.getBoundingBox().minY() - building.getBoundingBox().minY(), 0);
        return new StructureStart(start.getStructure(), chunk, start.getReferences(), pieces);
    }
}
