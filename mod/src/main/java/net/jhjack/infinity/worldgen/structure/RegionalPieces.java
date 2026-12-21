package net.jhjack.infinity.worldgen.structure;

import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.structures.DesertPyramidPiece;
import net.minecraft.world.level.levelgen.structure.structures.JungleTemplePiece;
import net.minecraft.world.level.levelgen.structure.structures.NetherFossilPieces;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces;
import net.minecraft.world.level.levelgen.structure.structures.SwampHutPiece;

/** Build vanilla pieces against a flat reference plane, then move the entire assembly once.
 * The model is independent of real terrain, so caves, oceans and empty columns can all host it. */
public final class RegionalPieces {
    private static final int PLANE = 80;
    private static final LevelHeightAccessor HEIGHTS = LevelHeightAccessor.create(-64, 384);
    public static final ScopedValue<NoiseColumn> MODEL = ScopedValue.newInstance();

    private RegionalPieces() {}

    static StructurePiecesBuilder build(String name, Structure delegate, Structure.GenerationContext ctx) {
        int x = ctx.chunkPos().getMinBlockX(), z = ctx.chunkPos().getMinBlockZ();
        var pieces = new StructurePiecesBuilder();
        switch (name) {
            case "desert_pyramid" -> pieces.addPiece(new DesertPyramidPiece(ctx.random(), x, z));
            case "jungle_pyramid" -> pieces.addPiece(new JungleTemplePiece(ctx.random(), x, z));
            case "swamp_hut" -> pieces.addPiece(new SwampHutPiece(ctx.random(), x, z));
            case "nether_fossil" -> NetherFossilPieces.addPieces(ctx.structureTemplateManager(), pieces,
                    ctx.random(), new BlockPos(x + 8, PLANE, z + 8));
            case "monument" -> {
                var facing = Direction.Plane.HORIZONTAL.getRandomDirection(ctx.random());
                pieces.addPiece(new OceanMonumentPieces.MonumentBuilding(ctx.random(), x - 29, z - 29, facing));
            }
            default -> {
                // Only the anchor biome participates in the draw. Vanilla pools must not re-roll
                // because their original start Y is below this particular dimension's build box.
                var model = new Structure.GenerationContext(ctx.registryAccess(), ctx.chunkGenerator(),
                        ctx.biomeSource(), ctx.climateSampler(), ctx.randomState(), ctx.structureTemplateManager(),
                        ctx.seed(), ctx.chunkPos(), HEIGHTS, biome -> true);
                BlockState[] flat = new BlockState[384];
                Arrays.fill(flat, 0, PLANE + 64, Blocks.STONE.defaultBlockState());
                Arrays.fill(flat, PLANE + 64, flat.length, Blocks.AIR.defaultBlockState());
                // Resolve lazy jigsaw expansion before either scope ends.
                return ScopedValue.where(MODEL, new NoiseColumn(-64, flat))
                        .where(UndergroundLandmark.FLOOR, PLANE)
                        .call(() -> delegate.findValidGenerationPoint(model)
                                .map(Structure.GenerationStub::getPiecesBuilder).orElse(null));
            }
        }
        return pieces;
    }

    /** Recover a ground plane from serialized pieces; never use the current chunk's heightmap. */
    static int floor(String name, List<StructurePiece> pieces) {
        if (name.equals("buried_treasure")) return pieces.getFirst().getBoundingBox().minY() + 1;
        if (name.equals("igloo")) return pieces.getLast().getBoundingBox().minY() + 1;
        if (name.startsWith("village_") || name.startsWith("abandoned_camp_")
                || name.equals("pillager_outpost") || name.equals("trail_ruins")) {
            var first = pieces.getFirst();
            int surface = first.getBoundingBox().minY()
                    + (first instanceof PoolElementStructurePiece jigsaw ? jigsaw.getGroundLevelDelta() : 0);
            return name.equals("trail_ruins") ? surface + 15 : surface;
        }
        int min = Integer.MAX_VALUE;
        for (var piece : pieces) min = Math.min(min, piece.getBoundingBox().minY());
        return min;
    }
}
