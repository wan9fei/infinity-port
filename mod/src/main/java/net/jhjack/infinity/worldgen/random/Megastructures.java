package net.jhjack.infinity.worldgen.random;

import java.util.LinkedHashSet;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.jhjack.infinity.worldgen.SpawnFinder;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;

/** Palette and terrain-stage writer for the large structures. Worldgen workers only touch their own chunk. */
public final class Megastructures {
    private static final Block[] GLASS = Blocks.STAINED_GLASS.asList().toArray(Block[]::new);
    private static final Block[] LIGHTS = {
            Blocks.SEA_LANTERN, Blocks.GLOWSTONE, Blocks.OCHRE_FROGLIGHT, Blocks.PEARLESCENT_FROGLIGHT,
            Blocks.VERDANT_FROGLIGHT, Blocks.SHROOMLIGHT
    };
    private final MountainField field;
    private final BlockState[] palette;

    Megastructures(long seed, NoiseGeneratorSettings settings) {
        var box = settings.noiseSettings();
        field = new MountainField(seed, box.minY(), box.height(), settings.seaLevel());
        var states = new LinkedHashSet<BlockState>();
        if (eligible(settings.defaultBlock())) states.add(settings.defaultBlock());
        // Draw once from Infinity's configured pool. A block entity repeated over a wall of
        // 150,000 blocks would make its containing chunk effectively unusable.
        var pool = GeneratorSpec.groundPool();
        for (int i = 0; i < 320 && states.size() < 24; i++) {
            int slot = Math.floorMod(Seeds.mix64(seed + i * 0x9E3779B97F4A7C15L), pool.size());
            BlockState state = BlockMapper.resolve(pool.get(slot));
            if (eligible(state)) states.add(state);
        }
        if (states.size() < 3) {
            for (var state : ShapeMaterial.SOLID_FALLBACK) if (eligible(state)) states.add(state);
        }
        this.palette = states.toArray(BlockState[]::new);
    }

    private static boolean eligible(BlockState state) {
        return state != null && !state.isAir() && !state.hasBlockEntity() && !ShapeMaterial.expensiveInBulk(state)
                && state.getFluidState().isEmpty()
                && state.isSolidRender() && !state.isRandomlyTicking() && !state.isSignalSource()
                && !(state.getBlock() instanceof FallingBlock) && !SpawnFinder.isHazard(state)
                && !SpawnFinder.isBrittleFloor(state) && !ShapeMaterial.isModelHeavy(state)
                && state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
                && state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) >= 0;
    }

    private BlockState[] materials(long seed) {
        int start = Math.floorMod(Seeds.mix64(seed), palette.length);
        return new BlockState[]{null, palette[start], palette[(start + 1) % palette.length],
                palette[(start + 2) % palette.length],
                GLASS[Math.floorMod(seed >>> 9, GLASS.length)].defaultBlockState(),
                LIGHTS[Math.floorMod(seed >>> 37, LIGHTS.length)].defaultBlockState()};
    }

    ChunkAccess place(ChunkAccess chunk) {
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        var site = MegastructureLayout.at(field, x0, z0);
        if (site == null || x0 + 15 < site.x() - site.radius() || x0 > site.x() + site.radius()
                || z0 + 15 < site.z() - site.radius() || z0 > site.z() + site.radius()) return chunk;
        var blocks = materials(site.seed());
        var pos = new BlockPos.MutableBlockPos();
        int low = chunk.getMinY() + 1;
        int high = Math.min(chunk.getMaxY(), site.base() + site.rise());
        for (int x = x0; x < x0 + 16; x++) for (int z = z0; z < z0 + 16; z++) {
            var column = site.column(x, z);
            if (column == null) continue;
            int ground = Math.max(low, field.groundAt(x, z) - 2);
            if (column.supported()) {
                for (int y = ground; y < site.base() && y <= high; y++) {
                    chunk.setBlockState(pos.set(x, y, z), blocks[MegastructureLayout.RIB]);
                }
            }
            for (int y = Math.max(ground, site.base()); y <= high; y++) {
                int slot = column.block(y - site.base());
                if (slot != MegastructureLayout.EMPTY) chunk.setBlockState(pos.set(x, y, z), blocks[slot]);
            }
        }
        return chunk;
    }
}
