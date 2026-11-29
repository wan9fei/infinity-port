package net.jhjack.infinity.world.special.g38;

import java.util.concurrent.atomic.AtomicInteger;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The post-decoration pass of 20w14inf's {@code G38} — {@code /warp decay} (id 1537997313).
 *
 * <h2>Original (1.16, deobfuscated {@code G38.Generator.applyBiomeDecoration})</h2>
 * <pre>
 * void applyBiomeDecoration(WorldGenRegion region) {
 *     super.applyBiomeDecoration(region);                       // ordinary overworld decoration
 *     WorldgenRandom random = new WorldgenRandom();
 *     random.setBaseChunkSeed(centerX, centerZ);
 *     int k  = centerX * centerX + centerZ * centerZ;
 *     int l  = Math.min(Mth.floor(Math.sqrt(k) / 3.0 + 1.0), 16);      // swap radius 1..16
 *     int i1 = random.nextInt(Math.min(k / 2 + 1, 32768));            // how many swaps
 *     for (j1 = 0; j1 &lt; i1; j1++) {
 *         int x = 16*centerX + random.nextInt(16);
 *         int z = 16*centerZ + random.nextInt(16);
 *         int h = region.getHeight(MOTION_BLOCKING, x, z);
 *         int y = random.nextInt(h + 5);
 *         BlockPos a = (x, y, z);
 *         BlockPos b = a + (nextInt(l), nextInt(l), nextInt(l));         // east/up/south only
 *         BlockState stateA = region.getBlockState(a);
 *         region.setBlock(a, region.getBlockState(b), 4);
 *         region.setBlock(b, stateA, 4);
 *     }
 * }
 * </pre>
 *
 * <p>{@link G38Decay} holds the pure maths (distance, radius, count, the vertical draw and the
 * original's {@code int} overflow); this class only performs the swaps. The world is intact at the
 * spawn chunk ({@code k = 0} → one swap draw of {@code nextInt(1) = 0}), so the generic
 * {@code SpawnFinder} arrival works.
 *
 * <h2>Threading</h2>
 * Stateless apart from a bounded diagnostics counter; the RNG is derived per chunk from
 * {@link G38Decay#chunkSeed}, so no state is shared between chunks.
 */
public final class G38DecayPass {

    /** 26.3's {@code Block.UPDATE_CLIENTS} (the original's {@code 4}; worldgen ignores the flags). */
    private static final int PLACE_FLAGS = 2;

    /** Bounded INFO diagnostics for the first decayed chunks of a session (report evidence). */
    private static final AtomicInteger LOGGED = new AtomicInteger();

    private G38DecayPass() {}

    /**
     * Performs the chunk's block swaps, exactly like the original.
     *
     * @return the number of swaps performed (0 for the spawn chunk and often for its neighbours)
     */
    public static int apply(WorldGenLevel level, ChunkAccess chunk) {
        ChunkPos chunkPos = chunk.getPos();
        RandomSource random = RandomSource.create(G38Decay.chunkSeed(chunkPos.x(), chunkPos.z()));
        long distanceSq = G38Decay.distanceSq(chunkPos.x(), chunkPos.z());
        int radius = G38Decay.swapRadius(distanceSq);
        int swaps = G38Decay.drawSwapCount(random, distanceSq);

        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        int minY = level.getMinY();
        int maxY = level.getMaxY();
        BlockPos.MutableBlockPos source = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos target = new BlockPos.MutableBlockPos();

        for (int i = 0; i < swaps; i++) {
            int x = minX + random.nextInt(G38Decay.CHUNK);
            int z = minZ + random.nextInt(G38Decay.CHUNK);
            int height = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            int y = G38Decay.swapY(random, minY, height);
            source.set(x, y, z);
            // The original offsets east/up/south only (nextInt, not nextIntBetween).
            target.setWithOffset(source,
                    random.nextInt(radius), random.nextInt(radius), random.nextInt(radius));
            // The original could not leave the build height because its formula started at y = 0; the
            // port's draw is already inside the world, but the target offset can push it out, so
            // out-of-world pairs are skipped instead of written.
            if (y < minY || y > maxY || target.getY() < minY || target.getY() > maxY) {
                continue;
            }

            // Read both states first: the original reads the target state inside the first setBlock.
            BlockState sourceState = level.getBlockState(source);
            BlockState targetState = level.getBlockState(target);
            level.setBlock(source, targetState, PLACE_FLAGS);
            level.setBlock(target, sourceState, PLACE_FLAGS);
        }

        if (swaps > 0) {
            int logged = LOGGED.incrementAndGet();
            if (logged <= 12) {
                InfinityMod.LOGGER.info("[g38] decay chunk [{}, {}] k={} radius={} swaps={}",
                        chunkPos.x(), chunkPos.z(), distanceSq, radius, swaps);
            } else {
                InfinityMod.LOGGER.debug("[g38] decay chunk [{}, {}] swaps={}", chunkPos.x(),
                        chunkPos.z(), swaps);
            }
        }
        return swaps;
    }
}
