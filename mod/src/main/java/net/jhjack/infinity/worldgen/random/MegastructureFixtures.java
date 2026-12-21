package net.jhjack.infinity.worldgen.random;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

/** Per-chunk alternatives for lamps that need backing, water, particles or ticking block entities. */
final class MegastructureFixtures {
    private final ChunkAccess chunk;
    private final MegastructureBiomes.Window window;
    private final LongArrayList fittings = new LongArrayList();

    MegastructureFixtures(ChunkAccess chunk, MegastructureBiomes.Window window) {
        this.chunk = chunk;
        this.window = window;
    }

    void place(BlockPos pos, BlockState[] uniform, int slot) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        BlockState state = window.at(uniform, x, y, z, slot);
        if (slot == CityColumn.LAMP && !MegastructureLights.stable(state)) {
            // A continuous luminous strip must still support the walkway. Resolve fittings
            // only after its neighbours exist, without loading or updating other chunks.
            fittings.add(pos.asLong());
            state = window.at(uniform, x, y, z, CityColumn.BACKING_LIGHT);
        }
        chunk.setBlockState(pos, state);
    }

    void finish() {
        if (fittings.isEmpty()) return;
        var pos = new BlockPos.MutableBlockPos();
        var counts = new byte[chunk.getSectionsCount()];
        boolean specialPlaced = false;
        for (int i = 0; i < fittings.size(); i++) {
            pos.set(fittings.getLong(i));
            int section = chunk.getSectionIndex(pos.getY());
            if (counts[section] >= 4) continue;
            int x = pos.getX(), z = pos.getZ();
            var light = window.at(window.uniformColumn(x, z), x, pos.getY(), z, CityColumn.LAMP);
            boolean special = light.hasBlockEntity() || !light.getFluidState().isEmpty()
                    || light.is(Blocks.RESPAWN_ANCHOR) || light.is(Blocks.DRAGON_EGG);
            if (special && specialPlaced || !supported(chunk, pos, light)) continue;
            counts[section]++;
            specialPlaced |= special;
            chunk.setBlockState(pos, light);
            if (light.hasBlockEntity()) {
                // Same deferred construction marker as vanilla WorldGenRegion.setBlock.
                var tag = new CompoundTag();
                tag.putInt("x", x);
                tag.putInt("y", pos.getY());
                tag.putInt("z", z);
                tag.putString("id", "DUMMY");
                chunk.setBlockEntityNbt(tag);
            }
        }
    }

    static boolean supported(ChunkAccess chunk, BlockPos pos, BlockState light) {
        if (light.is(Blocks.CAVE_VINES)) {
            var above = pos.above();
            return chunk.getBlockState(above).isFaceSturdy(chunk, above, Direction.DOWN);
        }
        if (light.isCollisionShapeFullBlock(chunk, pos) && !light.is(Blocks.DRAGON_EGG)) return true;
        var below = pos.below();
        var floor = chunk.getBlockState(below);
        if (!floor.isFaceSturdy(chunk, below, Direction.UP)) return false;
        if (light.is(Blocks.FIREFLY_BUSH)) return floor.is(BlockTags.DIRT);
        if (light.is(Blocks.BROWN_MUSHROOM)) return floor.is(BlockTags.OVERRIDES_MUSHROOM_LIGHT_REQUIREMENT);
        if (!light.getFluidState().isEmpty()) {
            // Never expose a waterlogged pickle on a facade or let it flow across chunk borders.
            for (var side : Direction.Plane.HORIZONTAL) {
                var neighbor = pos.relative(side);
                if (!chunk.getPos().contains(neighbor)
                        || !chunk.getBlockState(neighbor).isCollisionShapeFullBlock(chunk, neighbor)) return false;
            }
        }
        return true;
    }
}
