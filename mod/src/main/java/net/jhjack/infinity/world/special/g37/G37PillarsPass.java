package net.jhjack.infinity.world.special.g37;

import java.util.concurrent.atomic.AtomicInteger;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

/**
 * The post-decoration pass of 20w14inf's {@code G37} — {@code /warp pillars} (id 251137100).
 *
 * <h2>Original (1.16, deobfuscated {@code G37.Generator.applyBiomeDecoration})</h2>
 * <pre>
 * void applyBiomeDecoration(WorldGenRegion region) {
 *     super.applyBiomeDecoration(region);                    // ordinary overworld decoration
 *     WorldgenRandom random = new WorldgenRandom();
 *     random.setBaseChunkSeed(centerX, centerZ);             // chunk coordinates only
 *     if (random.nextInt(10) == 0) {
 *         int k  = 1 + random.nextInt(10);
 *         int l  = k * k + 1;
 *         int i1 = k + 3;
 *         int j1 = i1 * i1 + 1;
 *         for (k1 = -i1..i1) for (l1 = -i1..i1) {
 *             int i2 = k1*k1 + l1*l1;
 *             if (i2 &lt;= l)       fill OBSIDIAN 0..255 at (16*centerX + k1, *, 16*centerZ + l1);
 *             else if (i2 &lt;= j1) fill AIR      0..255 at the same column;
 *         }
 *     }
 * }
 * </pre>
 *
 * <p>{@link G37Pillars} holds the pure geometry (lottery, radius, circle tests); this class only walks
 * the chunk and writes the blocks. The {@code 0..255} range becomes the whole 26.3 column
 * ({@code getMinY()..getMaxY()}, −64..319): a pillar is "a column you cannot walk around", which is
 * what the original's 0..255 meant in a 256-high world. Both the obsidian core and the air ring are
 * filled over the complete column, like the original.
 *
 * <h2>Threading</h2>
 * Stateless apart from a bounded diagnostics counter; the RNG is derived per chunk from
 * {@link G37Pillars#chunkSeed}, so no state is shared between chunks.
 */
public final class G37PillarsPass {

    /** 26.3's {@code Block.UPDATE_CLIENTS} (the original's {@code 4}; worldgen ignores the flags). */
    private static final int PLACE_FLAGS = 2;

    /** Bounded INFO diagnostics for the first pillars of a session (report evidence). */
    private static final AtomicInteger LOGGED = new AtomicInteger();

    private G37PillarsPass() {}

    /**
     * Writes the chunk's pillar, exactly the original's double loop.
     *
     * @return the number of columns the pillar touched (0 for the nine chunks out of ten without one)
     */
    public static int apply(WorldGenLevel level, ChunkAccess chunk) {
        ChunkPos chunkPos = chunk.getPos();
        RandomSource random = RandomSource.create(G37Pillars.chunkSeed(chunkPos.x(), chunkPos.z()));
        if (random.nextInt(G37Pillars.CHANCE) != 0) {
            return 0;
        }

        int radius = G37Pillars.drawRadius(random);
        int extent = G37Pillars.extent(radius);
        int minY = level.getMinY();
        int maxY = level.getMaxY();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();

        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int columns = 0;

        for (int dz = -extent; dz <= extent; dz++) {
            for (int dx = -extent; dx <= extent; dx++) {
                BlockState state;
                if (G37Pillars.isCore(radius, dx, dz)) {
                    state = obsidian;
                } else if (G37Pillars.isRing(radius, dx, dz)) {
                    state = air;
                } else {
                    continue;
                }
                int x = minX + dx;
                int z = minZ + dz;
                for (int y = minY; y <= maxY; y++) {
                    level.setBlock(cursor.set(x, y, z), state, PLACE_FLAGS);
                }
                columns++;
            }
        }

        int logged = LOGGED.incrementAndGet();
        if (logged <= 12) {
            InfinityMod.LOGGER.info(
                    "[g37] pillar chunk [{}, {}] radius={} extent={} columns={} ({}..{})",
                    chunkPos.x(), chunkPos.z(), radius, extent, columns, minY, maxY);
        } else {
            InfinityMod.LOGGER.debug("[g37] pillar chunk [{}, {}] radius={}", chunkPos.x(),
                    chunkPos.z(), radius);
        }
        return columns;
    }
}
