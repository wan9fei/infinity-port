package net.jhjack.infinity.worldgen.structure;

import java.util.List;
import net.jhjack.infinity.worldgen.SpawnFinder;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.jhjack.infinity.worldgen.random.Seeds;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;

/**
 * A vaulted gallery follows each house, tower or road. Neighbouring vaults merge by taking
 * the higher ceiling. The mask is computed from the original piece bounds, independent of
 * the order in which other chunks generate. All reads and writes stay in the current slice.
 */
public final class UndergroundChamber {
    private UndergroundChamber() {}

    private static final int MARGIN = 8;
    private static final BlockState AIR = Blocks.CAVE_AIR.defaultBlockState();

    public static void prepare(WorldGenLevel level, RandomNoiseChunkGenerator generator,
            List<StructurePiece> pieces, int floor, BoundingBox clip, ChunkPos pos, UndergroundLandmark landmark) {
        String type = landmark.typeName();
        boolean buried = type.equals("trail_ruins");
        if (landmark.mode() == LandmarkMode.UNDERGROUND) {
            carve(level, generator, pieces, floor, clip, pos);
        }
        // Keep the tower and dig site embedded even when its floor is hanging in the sky.
        // Floating buildings get a shallow footprint instead of columns down to minY.
        if (buried || (landmark.dense() && type.startsWith("village_"))
                || landmark.mode() == LandmarkMode.FLOATING
                && (type.startsWith("abandoned_camp_") || type.startsWith("village_")
                || type.endsWith("_pyramid") || type.equals("pillager_outpost") || type.equals("igloo"))) {
            foundationSlice(level, generator, pieces, floor, clip, pos, buried);
        }
    }

    private static void foundationSlice(WorldGenLevel level, RandomNoiseChunkGenerator generator,
            List<StructurePiece> pieces, int floor, BoundingBox clip, ChunkPos pos, boolean buried) {
        int x0 = pos.getMinBlockX(), z0 = pos.getMinBlockZ();
        int[] depths = new int[256];
        for (var piece : pieces) {
            var b = piece.getBoundingBox();
            int depth = buried ? Math.max(2, Math.min(40, floor - b.minY() + 1)) : 2;
            for (int z = Math.max(z0, b.minZ() - 1); z <= Math.min(z0 + 15, b.maxZ() + 1); z++) {
                for (int x = Math.max(x0, b.minX() - 1); x <= Math.min(x0 + 15, b.maxX() + 1); x++) {
                    int index = (z - z0) * 16 + x - x0;
                    depths[index] = Math.max(depths[index], depth);
                }
            }
        }
        var support = foundation(generator.settings().defaultBlock());
        var chunk = level.getChunk(pos.x(), pos.z());
        var cursor = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 256; i++) {
            int x = x0 + (i & 15), z = z0 + (i >>> 4);
            for (int y = floor - depths[i]; y < floor; y++) {
                if (!clip.isInside(cursor.set(x, y, z))) continue;
                var old = chunk.getBlockState(cursor);
                if (old.isAir() || !old.getFluidState().isEmpty() && !old.hasBlockEntity()) {
                    level.setBlock(cursor, support, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }
    }

    private static void carve(WorldGenLevel level, RandomNoiseChunkGenerator generator,
            List<StructurePiece> pieces, int floor, BoundingBox clip, ChunkPos pos) {
        int x0 = pos.getMinBlockX(), z0 = pos.getMinBlockZ();
        int[] heights = new int[256];
        boolean touched = false;
        for (StructurePiece piece : pieces) {
            BoundingBox b = piece.getBoundingBox();
            int west = Math.max(x0, b.minX() - MARGIN), east = Math.min(x0 + 15, b.maxX() + MARGIN);
            int north = Math.max(z0, b.minZ() - MARGIN), south = Math.min(z0 + 15, b.maxZ() + MARGIN);
            if (west > east || north > south) continue;
            int height = Math.max(10, b.maxY() - floor + 6);
            for (int z = north; z <= south; z++) {
                int dz = Math.max(0, Math.max(b.minZ() - z, z - b.maxZ()));
                for (int x = west; x <= east; x++) {
                    int dx = Math.max(0, Math.max(b.minX() - x, x - b.maxX()));
                    int r2 = dx * dx + dz * dz;
                    if (r2 >= MARGIN * MARGIN) continue;
                    int i = (z - z0) * 16 + x - x0;
                    int vault = (int) Math.round(height * Math.sqrt(1.0 - r2 / 64.0));
                    heights[i] = Math.max(heights[i], vault);
                    touched = true;
                }
            }
        }
        if (!touched) return;

        BlockState support = foundation(generator.settings().defaultBlock());
        var cursor = new BlockPos.MutableBlockPos();
        var chunk = level.getChunk(pos.x(), pos.z());
        int lo = Math.max(clip.minY(), floor - 4);
        for (int i = 0; i < 256; i++) {
            if (heights[i] == 0) continue;
            int x = x0 + (i & 15), z = z0 + (i >>> 4);
            if (x < clip.minX() || x > clip.maxX() || z < clip.minZ() || z > clip.maxZ()) continue;
            int top = Math.min(clip.maxY() - 1, floor + heights[i]);
            long hash = Seeds.mix64((long) x * 341873128712L + z * 132897987541L);
            // Leave occasional pinpoints of light in the rock above each gallery.
            boolean light = (hash & 127) == 0;
            for (int y = lo; y <= top + 1; y++) {
                var previous = chunk.getBlockState(cursor.set(x, y, z));
                if (previous.hasBlockEntity() || previous.is(Blocks.BEDROCK)
                        || previous.getDestroySpeed(chunk, cursor) < 0) continue;
                BlockState state;
                if (y < floor) {
                    if (previous.isSolidRender() && previous.getFluidState().isEmpty()
                            && !SpawnFinder.isHazard(previous)) continue;
                    state = support;
                } else if (y <= top) {
                    if (previous.isAir()) continue;
                    state = AIR;
                } else if (light && previous.isSolidRender()) {
                    state = Blocks.GLOWSTONE.defaultBlockState();
                } else if (previous.getBlock() instanceof FallingBlock || !previous.getFluidState().isEmpty()) {
                    state = support;
                } else continue;
                level.setBlock(cursor, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
    }

    private static BlockState foundation(BlockState state) {
        if (state.isSolidRender() && state.getFluidState().isEmpty() && !state.hasBlockEntity()
                && !(state.getBlock() instanceof FallingBlock) && !state.isSignalSource()
                && !state.isRandomlyTicking() && !SpawnFinder.isHazard(state)) return state;
        return Blocks.TUFF.defaultBlockState();
    }
}
