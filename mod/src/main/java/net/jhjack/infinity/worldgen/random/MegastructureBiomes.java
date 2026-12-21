package net.jhjack.infinity.worldgen.random;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.IntBinaryOperator;
import java.util.function.IntFunction;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** Immutable dimension lookup. Each generation worker owns its 16x16 window and lazy palettes. */
final class MegastructureBiomes {
    private final List<Holder<Biome>> biomes;
    private final IdentityHashMap<Holder<Biome>, Integer> indices = new IdentityHashMap<>();
    private final IntBinaryOperator lookup;

    MegastructureBiomes(ClimateBiomeSource source) {
        this(source.holders(), source::biomeIndexAt);
    }

    MegastructureBiomes(List<Holder<Biome>> holders, IntBinaryOperator lookup) {
        biomes = List.copyOf(holders);
        this.lookup = lookup;
        // The climate table is stable across reloads, unlike a chunk-local set of biome holders.
        for (int i = 0; i < biomes.size(); i++) indices.put(biomes.get(i), i);
    }

    int size() { return biomes.size(); }

    Window window(int x0, int z0, BiomeManager manager, IntFunction<BlockState[]> palette) {
        return new Window(x0, z0, manager, palette);
    }

    final class Window {
        private final IntFunction<BlockState[]> factory;
        private final BlockState[][] palettes = new BlockState[biomes.size()][];
        private final int minX, minZ;
        private final int[] quart;
        private final BiomeManager zoom;

        Window(int x0, int z0, BiomeManager manager, IntFunction<BlockState[]> palette) {
            minX = (x0 >> 2) - 1;
            minZ = (z0 >> 2) - 1;
            factory = palette;
            if (biomes.size() == 1) {
                quart = null;
                zoom = null;
                return;
            }
            // Vanilla selects one of eight corners around (block - 2) / 4. Our climate
            // source ignores quart Y, so 6x6 samples cover the chunk including its halo.
            quart = new int[36];
            for (int dz = 0; dz < 6; dz++) for (int dx = 0; dx < 6; dx++) {
                quart[dx + 6 * dz] = lookup.applyAsInt(minX + dx, minZ + dz);
            }
            // Use exactly the vanilla seed and tie-breaking, but never read a neighbour chunk.
            zoom = manager.withDifferentSource((x, y, z) -> biomes.get(quart[x - minX + 6 * (z - minZ)]));
        }

        private BlockState[] resolve(int index) {
            var result = palettes[index];
            if (result == null) palettes[index] = result = factory.apply(index);
            return result;
        }

        /** Null only at a mixed biome boundary, where zoom can select a different biome at each Y. */
        BlockState @Nullable [] uniformColumn(int x, int z) {
            if (quart == null) return resolve(0);
            int i = ((x - 2) >> 2) - minX + 6 * (((z - 2) >> 2) - minZ);
            int q = quart[i];
            return q == quart[i + 1] && q == quart[i + 6] && q == quart[i + 7] ? resolve(q) : null;
        }

        BlockState at(BlockState @Nullable [] uniform, int x, int y, int z, int slot) {
            if (uniform != null) return uniform[slot];
            return resolve(indices.get(zoom.getBiome(x, y, z)))[slot];
        }
    }
}
