package net.jhjack.infinity.world.special.g39;

import java.util.concurrent.atomic.AtomicInteger;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.content.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The post-decoration pass of 20w14inf's {@code G39} — {@code /warp zones} (id 1916276638).
 *
 * <h2>Original (1.16, deobfuscated {@code G39.Generator})</h2>
 * <pre>
 * G39.Generator(...) {
 *     WorldgenRandom random = new WorldgenRandom(level.getSeed());
 *     this.noise = new PerlinSimplexNoise(random, IntStream.rangeClosed(-4, 1));   // 6 octaves
 * }
 * void applyBiomeDecoration(WorldGenRegion region) {
 *     super.applyBiomeDecoration(region);                     // ordinary overworld decoration
 *     for (k = 0..15) for (l = 0..15) {
 *         int surface = region.getHeight(MOTION_BLOCKING_NO_LEAVES, x, z);
 *         int half    = (int) (noise.getValue(x / 16.0F, z / 16.0F, false) * surface / 3.0) - 1;
 *         if (half &gt; 0)
 *             for (i2 = -half; i2 &lt; half; i2++)
 *                 if (the block at (x, surface + i2, z) is air) setBlock(..., ZONE);
 *     }
 * }
 * </pre>
 *
 * <p>{@link G39ZoneField} holds the six-octave noise ladder and the {@code half} formula; this class
 * walks the chunk and writes the {@code infinity:zone} blocks (invisible, no collision, Poison IV +
 * Blindness II).
 *
 * <h2>Threading</h2>
 * The noise field is immutable once built and is passed in by the dimension; the only static state here
 * is a bounded diagnostics counter. No per-chunk state is shared.
 */
public final class G39ZonesPass {

    /** 26.3's {@code Block.UPDATE_CLIENTS} (the original's {@code 4}; worldgen ignores the flags). */
    private static final int PLACE_FLAGS = 2;

    /** The chunk side in blocks (the original's {@code 16 * centerX + k} arithmetic). */
    private static final int CHUNK = 16;

    /** Bounded INFO diagnostics for the first zoned chunks of a session (report evidence). */
    private static final AtomicInteger LOGGED = new AtomicInteger();

    private G39ZonesPass() {}

    /**
     * Writes the chunk's zone volumes, exactly the original's double loop.
     *
     * @return the number of zone blocks placed (0 for columns without a positive {@code half})
     */
    public static int apply(WorldGenLevel level, ChunkAccess chunk, G39ZoneField field) {
        BlockState zone = ModBlocks.ZONE.defaultBlockState();
        ChunkPos chunkPos = chunk.getPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        int minY = level.getMinY();
        int maxY = level.getMaxY();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int placed = 0;

        for (int dx = 0; dx < CHUNK; dx++) {
            for (int dz = 0; dz < CHUNK; dz++) {
                int x = minX + dx;
                int z = minZ + dz;
                int surface = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                int half = G39ZoneField.zoneHeight(field.valueAt(x, z), surface);
                if (half <= 0) {
                    continue;
                }
                // The original loops the unclamped [surface - half, surface + half) interval; 26.3's
                // world is taller, but a large noise value can still leave the build height, so
                // out-of-world y values are skipped.
                for (int offset = -half; offset < half; offset++) {
                    int y = surface + offset;
                    if (y < minY || y > maxY) {
                        continue;
                    }
                    cursor.set(x, y, z);
                    // The original's guard: only air becomes a zone block (see G39ZoneField).
                    if (level.isEmptyBlock(cursor)) {
                        level.setBlock(cursor, zone, PLACE_FLAGS);
                        placed++;
                    }
                }
            }
        }

        if (placed > 0) {
            int logged = LOGGED.incrementAndGet();
            if (logged <= 12) {
                InfinityMod.LOGGER.info("[g39] zone chunk [{}, {}] placed={} block(s)",
                        chunkPos.x(), chunkPos.z(), placed);
            } else {
                InfinityMod.LOGGER.debug("[g39] zone chunk [{}, {}] placed={}", chunkPos.x(),
                        chunkPos.z(), placed);
            }
        }
        return placed;
    }
}
