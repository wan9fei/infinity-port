package net.jhjack.infinity.world.special.g30;

import java.util.concurrent.atomic.AtomicInteger;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The post-decoration pass of 20w14inf's {@code G30} — {@code /warp slime} (id 1059552697).
 *
 * <h2>Original (1.16, deobfuscated {@code G30.Generator.applyBiomeDecoration})</h2>
 * <pre>
 * void applyBiomeDecoration(WorldGenRegion region) {
 *     super.applyBiomeDecoration(region);                   // ordinary overworld decoration
 *     BlockState slime = Blocks.SLIME_BLOCK.defaultBlockState();
 *     for (i = 0; i &lt; 16; i++) {
 *         for (j = 0; j &lt; 16; j++) {
 *             int x = region.getCenterX() * 16 + i;
 *             int z = region.getCenterZ() * 16 + j;
 *             int h = region.getHeight(MOTION_BLOCKING, x, z);   // first air above the topmost blocking block
 *             for (k = 0; k &lt; 10; k++) {
 *                 region.setBlock((x, h + k, z), slime, 4);
 *             }
 *         }
 *     }
 * }
 * </pre>
 *
 * <p>The layer is ten blocks starting one above the surface, so it buries the grass <i>and</i> every
 * tree the normal decoration placed before it — see {@link G30SlimeLayer} for the arithmetic.
 *
 * <h2>26.3 mapping</h2>
 * The terrain is the <b>real</b> overworld generator
 * ({@link net.jhjack.infinity.world.special.SpecialDimensionSettings#overworldGenerator}) and this
 * pass runs at the tail of {@code ChunkGenerator#applyBiomeDecoration}, the seam of the original's
 * {@code super} call. The height comes from {@link ChunkAccess#getHeight}, which primes the heightmap
 * from the chunk's <i>current</i> blocks on first use — the 26.3 equivalent of the 1.16 heightmap that
 * the decoration kept up to date, so trees placed by the vanilla decoration are included exactly as in
 * the original.
 */
public final class G30SlimePass {

    /** 26.3's {@code Block.UPDATE_CLIENTS} (the original's {@code 4}; worldgen ignores the flags). */
    private static final int PLACE_FLAGS = 2;

    /** Bounded INFO diagnostics for the slime pass. */
    private static final AtomicInteger LOGGED = new AtomicInteger();

    private G30SlimePass() {}

    /**
     * Paints the ten-block slime layer over every column of {@code chunk}.
     *
     * @return the number of slime blocks written
     */
    public static int apply(WorldGenLevel level, ChunkAccess chunk) {
        BlockState slime = Blocks.SLIME_BLOCK.defaultBlockState();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        ChunkPos chunkPos = chunk.getPos();
        int minY = chunk.getMinY();
        int maxY = chunk.getMaxY();
        int written = 0;

        for (int localX = 0; localX < 16; localX++) {
            int x = chunkPos.getMinBlockX() + localX;
            for (int localZ = 0; localZ < 16; localZ++) {
                int z = chunkPos.getMinBlockZ() + localZ;
                int height = motionBlockingHeight(chunk, x, z);
                // A column whose surface is too close to the build limit only gets the layers that fit.
                if (G30SlimeLayer.layersWithinWorld(height, minY, maxY) == 0) {
                    continue;
                }
                for (int layer = 0; layer < G30SlimeLayer.THICKNESS; layer++) {
                    int y = G30SlimeLayer.bottomY(height) + layer;
                    if (y < minY || y > maxY) {
                        continue;
                    }
                    level.setBlock(cursor.set(x, y, z), slime, PLACE_FLAGS);
                    written++;
                }
            }
        }

        int logged = LOGGED.incrementAndGet();
        if (logged <= 12) {
            InfinityMod.LOGGER.info("[g30] slime chunk {}: {} block(s)", chunkPos, written);
        } else {
            InfinityMod.LOGGER.debug("[g30] slime chunk {}: {} block(s)", chunkPos, written);
        }
        return written;
    }

    /**
     * {@code region.getHeight(MOTION_BLOCKING, x, z)}: the first air y above the topmost
     * motion-blocking block of the column.
     *
     * <p>Must be called with a column of {@code chunk} (the chunk coordinates are masked by the
     * heightmap, so a neighbouring column would silently read the wrong one).
     */
    public static int motionBlockingHeight(ChunkAccess chunk, int x, int z) {
        return chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
    }
}
